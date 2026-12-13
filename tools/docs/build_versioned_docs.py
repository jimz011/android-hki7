#!/usr/bin/env python3
"""Builds the documentation site with a version selector.

Google Play usually ships a release or two after GitHub does, so readers need the docs that match
the version they actually have installed. This builds one copy of the site per release:

    site/
      versions.json        read by Material's version selector
      index.html           redirects to the newest release
      <x.y.z>/             one site per GitHub release tag (the newest MAX_RELEASES)
      dev/                 the current checkout, when it is ahead of the newest release
      faq/index.html, …    redirects from the old unversioned URLs to the newest release

The newest release is built from the checkout instead of its tag while the checkout still carries
that release's version and contains the tag: docs corrected after a release is published then go
live without moving the tag. Older releases always build from their tags.

Material reads versions.json in the same format the `mike` tool writes (provider: mike), so no
gh-pages branch is needed: the whole tree is uploaded as one GitHub Pages artifact.

Usage:
    python tools/docs/build_versioned_docs.py            # every version (CI on main and tags)
    python tools/docs/build_versioned_docs.py --current  # only the checkout, strict (pull requests)

Needs the full git history and tags (actions/checkout with fetch-depth: 0).
"""

from __future__ import annotations

import argparse
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SITE = ROOT / "site"
SITE_URL = "https://jimz011.github.io/android-hki7/"
# Releases older than this many stay out of the selector. The newest few cover every version still
# installed from Play, and each extra version adds a full site build to every docs deploy.
MAX_RELEASES = 4
RELEASE_TAG = re.compile(r"^v?(\d+)\.(\d+)\.(\d+)$")
DEV = "dev"


def git(*args: str) -> str:
    return subprocess.run(
        ["git", *args], cwd=ROOT, check=True, capture_output=True, text=True
    ).stdout.strip()


def release_tags() -> list[str]:
    """Release tags that contain a docs site, newest first. Pre-release tags (beta) are skipped."""
    tags = []
    for tag in git("tag", "--list").splitlines():
        match = RELEASE_TAG.match(tag)
        if not match:
            continue
        has_docs = subprocess.run(
            ["git", "cat-file", "-e", f"{tag}:mkdocs.yml"], cwd=ROOT, capture_output=True
        ).returncode == 0
        if has_docs:
            tags.append((tuple(int(part) for part in match.groups()), tag))
    return [tag for _, tag in sorted(tags, reverse=True)[:MAX_RELEASES]]


def app_version() -> str:
    gradle = (ROOT / "app" / "build.gradle.kts").read_text(encoding="utf-8")
    match = re.search(r'versionName\s*=\s*"([^"]+)"', gradle)
    return match.group(1) if match else "unreleased"


def mkdocs_build(source: Path, version: str, strict: bool) -> None:
    """Builds the site in [source] into site/<version>/, with the version selector switched on.

    The selector is added through a small config that INHERITs the version's own mkdocs.yml, so
    older tags build exactly as they were written and need no changes of their own.
    """
    config = source / "mkdocs.versioned.yml"
    config.write_text(
        "INHERIT: mkdocs.yml\n"
        f"site_url: {SITE_URL}{version}/\n"
        "extra:\n"
        "  version:\n"
        "    provider: mike\n",
        encoding="utf-8",
    )
    command = [sys.executable, "-m", "mkdocs", "build", "-f", str(config), "-d", str(SITE / version)]
    if strict:
        command.append("--strict")
    try:
        subprocess.run(command, cwd=source, check=True)
    finally:
        config.unlink(missing_ok=True)


def checkout_contains(tag: str) -> bool:
    """True when the checkout has everything [tag] has: it is that commit or a later one."""
    return subprocess.run(
        ["git", "merge-base", "--is-ancestor", tag, "HEAD"], cwd=ROOT, capture_output=True
    ).returncode == 0


