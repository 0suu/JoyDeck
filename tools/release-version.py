#!/usr/bin/env python3
"""Calculate the Android versionCode and GitHub tag for a distribution build."""

import argparse
from pathlib import Path
import re


VERSION = re.compile(
    r"(0|[1-9][0-9]{0,3})\.(0|[1-9][0-9]?)\.(0|[1-9][0-9]?)"
    r"(?:-[A-Za-z0-9-]+(?:\.[A-Za-z0-9-]+)*)?"
)
TAG = re.compile(r"v" + VERSION.pattern + r"(?:\+build\.([0-9]{2}))?")


def version_code(match, build):
    major, minor, patch = map(int, match.group(1, 2, 3))
    return major * 1_000_000 + minor * 10_000 + patch * 100 + build


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("version")
    parser.add_argument("build", help="Build number within this version, 00–99")
    parser.add_argument("--published-tags", type=Path, help="Existing APK tags, one per line")
    args = parser.parse_args()

    match = VERSION.fullmatch(args.version)
    if not match or len(args.version) > 64:
        parser.error("Use MAJOR.MINOR.PATCH, optionally followed by a prerelease suffix. Minor and patch must be 0–99.")
    if not re.fullmatch(r"[0-9]{1,2}", args.build):
        parser.error("Build number must be 00–99.")
    build = int(args.build)
    code = version_code(match, build)
    if not 1 <= code <= 2_100_000_000:
        parser.error("Android versionCode must be 1–2100000000.")

    if args.published_tags:
        for tag in args.published_tags.read_text().splitlines():
            published = TAG.fullmatch(tag)
            if published and version_code(published, int(published[4] or 0)) >= code:
                parser.error(f"versionCode {code} must exceed the versionCode of {tag}.")

    tag = f"v{args.version}"
    if build:
        tag += f"+build.{build:02d}"
    print(f"version_code={code}")
    print(f"tag={tag}")


if __name__ == "__main__":
    main()
