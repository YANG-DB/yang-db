#!/usr/bin/env python3
"""Static checks for the 1 TB benchmark Terraform (docs/deploy/aws/terraform/1tb). None needs AWS or Terraform.

The module is never applied in CI. These tests pin what must not slip: no real account ids, ARNs, endpoints or
addresses in the files; state and tfvars kept out of git; every variable declared and used; the domain stays a
VPC domain with encryption and HTTPS; no SSH and no access keys. With `terraform` on PATH it also runs
`fmt -check` and an offline `validate` (skipped otherwise; the CI "Terraform" job runs them).

    python3 -m unittest discover -s .github/scripts -p 'test_terraform_1tb.py'
"""
import glob, os, re, shutil, subprocess, tempfile, unittest

ROOT = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))
MODULE = os.path.join(ROOT, "docs", "deploy", "aws", "terraform", "1tb")
PLACEHOLDER_ACCOUNT = "123456789012"


def read(path):
    with open(path) as f:
        return f.read()


def module_files():
    return sorted(p for p in glob.glob(os.path.join(MODULE, "*")) + [os.path.join(MODULE, ".gitignore")] if os.path.isfile(p))


def tf_text():
    return "\n".join(read(p) for p in sorted(glob.glob(os.path.join(MODULE, "*.tf"))))


class NoRealIdentifiers(unittest.TestCase):

    def test12DigitNumbersAreOnlyThePlaceholderAccount(self):
        for path in module_files():
            for found in re.findall(r"(?<!\d)\d{12}(?!\d)", read(path)):
                self.assertEqual(PLACEHOLDER_ACCOUNT, found, path)

    def testArnsUseThePlaceholderAccountOrInterpolation(self):
        for path in module_files():
            for arn in re.findall(r"arn:aws[a-z-]*:[a-z0-9-]+:[^\s\"']*", read(path)):
                account = arn.split(":")[4] if arn.count(":") >= 5 else ""
                self.assertIn(account, ("", "aws", PLACEHOLDER_ACCOUNT), f"{path}: {arn}")

    def testNoDomainEndpointsOrRealAddresses(self):
        for path in module_files():
            text = read(path)
            self.assertNotRegex(text, r"\.es\.amazonaws\.com", path)
            self.assertNotRegex(text, r"\.aoss\.amazonaws\.com", path)
            for email in re.findall(r"[\w.+-]+@[\w-]+(?:\.[\w-]+)+", text):
                self.assertTrue(email.endswith("@example.com"), f"{path}: {email}")


class StateStaysOutOfGit(unittest.TestCase):

    def testGitignoreExcludesStateAndTfvarsButKeepsTheExample(self):
        lines = read(os.path.join(MODULE, ".gitignore")).splitlines()
        for pattern in ("*.tfstate", "*.tfstate.*", "*.tfvars", ".terraform/", "!example.tfvars"):
            self.assertIn(pattern, lines)

    def testNoBackendBlockCommitted(self):
        self.assertNotRegex(tf_text(), r"\bbackend\s+\"")


class VariablesAndOutputs(unittest.TestCase):

    def testEveryUsedVariableIsDeclaredAndEveryDeclaredOneIsUsed(self):
        text = tf_text()
        declared = set(re.findall(r'^variable\s+"([a-z0-9_]+)"', text, re.M))
        used = set(re.findall(r"\bvar\.([a-z0-9_]+)", text))
        self.assertEqual(set(), used - declared, "used but not declared")
        self.assertEqual(set(), declared - used, "declared but never used")

    def testExampleTfvarsSetsOnlyDeclaredVariables(self):
        declared = set(re.findall(r'^variable\s+"([a-z0-9_]+)"', tf_text(), re.M))
        assigned = set(re.findall(r"^([a-z0-9_]+)\s*=", read(os.path.join(MODULE, "example.tfvars")), re.M))
        self.assertEqual(set(), assigned - declared)

    def testDomainEndpointOutputIsSensitive(self):
        block = re.search(r'output\s+"domain_endpoint"\s*\{(.*?)\n\}', tf_text(), re.S).group(1)
        self.assertRegex(block, r"sensitive\s*=\s*true")


class DomainAndAccessSafeguards(unittest.TestCase):

    def testIngressComesOnlyFromSecurityGroups(self):
        text = read(os.path.join(MODULE, "security.tf"))
        self.assertNotIn("ingress {", text, "inline rules would fight the later change's standalone rules")
        for block in re.findall(r'resource\s+"aws_vpc_security_group_ingress_rule"[^{]*\{(.*?)\n\}', text, re.S):
            self.assertIn("referenced_security_group_id", block)
            self.assertNotIn("cidr_ipv4", block)

    def testDomainIsVpcOnlyEncryptedHttpsAndZoneAware(self):
        text = read(os.path.join(MODULE, "domain.tf"))
        self.assertIn("vpc_options {", text)
        self.assertRegex(text, r"encrypt_at_rest\s*\{\s*enabled\s*=\s*true")
        self.assertRegex(text, r"node_to_node_encryption\s*\{\s*enabled\s*=\s*true")
        self.assertRegex(text, r"enforce_https\s*=\s*true")
        self.assertRegex(text, r"zone_awareness_enabled\s*=\s*true")
        self.assertRegex(text, r'volume_type\s*=\s*"gp3"')

    def testNoSshNoAccessKeysNoOpenPrincipal(self):
        text = tf_text()
        self.assertNotRegex(text, r"from_port\s*=\s*22\b")
        self.assertNotRegex(text, r'"AWS"\s*:\s*"\*"')
        self.assertNotIn("aws_iam_access_key", text)
        self.assertNotIn("key_name", text)
        self.assertNotRegex(text, r'identifiers\s*=\s*\[\s*"\*"')


class TerraformTool(unittest.TestCase):

    def setUp(self):
        if not shutil.which("terraform"):
            if os.environ.get("CI"):
                self.fail("terraform is not on PATH in CI (the Terraform job installs it)")
            self.skipTest("terraform not installed")

    def run_tf(self, *args, cwd):
        return subprocess.run(["terraform", *args], cwd=cwd, capture_output=True, text=True)

    def testFmtCheck(self):
        result = self.run_tf("fmt", "-check", "-recursive", cwd=MODULE)
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)

    def testValidateOffline(self):
        with tempfile.TemporaryDirectory() as work:
            copy = os.path.join(work, "1tb")
            shutil.copytree(MODULE, copy, ignore=shutil.ignore_patterns(".terraform", "*.tfstate*"))
            init = self.run_tf("init", "-backend=false", "-input=false", cwd=copy)
            self.assertEqual(0, init.returncode, init.stdout + init.stderr)
            result = self.run_tf("validate", cwd=copy)
            self.assertEqual(0, result.returncode, result.stdout + result.stderr)


if __name__ == "__main__":
    unittest.main()
