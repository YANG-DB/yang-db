#!/usr/bin/env python3
"""One SigV4-signed HTTP call to an Amazon OpenSearch Service domain (service `es`), for the AWS smoke test.

    sigv4_call.py GET https://<endpoint>/_cluster/health
    sigv4_call.py PUT https://<endpoint>/_plugins/_security/api/roles/x --data role.json

Credentials come from the file SMOKE_CREDS_FILE names (what `smoke.sh assume` writes and renews), else from the environment
(AWS_ACCESS_KEY_ID, AWS_SECRET_ACCESS_KEY, AWS_SESSION_TOKEN), never from arguments. With SMOKE_INSTANCE_PROFILE=true (ec2.sh, on the
instance) they are the instance profile's, asked from the instance metadata on every call, so an expired set is never used. Prints the response body to stdout and `HTTP <status>` to stderr; exits 0 for a status below 400, else 1.
Needs botocore (pip install botocore==1.44.22); imported by smoke_checks.py, which uses call().
"""
import argparse, json, os, sys, urllib.error, urllib.parse, urllib.request

from botocore.auth import SigV4Auth
from botocore.awsrequest import AWSRequest
from botocore.credentials import Credentials, InstanceMetadataProvider
from botocore.utils import InstanceMetadataFetcher


def wire_url(url):
    """The URL with its path and its query names and values percent-encoded (an existing %XX is kept, so it is idempotent), so the
    request sent is the one signed. botocore copies the query string into the canonical request as it is, while the service
    encodes every character but A-Z a-z 0-9 - _ . ~ in it: a literal comma (?h=index,node) is signed as "," and checked as %2C,
    and the service answers 403 "signature we calculated does not match". The path is sent encoded too (a comma or * in it)."""
    u = urllib.parse.urlsplit(url)
    q = lambda s: urllib.parse.quote(s, safe="-_.~%")
    query = "&".join(q(k) + sep + q(v) for k, sep, v in (p.partition("=") for p in u.query.split("&"))) if u.query else ""
    return urllib.parse.urlunsplit(u._replace(path=urllib.parse.quote(u.path, safe="/~%"), query=query))


def credentials():
    """SMOKE_CREDS_FILE is read on every call, so a renewed file is used by the next request. Set but unreadable is an error, not a
    fall back to the environment: those are the deployer's, the master user, and the checks would pass with the wrong role."""
    if os.environ.get("SMOKE_INSTANCE_PROFILE") == "true":
        found = InstanceMetadataProvider(iam_role_fetcher=InstanceMetadataFetcher(timeout=5, num_attempts=3)).load()
        if found is None:
            raise RuntimeError("the instance metadata gave no credentials: is the instance profile attached?")
        return found.get_frozen_credentials()
    path = os.environ.get("SMOKE_CREDS_FILE")
    if not path:
        return Credentials(os.environ["AWS_ACCESS_KEY_ID"], os.environ["AWS_SECRET_ACCESS_KEY"], os.environ.get("AWS_SESSION_TOKEN"))
    with open(path) as f:
        c = json.load(f)
    return Credentials(c["AccessKeyId"], c["SecretAccessKey"], c["SessionToken"])


def call(method, url, body=None, region=None, service="es", timeout=120):
    """(status, text) of one signed request; body is bytes, str or a JSON-able object. HTTP errors are returned, not
    raised."""
    region = region or os.environ.get("AWS_REGION") or os.environ.get("AWS_DEFAULT_REGION")
    if not region:
        raise SystemExit("set AWS_REGION")
    if body is not None and not isinstance(body, (bytes, str)):
        body = json.dumps(body)
    data = body.encode() if isinstance(body, str) else body
    url = wire_url(url)
    headers = {"Content-Type": "application/json", "Accept": "application/json"}
    req = AWSRequest(method=method, url=url, data=data, headers=headers)
    SigV4Auth(credentials(), service, region).add_auth(req)
    r = urllib.request.Request(url, data=data, method=method, headers=dict(req.headers.items()))
    try:
        with urllib.request.urlopen(r, timeout=timeout) as resp:
            return resp.status, resp.read().decode("utf-8", "replace")
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode("utf-8", "replace")


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("method")
    p.add_argument("url")
    p.add_argument("--data", help="file holding the request body")
    p.add_argument("--region")
    a = p.parse_args(argv)
    body = open(a.data, "rb").read() if a.data else None
    status, text = call(a.method, a.url, body, a.region)
    print(text)
    print(f"HTTP {status}", file=sys.stderr)
    return 0 if status < 400 else 1


if __name__ == "__main__":
    sys.exit(main())
