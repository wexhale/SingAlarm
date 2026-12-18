#!/usr/bin/env python3
"""Check Developer Certificate of Origin sign-offs for a Git revision range."""

from __future__ import annotations

import argparse
import re
import subprocess
import sys


SIGNOFF = re.compile(r"^Signed-off-by:\s+(.+?)\s+<([^<>]+)>\s*$", re.IGNORECASE)


def git(*args: str, cwd: str = ".") -> str:
    return subprocess.check_output(["git", *args], cwd=cwd, text=True)


def valid_signoffs(message: str, author_email: str) -> list[str]:
    """Return trailer sign-off emails matching the commit author."""
    parsed_trailers = subprocess.run(
        ["git", "interpret-trailers", "--parse"],
        input=message,
        text=True,
        capture_output=True,
        check=True,
    ).stdout.splitlines()
    matches: list[str] = []
    for line in parsed_trailers:
        match = SIGNOFF.match(line)
        if not match:
            continue
        name, email = match.group(1).strip(), match.group(2).strip()
        if name and "@" in email and email.casefold() == author_email.strip().casefold():
            matches.append(email)
    return matches


def check_range(revision_range: str, cwd: str = ".") -> tuple[int, list[tuple[str, str]]]:
    """Check non-merge commits in *revision_range*.

    Returns the number of checked commits and a list of (commit, subject)
    failures. Raises subprocess.CalledProcessError when git rejects the range.
    """
    commits = [line for line in git("rev-list", "--no-merges", revision_range, cwd=cwd).splitlines() if line]
    failures: list[tuple[str, str]] = []
    for commit in commits:
        message = git("show", "-s", "--format=%B", commit, cwd=cwd)
        author_email = git("show", "-s", "--format=%ae", commit, cwd=cwd).strip()
        if not valid_signoffs(message, author_email):
            subject = git("show", "-s", "--format=%s", commit, cwd=cwd).strip()
            failures.append((commit, subject))
    return len(commits), failures


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("revision_range", help="Git revision range, for example BASE..HEAD")
    parser.add_argument("--repo", default=".", help="Path to the Git repository")
    args = parser.parse_args(argv)
    try:
        checked, failures = check_range(args.revision_range, cwd=args.repo)
    except (subprocess.CalledProcessError, OSError) as error:
        print(f"DCO check could not inspect {args.revision_range!r}: {error}", file=sys.stderr)
        return 2
    if failures:
        print("DCO check failed: each commit needs a Signed-off-by matching its author email.", file=sys.stderr)
        for commit, subject in failures:
            print(f"  {commit[:12]} {subject}", file=sys.stderr)
        print("Add it with `git commit --amend -s` for the last commit, or `git commit -s`.", file=sys.stderr)
        return 1
    print(f"DCO check passed: {checked} non-merge commit(s) checked in {args.revision_range}.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
