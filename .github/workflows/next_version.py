#!/usr/bin/env python3
"""Compute the next semantic version tag and Android versionCode from Git tags."""

from __future__ import annotations

import argparse
import re
import subprocess
import sys
from pathlib import Path

BASE_VERSION_DEFAULT = "1.0.1"
BASE_BUILD_DEFAULT = 1_000_001

CORE_RE = re.compile(r"^(\d+)\.(\d+)\.(\d+)$")
APP_VERSION_NAME_RE = re.compile(
    r'val\s+appVersionName[\s\S]{0,200}?\?:\s*"(\d+)\.(\d+)\.(\d+)(?:-[0-9A-Za-z.-]+)?"'
)
LITERAL_VERSION_NAME_RE = re.compile(
    r'\bversionName\s*=\s*"(\d+)\.(\d+)\.(\d+)(?:-[0-9A-Za-z.-]+)?"'
)
APP_VERSION_CODE_RE = re.compile(
    r"val\s+appVersionCode[\s\S]{0,200}?\?:\s*(\d+)"
)
LITERAL_VERSION_CODE_RE = re.compile(r"\bversionCode\s*=\s*(\d+)")
V_TAG_RE = re.compile(r"^v(\d+)\.(\d+)\.(\d+)(?:-([0-9A-Za-z.-]+))?$")
PRE_NUM_RE = re.compile(r"^pre\.(\d+)$")
LEGACY_TAG_RE = re.compile(r"^(\d+)\.(\d+)\.(\d+)(?:\+(\d+))?$")


def parse_core(raw: str) -> tuple[int, int, int]:
    match = CORE_RE.match(raw.strip())
    if not match:
        raise ValueError(f"Invalid semantic version core: {raw!r}")
    return int(match.group(1)), int(match.group(2)), int(match.group(3))


def read_gradle_version(gradle_path: Path) -> tuple[tuple[int, int, int], int]:
    if not gradle_path.is_file():
        return (0, 0, 0), 0
    content = gradle_path.read_text(encoding="utf-8")

    core = (0, 0, 0)
    name_match = APP_VERSION_NAME_RE.search(content) or LITERAL_VERSION_NAME_RE.search(content)
    if name_match:
        core = (int(name_match.group(1)), int(name_match.group(2)), int(name_match.group(3)))

    build = 0
    code_match = APP_VERSION_CODE_RE.search(content) or LITERAL_VERSION_CODE_RE.search(content)
    if code_match:
        build = int(code_match.group(1))

    return core, build


def list_git_tags() -> list[str]:
    result = subprocess.run(
        ["git", "tag", "--list"],
        check=True,
        capture_output=True,
        text=True,
    )
    return [line.strip() for line in result.stdout.splitlines() if line.strip()]


def _v_tag_sort_key(tag: str) -> tuple[int, int, int, int, int, str]:
    match = V_TAG_RE.match(tag)
    assert match is not None
    major, minor, patch = int(match.group(1)), int(match.group(2)), int(match.group(3))
    pre = match.group(4)
    if pre is None:
        return (major, minor, patch, 1, 0, "")
    pre_match = PRE_NUM_RE.match(pre)
    pre_num = int(pre_match.group(1)) if pre_match else 0
    return (major, minor, patch, 0, pre_num, pre)


def find_previous_tag(tags: list[str]) -> str:
    v_tags = [tag for tag in tags if V_TAG_RE.match(tag)]
    if v_tags:
        return max(v_tags, key=_v_tag_sort_key)

    legacy: list[tuple[tuple[int, int, int, int], str]] = []
    for tag in tags:
        match = LEGACY_TAG_RE.match(tag)
        if match:
            key = (
                int(match.group(1)),
                int(match.group(2)),
                int(match.group(3)),
                int(match.group(4)) if match.group(4) else 0,
            )
            legacy.append((key, tag))
    if legacy:
        return max(legacy, key=lambda item: item[0])[1]
    return ""


