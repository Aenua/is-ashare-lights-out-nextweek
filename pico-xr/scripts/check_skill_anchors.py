#!/usr/bin/env python3
"""Verify that documentation references real code.

Checks every Markdown file in the repository root and ``skills/``:

1. "代码锚点" lines of the form ``- `path` → `Ident`, `Ident2` `` — the file must exist and every
   identifier must appear in it as literal text.
2. Repository-relative paths written in backticks (``app/...``, ``skills/...``, ``scripts/...``,
   ``docs/...``) and ``../<skill>/SKILL.md`` references — the target must exist.
3. Relative Markdown links ``[text](target)`` — the target file must exist.

Supports both the standalone XR repository (where Python sources live under
``app/src/main/python/src/``) and the monorepo ``pico-xr/`` subdirectory (where Python sources
are synced at build time from ``../src/``).

Exit code 0 when everything resolves, 1 otherwise. Standard library only.
"""

from __future__ import annotations

import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
ANCHOR_LINE = re.compile(r"^\s*-\s*`([^`]+)`\s*(?:→|->)\s*(.+)$")
BACKTICK = re.compile(r"`([^`]+)`")
LINK = re.compile(r"\[[^\]]*\]\(([^)\s]+)\)")
REPO_PATH = re.compile(r"^(?:app|skills|scripts|docs)/[\w./-]+$")
SKILL_REL = re.compile(r"^\.\./[\w-]+/SKILL\.md$")
EMBEDDED_PY_PREFIX = "app/src/main/python/src/"


def resolve_repo_path(rel: str) -> pathlib.Path:
    direct = ROOT / rel
    if direct.exists():
        return direct
    norm = rel.replace("\\", "/")
    if norm.startswith(EMBEDDED_PY_PREFIX):
        monorepo_fallback = ROOT.parent / "src" / norm[len(EMBEDDED_PY_PREFIX) :]
        if monorepo_fallback.exists():
            return monorepo_fallback
    elif norm == "app/src/main/python/src":
        monorepo_dir = ROOT.parent / "src"
        if monorepo_dir.exists():
            return monorepo_dir
    return direct


def resolve_relative_link(md_dir: pathlib.Path, path_part: str) -> pathlib.Path:
    direct = (md_dir / path_part).resolve()
    if direct.exists():
        return direct
    try:
        rel_to_root = direct.relative_to(ROOT).as_posix()
    except ValueError:
        return direct
    return resolve_repo_path(rel_to_root)


def markdown_files() -> list[pathlib.Path]:
    files = sorted(ROOT.glob("*.md"))
    files += sorted((ROOT / "docs").glob("*.md"))
    files += sorted((ROOT / "skills").glob("*/SKILL.md"))
    return files


def check_file(md: pathlib.Path) -> tuple[int, list[str]]:
    errors: list[str] = []
    checked = 0
    rel_md = md.relative_to(ROOT).as_posix()
    in_code_block = False
    for lineno, line in enumerate(md.read_text(encoding="utf-8").splitlines(), 1):
        if line.lstrip().startswith("```"):
            in_code_block = not in_code_block
            continue
        if in_code_block:
            continue

        anchor = ANCHOR_LINE.match(line)
        if anchor:
            target = resolve_repo_path(anchor.group(1))
            idents = BACKTICK.findall(anchor.group(2))
            if not target.is_file():
                errors.append(f"{rel_md}:{lineno}: anchor file not found: {anchor.group(1)}")
            else:
                text = target.read_text(encoding="utf-8", errors="replace")
                for ident in idents:
                    checked += 1
                    if ident not in text:
                        errors.append(f"{rel_md}:{lineno}: `{ident}` not found in {anchor.group(1)}")
            continue

        for token in BACKTICK.findall(line):
            token = token.strip()
            if REPO_PATH.match(token):
                checked += 1
                if not resolve_repo_path(token).exists():
                    errors.append(f"{rel_md}:{lineno}: path not found: {token}")
            elif SKILL_REL.match(token):
                checked += 1
                if not (md.parent / token).resolve().is_file():
                    errors.append(f"{rel_md}:{lineno}: skill reference not found: {token}")

        for target in LINK.findall(line):
            if re.match(r"^[a-z]+://", target) or target.startswith(("#", "mailto:")):
                continue
            path_part = target.split("#", 1)[0]
            if not path_part:
                continue
            checked += 1
            if not resolve_relative_link(md.parent, path_part).exists():
                errors.append(f"{rel_md}:{lineno}: link target not found: {target}")
    return checked, errors


def main() -> int:
    total = 0
    all_errors: list[str] = []
    files = markdown_files()
    for md in files:
        checked, errors = check_file(md)
        total += checked
        all_errors.extend(errors)
    for err in all_errors:
        print(f"FAIL {err}")
    status = "OK" if not all_errors else "FAILED"
    print(f"{status}: {len(files)} markdown files, {total} references checked, {len(all_errors)} problems")
    return 0 if not all_errors else 1


if __name__ == "__main__":
    sys.exit(main())
