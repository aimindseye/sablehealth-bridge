"""Conservative CI routing: only regular, non-executable Markdown is docs-only."""
import json
import os
import re
import subprocess

SHA = re.compile(r"[0-9a-f]{40}")
DOC = re.compile(rb"(?:README\.md|docs/(?:[A-Za-z0-9_-][A-Za-z0-9_.-]*/)*[A-Za-z0-9_-][A-Za-z0-9_.-]*\.md)")
MODES = {b"000000", b"100644"}


def docs_only(raw):
    if not raw or not raw.endswith(b"\0"):
        return False
    entries = raw[:-1].split(b"\0")
    if len(entries) % 2:
        return False
    for header, path in zip(entries[::2], entries[1::2]):
        fields = header.split()
        if len(fields) != 5 or not fields[0].startswith(b":"):
            return False
        old, new, _, _, status = fields
        if old[1:] not in MODES or new not in MODES or status not in (b"A", b"M", b"D"):
            return False
        if not DOC.fullmatch(path) or path.rsplit(b"/", 1)[-1] in (b"AGENTS.md", b"SECURITY.md"):
            return False
    return True


def git(*args):
    return subprocess.check_output(["git", *args], stderr=subprocess.PIPE)


def full_required(event, payload, expected_head, run=git):
    try:
        if event == "pull_request":
            base = payload["pull_request"]["base"]["sha"]
        elif event == "push":
            base = payload["before"]
        else:
            return True
        if not SHA.fullmatch(base) or not SHA.fullmatch(expected_head):
            return True
        if run("rev-parse", "HEAD").strip().decode("ascii") != expected_head:
            return True
        run("merge-base", "--is-ancestor", base, "HEAD")
        changes = run("diff", "--raw", "-z", "--no-renames", "--no-ext-diff", "--no-textconv", base, "HEAD", "--")
        return not docs_only(changes)
    except (KeyError, TypeError, ValueError, OSError, subprocess.SubprocessError):
        return True


def main():
    try:
        with open(os.environ["GITHUB_EVENT_PATH"], encoding="utf-8") as handle:
            payload = json.load(handle)
        full = full_required(os.environ["GITHUB_EVENT_NAME"], payload, os.environ["GITHUB_SHA"])
    except (KeyError, OSError, ValueError):
        full = True
    with open(os.environ["GITHUB_OUTPUT"], "a", encoding="utf-8") as handle:
        handle.write("full=" + str(full).lower() + "\n")
    message = "Full qualification required" if full else "Documentation-only: expensive analysis not applicable; secret scan retained"
    print(message)
    with open(os.environ["GITHUB_STEP_SUMMARY"], "a", encoding="utf-8") as handle:
        handle.write("### CI change scope\n\n" + message + "\n")


if __name__ == "__main__":
    main()