def compute_next_version(
    *,
    tags: list[str],
    release_type: str,
    bump: str,
    run_number: int,
    base_version: str = BASE_VERSION_DEFAULT,
    base_build: int = BASE_BUILD_DEFAULT,
    gradle_core: tuple[int, int, int] = (0, 0, 0),
    gradle_build: int = 0,
) -> dict[str, str]:
    if release_type not in ("pre-release", "release"):
        raise ValueError(f"Unsupported release_type: {release_type!r}")
    if bump not in ("patch", "minor", "major"):
        raise ValueError(f"Unsupported bump: {bump!r}")
    if run_number < 1:
        raise ValueError(f"run_number must be >= 1, got {run_number}")

    floor_core = max(parse_core(base_version), gradle_core)
    floor_build = max(base_build, gradle_build)

    existing_tags = set(tags)
    all_v_tag_count = 0
    stable_cores: set[tuple[int, int, int]] = set()
    active_pre_cores: set[tuple[int, int, int]] = set()
    pre_max_by_core: dict[tuple[int, int, int], int] = {}

    for tag in tags:
        match = V_TAG_RE.match(tag)
        if not match:
            continue
        all_v_tag_count += 1
        core = (int(match.group(1)), int(match.group(2)), int(match.group(3)))
        if core < floor_core:
            continue
        pre = match.group(4)
        if pre is None:
            stable_cores.add(core)
        else:
            active_pre_cores.add(core)
            pre_match = PRE_NUM_RE.match(pre)
            if pre_match:
                pre_num = int(pre_match.group(1))
                pre_max_by_core[core] = max(pre_max_by_core.get(core, 0), pre_num)

    latest_stable = max(stable_cores) if stable_cores else None

    if latest_stable is None:
        if bump == "major":
            bumped_core = (floor_core[0] + 1, 0, 0)
        elif bump == "minor":
            bumped_core = (floor_core[0], floor_core[1] + 1, 0)
        else:
            bumped_core = floor_core
    else:
        if bump == "major":
            bumped_core = (latest_stable[0] + 1, 0, 0)
        elif bump == "minor":
            bumped_core = (latest_stable[0], latest_stable[1] + 1, 0)
        else:
            bumped_core = (latest_stable[0], latest_stable[1], latest_stable[2] + 1)

    unreleased_pre_cores = [
        core
        for core in active_pre_cores
        if latest_stable is None or core > latest_stable
    ]
    target_core = max([bumped_core, *unreleased_pre_cores])

    core_str = f"{target_core[0]}.{target_core[1]}.{target_core[2]}"
    if release_type == "pre-release":
        next_pre = pre_max_by_core.get(target_core, 0) + 1
        build_name = f"{core_str}-pre.{next_pre}"
    else:
        build_name = core_str

    tag = f"v{build_name}"
    if tag in existing_tags:
        raise ValueError(f"Computed tag {tag!r} already exists in repository tags")

    build_number = floor_build + max(run_number, all_v_tag_count + 1)
    previous_tag = find_previous_tag(tags)

    return {
        "tag": tag,
        "build_name": build_name,
        "build_number": str(build_number),
        "full_version": f"{build_name}+{build_number}",
        "is_prerelease": "true" if release_type == "pre-release" else "false",
        "previous_tag": previous_tag,
    }


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--release-type",
        choices=("pre-release", "release"),
        default="pre-release",
    )
    parser.add_argument(
        "--bump",
        choices=("patch", "minor", "major"),
        default="patch",
    )
    parser.add_argument("--run-number", type=int, default=1)
    parser.add_argument("--base-version", default=BASE_VERSION_DEFAULT)
    parser.add_argument("--base-build", type=int, default=BASE_BUILD_DEFAULT)
    parser.add_argument("--gradle-file", type=Path, default=Path("app/build.gradle.kts"))
    parser.add_argument(
        "--tags",
        default=None,
        help="Optional comma-separated tag list override (for testing).",
    )
    parser.add_argument(
        "--github-output",
        type=Path,
        default=None,
        help="Optional path to append key=value outputs (e.g. $GITHUB_OUTPUT).",
    )
    args = parser.parse_args(argv)

    tags = (
        [t.strip() for t in args.tags.split(",") if t.strip()]
        if args.tags is not None
        else list_git_tags()
    )
    gradle_core, gradle_build = read_gradle_version(args.gradle_file)

    result = compute_next_version(
        tags=tags,
        release_type=args.release_type,
        bump=args.bump,
        run_number=args.run_number,
        base_version=args.base_version,
        base_build=args.base_build,
        gradle_core=gradle_core,
        gradle_build=gradle_build,
    )

    lines = [f"{key}={value}" for key, value in result.items()]
    for line in lines:
        print(line)

    if args.github_output is not None:
        with args.github_output.open("a", encoding="utf-8") as fh:
            for line in lines:
                fh.write(f"{line}\n")

    return 0


if __name__ == "__main__":
    sys.exit(main())
