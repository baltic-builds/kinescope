#!/usr/bin/env python3
"""Patch 86 -- HANDOFF.md names StrategyVerdict.kt (fixes the CI failure of patch 85).

WHY: `DocumentationTest.theHandoffFileMapNamesEverySourceFile` requires every file under app/src/main/java to be named in HANDOFF.md.
Patch 85 added `StrategyVerdict.kt` and did not list it, so `testDebugUnitTest` failed on the GitHub runner (the Codespaces build was
`assembleDebug`, which does not run the tests). Run `./gradlew --no-daemon testDebugUnitTest` (the app's tests), not only assembleDebug.

Idempotent: one exact-match edit with a marker only the replacement contains. Also folded into patch 85 (same marker), so either order works.
"""
import hashlib
import os
import re
import sys

ROOT = os.getcwd()


def norm(text):
    return text.replace("\r\n", "\n").rstrip() + "\n"


def sha(text):
    return hashlib.sha256(norm(text).encode("utf-8")).hexdigest()[:16]


def path(rel):
    return os.path.join(ROOT, rel)


def read(rel):
    with open(path(rel), encoding="utf-8", newline="") as f:
        return f.read()


def write(rel, text):
    os.makedirs(os.path.dirname(path(rel)), exist_ok=True)
    with open(path(rel), "w", encoding="utf-8", newline="\n") as f:
        f.write(text)


def die(msg):
    sys.exit("PATCH 86 STOPPED: " + msg)


def new_file(rel, text):
    if os.path.exists(path(rel)):
        if sha(read(rel)) == sha(text):
            print("  = " + rel + " (already there)")
            return
        die(rel + " exists and differs from what this patch ships; not overwriting it")
    write(rel, norm(text))
    print("  + " + rel)


def rewrite(rel, old_hash, text):
    """Replace a file shipped by an earlier patch: only when it is exactly the expected old version (or already the new one)."""
    if not os.path.exists(path(rel)):
        die(rel + " is missing")
    have = sha(read(rel))
    if have == sha(text):
        print("  = " + rel + " (already new)")
    elif have == old_hash:
        write(rel, norm(text))
        print("  ~ " + rel)
    else:
        die(rel + " is neither the expected old version (" + old_hash + ") nor the new one; it was edited by hand. Send it and I will merge.")


def edit(rel, old, new, marker):
    """One exact-match replacement. [marker] occurs in [new] and nowhere in the old file, so 'already applied' is never a false positive."""
    text = read(rel)
    if marker in text:
        print("  = " + rel + " [" + marker[:40] + "] (already applied)")
        return
    if text.count(old) != 1:
        die(rel + ": anchor found " + str(text.count(old)) + " times (need exactly 1): " + old[:70].replace("\n", "\\n"))
    write(rel, text.replace(old, new))
    print("  ~ " + rel + " [" + marker[:40] + "]")


HANDOFF_OLD = "- `StrategyShare.kt` -- the short good/bad list of the Strategies section of the Logs screen (patch 78; pure, `StrategyShareTest`; shared with the Windows build).\n"
HANDOFF_NEW = HANDOFF_OLD + "- `StrategyVerdict.kt` -- the best/worst rule of the strategy report (patch 85; a Wilson lower bound over weighted attempts: `v=top` / `v=out`, the `#best` / `#worst` digest, the `tag=preset|excluded` marks; pure, `StrategyVerdictTest`; shared with the Windows build). `tools/strategy_cut.py` applies the same rule to many reports (STRATEGY_ROUTER.md 7g).\n"
CHANGELOG_86 = """## Patch 86 -- HANDOFF.md names StrategyVerdict.kt

Patch 85 added `StrategyVerdict.kt` without listing it in the HANDOFF.md file map, and `DocumentationTest.theHandoffFileMapNamesEverySourceFile` failed on the CI runner. The map names it now. Lesson: a new file under `app/src/main/java` needs its HANDOFF.md line in the same patch, and the app's unit tests (`testDebugUnitTest`), not only `assembleDebug`, are the check before pushing.

"""


def main():
    if not os.path.isfile(path("HANDOFF.md")):
        die("run this from the repository root (HANDOFF.md not found)")
    print("HANDOFF.md")
    edit("HANDOFF.md", HANDOFF_OLD, HANDOFF_NEW, "- `StrategyVerdict.kt` -- the best/worst rule")
    print("CHANGELOG.md")
    cur = read("CHANGELOG.md")
    if "## Patch 86 -- HANDOFF.md names StrategyVerdict.kt" in cur:
        print("  = CHANGELOG.md (already applied)")
    else:
        m = re.search(r"^## Patch \d+", cur, flags=re.M)
        if not m:
            die("CHANGELOG.md: no '## Patch' heading found")
        write("CHANGELOG.md", cur[:m.start()] + CHANGELOG_86 + cur[m.start():])
        print("  ~ CHANGELOG.md")
    print("Patch 86 applied.")


if __name__ == "__main__":
    main()
