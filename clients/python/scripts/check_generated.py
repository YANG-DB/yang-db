#!/usr/bin/env python3
"""Fail when src/yangdb/_generated/ is not what scripts/generate.sh produces from the spec.

Regenerates into a temp dir and compares it with the committed tree (file names and bytes), so it does not touch
the working tree. Usage: check_generated.py [spec.json]. Exit 0 = up to date, 1 = stale, 2 = generator missing.
"""
import filecmp
import os
import subprocess
import sys
import tempfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
COMMITTED = HERE.parent / "src" / "yangdb" / "_generated"


def differences(left: Path, right: Path) -> list[str]:
    out: list[str] = []
    cmp = filecmp.dircmp(left, right)
    out += [f"only in committed: {left / n}" for n in cmp.left_only]
    out += [f"only in regenerated: {right / n}" for n in cmp.right_only]
    # shallow=False: compare bytes, not stat
    _, mismatch, errors = filecmp.cmpfiles(left, right, cmp.common_files, shallow=False)
    out += [f"changed: {left / n}" for n in mismatch + errors]
    for sub in cmp.common_dirs:
        out += differences(left / sub, right / sub)
    return out


def main(argv: list[str]) -> int:
    spec = argv[1:]
    with tempfile.TemporaryDirectory() as tmp:
        out = Path(tmp) / "_generated"
        env = dict(os.environ, YANGDB_GENERATED_OUT=str(out))
        rc = subprocess.run(["bash", str(HERE / "generate.sh"), *spec], check=False, env=env, stdout=subprocess.DEVNULL).returncode
        if rc != 0:
            print("generate.sh failed", file=sys.stderr)
            return 2
        diffs = differences(COMMITTED, out)
    if diffs:
        print(f"{len(diffs)} difference(s): src/yangdb/_generated is stale; run clients/python/scripts/generate.sh")
        print("\n".join(diffs[:20]))
        return 1
    print("generated client is up to date")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
