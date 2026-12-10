#!/usr/bin/env python3
"""Fails if a file tracked by git, outside tests, contains something shaped like a real secret.

    python3 -I scripts/security/check-secrets.py

Prints where, never what.
"""

import re
import subprocess
import sys

PATTERNS = {
    "Nostr private key": r"nsec1[qpzry9x8gf2tvdw0s3jn54khce6mua7l]{58}",
    "private key block": r"-----BEGIN [A-Z ]*PRIVATE KEY-----",
    "wallet connection secret": r"nostr\+walletconnect://[0-9a-f]{64}\?[^\s\"']*secret=[0-9a-f]{64}",
    "nostr.build API key": r"gnb_[A-Za-z0-9]{24,}",
    "GitHub token": r"gh[pousr]_[A-Za-z0-9]{36}|github_pat_[A-Za-z0-9_]{60,}",
    "cloud API key": r"AKIA[0-9A-Z]{16}|AIza[0-9A-Za-z_\-]{35}",
}
# Tests use made-up keys on purpose.
TESTS = re.compile(r"(^|/)src/(test|androidTest|commonTest|desktopTest|androidHostTest|androidDeviceTest)/")


def main():
    files = subprocess.run(["git", "ls-files", "-z"], capture_output=True, text=True, check=True).stdout
    found = 0
    for path in filter(None, files.split("\0")):
        if TESTS.search(path):
            continue
        try:
            with open(path, encoding="utf-8") as handle:
                lines = handle.read().splitlines()
        except (UnicodeDecodeError, OSError):
            continue
        for number, line in enumerate(lines, start=1):
            for what, pattern in PATTERNS.items():
                if re.search(pattern, line):
                    print(f"{path}:{number}: {what}")
                    found += 1
    print(f"{found} possible secrets.")
    sys.exit(1 if found else 0)


if __name__ == "__main__":
    main()
