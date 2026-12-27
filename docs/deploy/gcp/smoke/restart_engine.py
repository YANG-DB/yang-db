#!/usr/bin/env python3
"""Restart the engine from the client pod: delete its pod through the Kubernetes API and wait until it is gone (the Deployment
starts a new one; smoke_checks.py then times how long it takes to answer). Uses the pod's own service account."""
import json, os, ssl, sys, time, urllib.error, urllib.request

ACCOUNT = "/var/run/secrets/kubernetes.io/serviceaccount"
SELECTOR = "labelSelector=app%3Dyangdb"


def read(name):
    with open(os.path.join(ACCOUNT, name)) as f:
        return f.read().strip()


def api(method, path):
    req = urllib.request.Request("https://kubernetes.default.svc" + path, method=method,
                                 headers={"Authorization": "Bearer " + read("token")})
    context = ssl.create_default_context(cafile=os.path.join(ACCOUNT, "ca.crt"))
    with urllib.request.urlopen(req, timeout=30, context=context) as r:
        return json.loads(r.read())


def restart(call=api, namespace=None, timeout=120, sleep=time.sleep):
    pods = f"/api/v1/namespaces/{namespace or read('namespace')}/pods"
    old = [p["metadata"]["uid"] for p in call("GET", f"{pods}?{SELECTOR}")["items"]]
    if not old:
        raise RuntimeError("no engine pod to restart")
    for p in call("GET", f"{pods}?{SELECTOR}")["items"]:
        call("DELETE", f"{pods}/{p['metadata']['name']}")
    for _ in range(timeout):
        if not any(p["metadata"]["uid"] in old for p in call("GET", f"{pods}?{SELECTOR}")["items"]):
            return len(old)
        sleep(1)
    raise RuntimeError(f"the old engine pod is still there after {timeout} s")


if __name__ == "__main__":
    print(f"restarted {restart()} engine pod(s)")
    sys.exit(0)
