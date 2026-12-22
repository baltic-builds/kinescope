#!/usr/bin/env python3
"""Hotfix 2 for 001.py: normalise trailing blank lines produced by patches.

Problem fixed:
    The 001.py verification step runs `git diff --check`, which rejected
    app/src/main/java/com/kinescope/app/BypassDashboard.kt because the patched
    body ended with an extra blank line ("new blank line at EOF").

What this hotfix does:
    * parses 001.py with `ast` and finds every top-level `patch_*` function;
    * inserts a small decorator that strips surplus blank lines at the very end
      of any string (or tuple whose first item is a string) returned by them;
    * the original file ending is otherwise preserved, so untouched files stay
      byte-identical and the three-pass idempotency check keeps working;
    * keeps a numbered backup of 001.py and refuses to write a file that does
      not compile.

It never edits Kotlin sources and never runs Gradle or git.
The hotfix is idempotent: a second run reports that nothing is left to do.

Usage:
    python3 hotfix2.py
    python3 001.py --dry-run --offline-reference
    python3 001.py
"""

from __future__ import annotations

import ast
import os
import sys
import tempfile
from pathlib import Path

TARGET = Path("001.py")
MARKER = "HOTFIX2_EOF_NORMALIZER"
DECORATOR = "_hotfix2_normalize_eof"

HELPER = r'''

# HOTFIX2_EOF_NORMALIZER: patched bodies must not end with blank lines,
# otherwise `git diff --check` reports "new blank line at EOF".
import functools as _hotfix2_functools
import re as _hotfix2_re

_HOTFIX2_TAIL = _hotfix2_re.compile(r"(?:\n[ \t\r]*)+\n\Z")


def _hotfix2_normalize_eof(function):
    def normalize(value):
        if isinstance(value, str):
            return _HOTFIX2_TAIL.sub("\n", value, count=1)
        if type(value) is tuple and value and isinstance(value[0], str):
            return (normalize(value[0]),) + value[1:]
        return value

    @_hotfix2_functools.wraps(function)
    def wrapper(*args, **kwargs):
        return normalize(function(*args, **kwargs))

    return wrapper


'''


def fail(message: str) -> None:
    print(f"ERROR: {message}", file=sys.stderr)
    raise SystemExit(1)


def has_decorator(node: ast.FunctionDef) -> bool:
    for item in node.decorator_list:
        if isinstance(item, ast.Name) and item.id == DECORATOR:
            return True
    return False


def backup_path() -> Path:
    candidate = TARGET.with_name(TARGET.name + ".before-hotfix2.bak")
    index = 2
    while candidate.exists():
        candidate = TARGET.with_name(f"{TARGET.name}.before-hotfix2.{index}.bak")
        index += 1
    return candidate


def main() -> None:
    if not TARGET.is_file():
        fail("001.py was not found; run this from the repository root")

    original = TARGET.read_text(encoding="utf-8")

    if MARKER in original:
        print("Hotfix 2 is already applied to 001.py; nothing to do.")
        return

    try:
        tree = ast.parse(original)
    except SyntaxError as error:
        fail(f"001.py does not parse before the hotfix: {error}")

    starts: list[int] = []
    for node in tree.body:
        if not isinstance(node, ast.FunctionDef):
            continue
        if not node.name.startswith("patch_"):
            continue
        if has_decorator(node):
            continue
        first = min([node.lineno] + [item.lineno for item in node.decorator_list])
        starts.append(first)

    if not starts:
        fail("no top-level patch_* functions found in 001.py; nothing was changed")

    lines = original.splitlines(keepends=True)
    if original and not original.endswith("\n"):
        lines[-1] += "\n"

    # Insert from the bottom so earlier line numbers stay valid.
    for line_number in sorted(set(starts), reverse=True):
        lines.insert(line_number - 1, f"@{DECORATOR}\n")

    # The helper goes above the first decorated function.
    first_index = min(starts) - 1
    lines.insert(first_index, HELPER)

    updated = "".join(lines)

    try:
        ast.parse(updated)
        compile(updated, str(TARGET), "exec")
    except SyntaxError as error:
        fail(f"the hotfixed script would not compile ({error}); 001.py was not changed")

    backup = backup_path()
    backup.write_text(original, encoding="utf-8")

    descriptor, temporary_name = tempfile.mkstemp(
        prefix="001.py.", suffix=".tmp", dir=str(TARGET.parent or Path("."))
    )
    try:
        with os.fdopen(descriptor, "w", encoding="utf-8", newline="") as handle:
            handle.write(updated)
        os.replace(temporary_name, TARGET)
    except BaseException:
        try:
            os.unlink(temporary_name)
        except OSError:
            pass
        raise

    print(f"Hotfix 2 applied to 001.py ({len(set(starts))} patch functions wrapped).")
    print(f"Original script backup: {backup}")
    print("Kotlin source files were not edited.")
    print("Python syntax check: passed.")
    print("Next: python3 001.py")


if __name__ == "__main__":
    main()