"""Check the repository from any working directory without modifying it."""
import re
import subprocess
from pathlib import Path
from urllib.parse import unquote, urlsplit

ROOT = Path(__file__).resolve().parents[2]


def git(*args):
    return subprocess.check_output(["git", *args], cwd=ROOT, text=True)


paths = git("ls-files", "-z", "--cached", "--others", "--exclude-standard").split("\0")
files = {ROOT / name for name in paths if name and (ROOT / name).is_file()}
issues = []
trees = git("worktree", "list", "--porcelain")
print(trees)
if trees.count("worktree ") > 4:
    issues.append("Worktree capacity exceeded")
for file in sorted(files):
    if file.stat().st_size > 25 * 1024 * 1024:
        print("Large file", file.relative_to(ROOT))
    if file.name in {"local.properties", ".env"} or file.suffix in {".jks", ".keystore", ".pem"}:
        issues.append(f"Local configuration exposed: {file.name}")
    if file.suffix not in {".md", ".html"}:
        continue
    content = file.read_text(encoding="utf-8")
    links = re.findall(r'\]\(([^)\n]+)\)', content) if file.suffix == ".md" else []
    links.extend(re.findall(r'(?:src|href)="([^"]+)"', content))
    for link in links:
        url = urlsplit(link)
        if not url.path or url.scheme or url.netloc:
            continue
        dest = (file.parent / unquote(url.path)).resolve()
        if dest not in files and not (dest.is_dir() and dest.is_relative_to(ROOT)):
            issues.append(f"{file.relative_to(ROOT)} -> {link}")
print(f"{len(files)} files, {len(issues)} issues")
for issue in issues:
    print(issue)
raise SystemExit(bool(issues))
