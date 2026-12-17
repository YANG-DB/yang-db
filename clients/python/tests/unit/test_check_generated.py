"""The CI drift step (scripts/check_generated.py) passes on the committed code and fails on a changed spec."""
import json
import shutil
import subprocess
import sys
from pathlib import Path

import pytest

ROOT = Path(__file__).resolve().parents[2]
SPEC = ROOT.parents[1] / "distribution/resources/assembly/Dragons/public/assets/swagger/openapi.json"
CHECK = ROOT / "scripts" / "check_generated.py"

pytestmark = pytest.mark.skipif(
    shutil.which("openapi-python-client") is None, reason="openapi-python-client 0.30.0 not installed"
)


def run_check(*spec):
    return subprocess.run([sys.executable, str(CHECK), *map(str, spec)], check=False, capture_output=True, text=True)


def test_check_passes_on_the_committed_code():
    r = run_check()
    assert r.returncode == 0, r.stdout + r.stderr


def test_check_fails_when_the_spec_changes(tmp_path):
    spec = json.loads(SPEC.read_text())
    schemas = spec["components"]["schemas"]
    schemas["DriftProbe"] = {"type": "object", "properties": {"probe": {"type": "string"}}}
    changed = tmp_path / "openapi.json"
    changed.write_text(json.dumps(spec))
    r = run_check(changed)
    assert r.returncode == 1, r.stdout + r.stderr
    assert "stale" in r.stdout
    assert "drift_probe" in r.stdout
