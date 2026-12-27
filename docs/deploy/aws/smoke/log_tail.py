#!/usr/bin/env python3
"""The engine log after the restart, fit for the run page: its error and warning lines, then its last lines.

Reads the log on stdin (`docker logs --since <restart time> yangdb-smoke 2>&1`). Every word that could identify the
domain, the account or a person (a 12-digit number, an ARN, an AWS host name, an e-mail, an IP address, the endpoint of
the run) is replaced by [removed], so the page shows what the engine said and nothing that names where it ran.

  log_tail.py [--last N] [--errors N] [--width N]
  log_tail.py --all    every line, masked and not cut
"""
import argparse, os, re, sys

# smoke_checks.RESULTS_FORBIDDEN is a subset (the unit test checks it)
FORBIDDEN = [r"\b\d{12}\b", r"arn:", r"amazonaws", r"@", r"search-", r"yangdb-smoke-", r"\b\d{1,3}(?:\.\d{1,3}){3}\b", r"\b[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\b"]
PROBLEM = re.compile(r"\b(ERROR|WARN|WARNING|SEVERE)\b|Exception\b|\bCaused by\b")


def masked(text, extra=()):
    """The text with every whitespace-separated word that matches FORBIDDEN (or holds one of `extra`) replaced."""
    words = [w for w in extra if w]
    return " ".join("[removed]" if any(re.search(p, w) for p in FORBIDDEN) or any(x in w for x in words) else w
                    for w in text.split())


def tail(lines, last=80, errors=40, width=300, extra=()):
    """(error and warning lines, the first `errors` of them; the last `last` lines), each masked and cut at `width`."""
    clean = [masked(l, extra)[:width] for l in lines if l.strip()]
    return [l for l in clean if PROBLEM.search(l)][:errors], clean[-last:]


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    p.add_argument("--last", type=int, default=80)
    p.add_argument("--errors", type=int, default=40)
    p.add_argument("--width", type=int, default=300)
    p.add_argument("--all", action="store_true")
    a = p.parse_args(argv)
    if a.all:
        for line in sys.stdin:
            print(masked(line, (os.environ.get("SMOKE_ENDPOINT"),)))
        return 0
    problems, last = tail(sys.stdin.read().splitlines(), a.last, a.errors, a.width, extra=(os.environ.get("SMOKE_ENDPOINT"),))
    print(f"-- errors and warnings ({len(problems)}, the first {a.errors} at most) --")
    print("\n".join(problems) if problems else "none")
    print(f"-- the last {len(last)} lines --")
    print("\n".join(last) if last else "none")
    return 0


if __name__ == "__main__":
    sys.exit(main())
