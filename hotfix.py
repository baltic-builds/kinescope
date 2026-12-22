#!/usr/bin/env python3
"""Minimal, guarded hotfix for Kinescope 001.py. Run from repository root."""

from pathlib import Path
import ast

TARGET = Path("001.py")
BACKUP = Path("001.py.before-hotfix.bak")
NEW_FUNCTION = 'def patch_windows_fluent(text: str) -> str:\n    """\n    Preserve patch 94\'s public component signatures and motion constants.\n\n    Fluent.kt uses one shared rememberSteps() clock for the busy ring and\n    indeterminate progress bar. Gate that clock at its single delay(stepMs)\n    rather than looking for literal delay(FluentMotion.RING_STEP_MS) calls.\n    """\n    marker = "private suspend fun awaitVisibleFrame001("\n\n    if marker in text:\n        if "awaitVisibleFrame001(stepMs)" not in text:\n            fail("Windows clock helper is present but has no verified shared-clock caller")\n        return text\n\n    require(text, "FluentMotion.RING_STEP_MS", "Windows stepping clock")\n    require(text, "private fun rememberSteps(stepMs: Long, steps: Int)", "Windows shared stepping clock")\n\n    wait_marker = "            delay(stepMs)"\n    if text.count(wait_marker) != 1:\n        fail(\n            "Windows Fluent.kt: expected exactly one delay(stepMs) "\n            f"inside rememberSteps(); found {text.count(wait_marker)}. "\n            "No files were changed."\n        )\n\n    text = once(\n        text,\n        wait_marker,\n        "            awaitVisibleFrame001(stepMs)",\n        "patch-94 shared stepping clock",\n    )\n\n    extra = r"""\n/**\n * Kinescope 001: stop advancing decorative busy clocks in the tray or\n * while all native frames are minimised. Network work remains independent.\n *\n * Visibility is sampled only by an already running busy indicator. There is\n * no permanent polling job when the interface is idle.\n */\nprivate suspend fun awaitVisibleFrame001(stepMs: Long) {\n    kotlinx.coroutines.delay(stepMs.coerceAtLeast(16L))\n\n    while (!desktopHasVisibleFrame001()) {\n        kotlinx.coroutines.delay(750L)\n    }\n}\n\nprivate fun desktopHasVisibleFrame001(): Boolean {\n    return try {\n        val frames = java.awt.Frame.getFrames()\n\n        // Do not block startup or a non-AWT test environment.\n        if (frames.isEmpty()) {\n            true\n        } else {\n            frames.any { frame ->\n                frame.isShowing &&\n                    (frame.extendedState and java.awt.Frame.ICONIFIED) == 0\n            }\n        }\n    } catch (_: java.awt.HeadlessException) {\n        true\n    } catch (_: SecurityException) {\n        true\n    }\n}\n"""\n\n    return append_code(text, extra)\n'

def main() -> int:
    if not TARGET.is_file():
        print("ERROR: run hotfix.py from the repository root; 001.py was not found.")
        return 2

    source = TARGET.read_text(encoding="utf-8")

    if "private suspend fun awaitVisibleFrame001(" in source and "awaitVisibleFrame001(stepMs)" in source:
        print("001.py already contains the hotfix. No changes made.")
        return 0

    start = source.find("def patch_windows_fluent(text: str) -> str:")
    end = source.find("\ndef patch_windows_power(text: str) -> str:", start)

    if start < 0 or end < 0:
        print("ERROR: expected patch_windows_fluent() boundaries were not found. No changes made.")
        return 3

    current = source[start:end]
    if "expected 1–8 patch-94 stepping waits" not in current:
        print("ERROR: function differs from the expected original version. No changes made.")
        return 4

    updated = source[:start] + NEW_FUNCTION + "\n\n" + source[end + 1:]

    try:
        ast.parse(updated, filename=str(TARGET))
    except SyntaxError as exc:
        print(f"ERROR: generated 001.py is invalid: {exc}. No changes made.")
        return 5

    if BACKUP.exists():
        print(f"ERROR: backup already exists: {BACKUP}. No changes made.")
        return 6

    BACKUP.write_text(source, encoding="utf-8", newline="")
    temp = TARGET.with_name("001.py.hotfix.tmp")
    temp.write_text(updated, encoding="utf-8", newline="")
    temp.replace(TARGET)

    print("Hotfix applied to 001.py.")
    print(f"Original script backup: {BACKUP}")
    print("Kotlin source files were not edited.")
    print("Python syntax check: passed.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
