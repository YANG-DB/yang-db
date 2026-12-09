#!/usr/bin/env python3
"""Make a password hash for YANG-DB's basic-auth users (ROADMAP F1a), without starting the engine.

    tools/hash_password.py                     # asks for the password (not echoed)
    printf %s "$PASSWORD" | tools/hash_password.py
    tools/hash_password.py --iterations 1000   # a fast hash, for tests only

Prints pbkdf2-sha256$<iterations>$<salt>$<hash> (PBKDF2-HMAC-SHA256, base64), the form fuse.auth.users expects. Put
it in the engine's environment and read it from the config, never on a command line:

    export YANGDB_ADMIN_PASSWORD_HASH='pbkdf2-sha256$600000$...'
    # application.conf
    fuse.auth.users = [ { name = "admin", role = "admin", passwordHash = ${?YANGDB_ADMIN_PASSWORD_HASH} } ]

The engine's PasswordHash class makes and checks the same hash. Python 3 standard library only.
"""
import argparse, base64, getpass, hashlib, os, sys

DEFAULT_ITERATIONS = 600_000  # OWASP's advice for PBKDF2-HMAC-SHA256; the engine's PasswordHash.DEFAULT_ITERATIONS


def make_hash(password, salt=None, iterations=DEFAULT_ITERATIONS):
    salt = os.urandom(16) if salt is None else salt
    digest = hashlib.pbkdf2_hmac("sha256", password.encode("utf-8"), salt, iterations)
    return "pbkdf2-sha256$%d$%s$%s" % (iterations, base64.b64encode(salt).decode(), base64.b64encode(digest).decode())


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    p.add_argument("--iterations", type=int, default=DEFAULT_ITERATIONS)
    args = p.parse_args(argv)
    if sys.stdin.isatty():
        password = getpass.getpass("password: ")
        if password != getpass.getpass("again: "):
            sys.exit("the passwords differ")
    else:
        password = sys.stdin.read().rstrip("\n")
    if not password:
        sys.exit("an empty password is refused")
    print(make_hash(password, iterations=args.iterations))


if __name__ == "__main__":
    main()
