#!/usr/bin/env python3
"""Coverage ratchet (F37.3): record total line coverage at each release; the baseline only goes up.

    python3 .github/scripts/release_coverage.py record 0.16.0 --run <CI run id of the release commit>
    python3 .github/scripts/release_coverage.py record 0.16.0 --coverage coverage/coverage.json
    python3 .github/scripts/release_coverage.py record 0.16.0 --not-measured   # no JaCoCo figure could be read
    python3 .github/scripts/release_coverage.py note 0.16.0                     # the release-notes line
    python3 .github/scripts/release_coverage.py --check                         # CI: the history file is well formed

docs/coverage-history.json holds {"releases": {"0.15.0": {"line": 57.7, "source": "..."}, ...}}; "line" is null when
a release's figure was not measured (never guessed). The baseline is the highest recorded line coverage. Recording
a release below it (beyond --noise, 0.1, the same noise the PR gate allows) fails: raise coverage first, or do not
release. How diff coverage gates a PR is in diff_coverage.py and is not changed here.
"""
import argparse, json, pathlib, re, subprocess, sys, tempfile

HISTORY = pathlib.Path(__file__).resolve().parents[2] / "docs" / "coverage-history.json"
VERSION = re.compile(r"\d+\.\d+\.\d+")
NOISE = 0.1


def vkey(v):
    return tuple(int(x) for x in v.split("."))


def load(path=HISTORY):
    try:
        return json.loads(pathlib.Path(path).read_text())
    except FileNotFoundError:
        return {"releases": {}}


def baseline(hist):
    """Highest recorded line coverage, or None when no release has a figure."""
    vals = [r["line"] for r in hist["releases"].values() if r.get("line") is not None]
    return max(vals) if vals else None


def problems(hist):
    """Why the history file is not valid; [] when it is. Each measured release must be >= the highest before it."""
    out, high = [], None
    good = [v for v in hist.get("releases", {}) if VERSION.fullmatch(v)]
    out += [f"{v}: not a version X.Y.Z" for v in hist.get("releases", {}) if v not in good]
    for v in sorted(good, key=vkey):
        r = hist["releases"][v]
        line = r.get("line")
        if line is None:
            if not r.get("source"):
                out.append(f"{v}: not measured needs a 'source' saying why")
            continue
        if not 0 <= line <= 100:
            out.append(f"{v}: line {line} is not a percentage")
            continue
        if high is not None and line < high - NOISE - 1e-9:
            out.append(f"{v}: line {line} is below the baseline {high} (the baseline is never lowered)")
        high = line if high is None else max(high, line)
    return out


def record(hist, version, line, source, noise=NOISE):
    """The history with `version` recorded. line None = not measured. Raises ValueError if it would lower the baseline."""
    if not VERSION.fullmatch(version):
        raise ValueError(f"{version!r} is not a version X.Y.Z")
    base = baseline(hist)
    if line is not None and base is not None and line < base - noise - 1e-9:
        raise ValueError(f"line coverage {line}% is below the baseline {base}%: raise coverage before releasing")
    out = {"releases": dict(hist["releases"])}
    out["releases"][version] = {"line": line, "source": source}
    return out


def note(hist, version):
    """The release-notes line for a version, from the history."""
    r = hist["releases"].get(version)
    if r is None:
        raise ValueError(f"{version} is not recorded: run `record` first")
    if r.get("line") is None:
        return "- Coverage: not measured for this release."
    prev = sorted((v for v, x in hist["releases"].items() if x.get("line") is not None and vkey(v) < vkey(version)),
                  key=vkey)
    tail = ""
    if prev:
        p = prev[-1]
        tail = f" ({round(r['line'] - hist['releases'][p]['line'], 1):+.1f} points against {p}'s " \
               f"{hist['releases'][p]['line']}%)"
    return f"- Coverage: {r['line']}% of lines, measured by JaCoCo in CI on the release commit{tail}."


def find_coverage_json(root):
    """coverage.json inside a downloaded artifact directory. `gh run download -n coverage -D d` writes it to
    d/coverage.json, but with `-p` too it goes to d/coverage/coverage.json (one folder per artifact), so look at both."""
    root = pathlib.Path(root)
    for c in (root / "coverage.json", root / "coverage" / "coverage.json"):
        if c.is_file():
            return c
    raise FileNotFoundError(f"no coverage.json under {root}")


def from_run(run_id):
    """Line coverage of a CI run's `coverage` artifact (coverage.json), downloaded with gh."""
    with tempfile.TemporaryDirectory() as d:
        subprocess.run(["gh", "run", "download", str(run_id), "-n", "coverage", "-D", d],
                       check=True, capture_output=True)
        return json.loads(find_coverage_json(d).read_text())["line"]


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("cmd", nargs="?", choices=["record", "note"])
    p.add_argument("version", nargs="?")
    p.add_argument("--run", help="CI run id whose `coverage` artifact has the figure")
    p.add_argument("--coverage", help="a coverage.json written by coverage.sh")
    p.add_argument("--not-measured", action="store_true")
    p.add_argument("--history", default=str(HISTORY))
    p.add_argument("--noise", type=float, default=NOISE)
    p.add_argument("--check", action="store_true")
    a = p.parse_args(argv)
    hist = load(a.history)
    if a.check:
        bad = problems(hist)
        print("\n".join(bad) if bad else f"coverage history ok ({len(hist['releases'])} releases)")
        return 1 if bad else 0
    if not a.cmd or not a.version:
        p.error("a command and a version are required")
    try:
        if a.cmd == "note":
            print(note(hist, a.version))
            return 0
        if a.not_measured:
            line, src = None, "not measured: no JaCoCo figure could be read"
        elif a.coverage:
            line, src = json.loads(pathlib.Path(a.coverage).read_text())["line"], "coverage.json from the release build"
        elif a.run:
            line, src = from_run(a.run), f"CI run {a.run}, `coverage` artifact"
        else:
            p.error("give --run, --coverage or --not-measured")
        out = record(hist, a.version, line, src, a.noise)
    except (ValueError, subprocess.CalledProcessError, KeyError, OSError) as e:
        print(f"error: {e}", file=sys.stderr)
        return 1
    pathlib.Path(a.history).write_text(json.dumps(out, indent=2) + "\n")
    print(note(out, a.version))
    return 0


if __name__ == "__main__":
    sys.exit(main())