def build_tag(tag: str) -> None:
    with tempfile.TemporaryDirectory(prefix=f"hki7-docs-{tag}-") as temp:
        worktree = Path(temp) / "src"
        git("worktree", "add", "--detach", str(worktree), tag)
        try:
            # Older sites are rebuilt as they were; a warning in one of them must not block today's
            # deploy, so only the current checkout is built strictly.
            mkdocs_build(worktree, tag.lstrip("v"), strict=False)
        finally:
            git("worktree", "remove", "--force", str(worktree))


def redirect_page(relative: str, canonical: str) -> str:
    """A stub that forwards to [relative]. The link is relative so it also works on a local preview
    or if the site moves; search engines get the absolute address through the canonical link."""
    return (
        "<!doctype html>\n<html lang=\"en\"><head><meta charset=\"utf-8\">\n"
        f"<title>Redirecting…</title>\n<link rel=\"canonical\" href=\"{canonical}\">\n"
        f"<meta http-equiv=\"refresh\" content=\"0; url={relative}\">\n"
        f"<script>location.replace({json.dumps(relative)} + location.search + location.hash)</script>\n"
        f"</head><body><a href=\"{relative}\">Continue to {canonical}</a></body></html>\n"
    )


def write_root_redirects(latest: str) -> None:
    """Keeps the old unversioned URLs working: each page of the newest release gets a stub at its
    old address. README links, the Play privacy-policy URL and search results all point there."""
    latest_dir = SITE / latest
    for page in latest_dir.rglob("index.html"):
        relative = page.parent.relative_to(latest_dir).as_posix()
        if relative == ".":
            relative = ""
        stub = SITE / relative / "index.html"
        if stub.exists():
            continue
        stub.parent.mkdir(parents=True, exist_ok=True)
        suffix = f"{relative}/" if relative else ""
        up = "../" * (relative.count("/") + 1) if relative else ""
        stub.write_text(
            redirect_page(f"{up}{latest}/{suffix}", f"{SITE_URL}{latest}/{suffix}"), encoding="utf-8"
        )
    shutil.copyfile(latest_dir / "404.html", SITE / "404.html")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawTextHelpFormatter)
    parser.add_argument("--current", action="store_true", help="build only the current checkout")
    args = parser.parse_args()

    # Empty the output rather than replacing the folder: on Windows a shell sitting in site/ keeps
    # the folder itself locked, though its contents can still go.
    SITE.mkdir(exist_ok=True)
    for child in SITE.iterdir():
        if child.is_dir():
            shutil.rmtree(child)
        else:
            child.unlink()

    if args.current:
        mkdocs_build(ROOT, DEV, strict=True)
        return

    tags = release_tags()
    current = app_version()
    released = {tag.lstrip("v") for tag in tags}
    # The checkout gets its own entry only while it is ahead of the newest release; on a release
    # commit it would just duplicate that release.
    include_dev = current not in released

    versions = []
    if include_dev:
        mkdocs_build(ROOT, DEV, strict=True)
        versions.append({"version": DEV, "title": f"{current} (in development)", "aliases": []})
    for index, tag in enumerate(tags):
        version = tag.lstrip("v")
        if index == 0 and version == current and checkout_contains(tag):
            # Still the newest release's version: what is on main now are corrections to that
            # release's docs (made after it was tagged), so they are what its readers should see.
            mkdocs_build(ROOT, version, strict=True)
        else:
            build_tag(tag)
        versions.append({
            "version": version,
            "title": f"{version} (latest)" if index == 0 else version,
            "aliases": ["latest"] if index == 0 else [],
        })

    if not tags:
        # No release yet: the checkout is all there is, so it is what the root points at.
        latest = DEV
    else:
        latest = tags[0].lstrip("v")

    (SITE / "versions.json").write_text(json.dumps(versions, indent=2) + "\n", encoding="utf-8")
    write_root_redirects(latest)
    (SITE / ".nojekyll").touch()
    print(f"Built {', '.join(v['version'] for v in versions)}; root redirects to {latest}.")


if __name__ == "__main__":
    os.chdir(ROOT)
    main()
