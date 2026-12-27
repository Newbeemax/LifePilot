"""LifePilot Git checks. Read the index, never working-tree copies of staged files."""

import argparse
import json
import re
import subprocess
import sys
import tomllib
import xml.etree.ElementTree as ET
from pathlib import Path

TYPES = "feat|fix|docs|refactor|test|perf|build|ci|chore|revert"
BRANCH = re.compile(rf"(?:main|develop|(?:{TYPES})/[a-z0-9]+(?:-[a-z0-9]+)*)")
SUBJECT = re.compile(rf"(?:{TYPES})(?:\([a-z0-9][a-z0-9.-]*\))?!?: \S.*")
MIGRATION = re.compile(r"db/V[0-9]+__[^/]+\.sql")
PRIVATE = re.compile(
    r"(^|/)(\.local|\.venv|node_modules|target|__pycache__|\.aws|\.ssh)(/|$)"
    r"|(^|/)\.env($|\.(?!example$))|(^|/)(id_rsa|id_ed25519|credentials\.json)$"
    r"|\.(dpapi|key|pem|p12|pfx|lpb|db|sqlite3?|log|dump|sql\.gz)$|\.(db|sqlite3?)-"
    r"|^(desktop/dist|desktop/src-tauri/gen)/",
    re.I,
)
# High-signal text checks only. Do not print matching lines or secret values.
SIGNATURE = (
    r"-----BEGIN ([A-Z0-9]+ )*PRIVATE KEY-----"
    r"""|^[[:space:]]*(password|api[_-]?key|token|secret)[[:space:]]*[:=][[:space:]]*["'][^"'$]{6,}["']"""
)


def git(*args, allowed=(0,)):
    result = subprocess.run(["git", *args], stdout=subprocess.PIPE, check=False)
    if result.returncode not in allowed:
        raise RuntimeError(f"git {args[0]} failed ({result.returncode})")
    return result.stdout.decode("utf-8", errors="surrogateescape")


def names(*args, allowed=(0,)):
    return set(filter(None, git(*args, allowed=allowed).split("\0")))


def staged(path):
    return git("show", ":" + path)


def check_subject(text):
    title = text.split("\n", 1)[0].rstrip()
    if title.startswith(('Revert "', 'Merge branch ', 'Merge pull request ')):
        return []
    if len(title) > 72 or not SUBJECT.fullmatch(title):
        return ["Expected type(scope): summary, up to 72 characters. Scope is optional."]
    return []


def check_documents(files):
    issues = []
    for path in sorted(files):
        if not path.startswith("docs/"):
            continue
        if path.startswith("docs/figures/"):
            match = re.fullmatch(r"(.+)_(CH|EN)\.png", path)
            if match:
                other = "EN" if match[2] == "CH" else "CH"
                if f"{match[1]}_{other}.png" not in files:
                    issues.append(f"Missing paired figure for {path}")
        elif path.endswith((".md", ".docx")):
            match = re.fullmatch(r"(.+)_(CH|EN)\.(md|docx)", path)
            if not match:
                issues.append(f"Expected _CH or _EN suffix: {path}")
            else:
                for lang in ("CH", "EN"):
                    for ext in ("md", "docx"):
                        peer = f"{match[1]}_{lang}.{ext}"
                        if peer not in files:
                            issues.append(f"Missing document: {peer}")
    return sorted(set(issues))


def versions():
    def read(path):
        return json.loads(staged("desktop/" + path))

    lock = read("package-lock.json")
    cargo = tomllib.loads(staged("desktop/src-tauri/Cargo.lock"))
    manifest = tomllib.loads(staged("desktop/src-tauri/Cargo.toml"))
    crate = manifest["package"]
    return {
        read("package.json")["version"], lock["version"], lock["packages"][""]["version"],
        read("src-tauri/tauri.conf.json")["version"], crate["version"],
        next(p["version"] for p in cargo["package"] if p["name"] == crate["name"]),
        ET.fromstring(staged("backend/pom.xml")).findtext("{*}version"),
    }


def check_index(base=None, tag=None, history=False):
    errors = []
    paths = names("ls-files", "--cached", "-z")
    sensitive = names("grep", "--cached", "-IlziE", "-e", SIGNATURE, "--", allowed=(0, 1))
    if history:
        # Only collect names from history. Never show file contents.
        opts = ("log", "--all", "--format=", "--name-only", "--no-renames", "-z")
        paths_to_check = paths | names(*opts)
        sensitive |= names(*opts, "--regexp-ignore-case", "-G" + SIGNATURE)
    else:
        paths_to_check = paths
    for path in sorted(paths_to_check):
        if PRIVATE.search(path):
            errors.append(f"Private or generated path: {path!r}")
    for path in sorted(sensitive):
        errors.append(f"Review possible credential in {path!r}")
    errors += check_documents(paths)
    if base is not None:
        length = {"sha1": 40, "sha256": 64}[git("rev-parse", "--show-object-format").strip()]
        if len(base) != length or not re.fullmatch("[0-9a-f]+", base):
            raise ValueError("Expected a full base commit ID for this repository")
    against = [base] if base else []
    changed = names("diff", "--cached", "--no-renames", "--diff-filter=MDT", "--name-only",
                    "-z", *against, "--", "db/")
    errors += [f"Add a new migration instead of editing {p}" for p in sorted(changed)
               if MIGRATION.fullmatch(p)]
    if git("diff", "--cached", "--check", *against, "--", allowed=(0, 2)):
        errors.append("Whitespace errors in staged changes. Check git diff --cached --check.")
    values = versions()
    if len(values) != 1 or None in values:
        errors.append("Desktop and Java versions disagree. Check manifests and lockfiles.")
    elif not re.fullmatch(r"(?:0|[1-9]\d*)(?:\.(?:0|[1-9]\d*)){2}", next(iter(values))):
        errors.append("Expected a numeric major.minor.patch application version.")
    elif tag is not None and tag != "v" + next(iter(values)):
        errors.append("Tag does not match the shared application version.")
    return errors


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--message-file", type=Path, help="Validate just the commit title")
    parser.add_argument("--branch", help="Check this branch name in CI")
    parser.add_argument("--base", help="Compare the index with this base commit ID")
    parser.add_argument("--title", help="Check a pull request title")
    parser.add_argument("--tag", help="Compare a candidate tag with the staged versions")
    parser.add_argument("--history", action="store_true", help="Also screen local Git history")
    args = parser.parse_args()
    if args.message_file:
        errors = check_subject(args.message_file.read_text(encoding="utf-8-sig"))
    else:
        branch = args.branch if args.branch is not None else git("branch", "--show-current").strip()
        errors = check_index(args.base, args.tag, args.history)
        if branch and not BRANCH.fullmatch(branch):
            errors.append("Expected main, develop or type/lowercase-hyphenated-topic.")
        if args.title is not None:
            errors += check_subject(args.title)
    if errors:
        for error in errors:
            print(error, file=sys.stderr)
        return 1
    print("LifePilot Git checks passed.")
    return 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except (OSError, RuntimeError, ValueError, KeyError, StopIteration, ET.ParseError) as exc:
        sys.exit(f"Cannot verify repository ({type(exc).__name__}). Check paths and manifests.")
