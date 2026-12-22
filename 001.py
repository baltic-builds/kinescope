#!/usr/bin/env python3
"""
Kinescope — 001.py
Baseline: patches 91–95.

Conservative reliability and interface sprint.

Run from the repository root:
    python3 001.py

Preview without writing:
    python3 001.py --dry-run

Run without the optional upstream comparison:
    python3 001.py --offline-reference

Scope:
    - Simplify Android Home and remove redundant animated indicators.
    - Preserve manual selection, accessibility and error recovery.
    - Reduce unnecessary desktop redraws while the window is hidden.
    - Reduce redundant Compose work and preference reads.
    - Protect existing results during connectivity interruptions.
    - Correct independent cold-start initialization of network classes.
    - Correct direct TCP address retries and fragmented HTTP status reads.
    - Add regression tests without adding Android runtime source files.
    - Run Android and Windows verification gates.
    - Leave documentation, release workflows and native components alone.

The upstream comparison is read-only. No upstream source or executable is
installed, imported into the project or executed.

This is a conservative subset of the router-v2 roadmap. It does not invent
an unverified control host, change DNS policy, introduce a shadow engine,
change native packet handling, fabricate per-flow measurements, or claim
that uncalibrated parameters have been validated on a real network.

Prepared from the supplied repository exports. Neither the live upstream
repository nor the actual Gradle builds were accessible during preparation.
Validation is performed against the checkout when this script runs.

No automatic commit, push, release, or deletion of unrelated files.
"""

from __future__ import annotations

import argparse
import difflib
import hashlib
import json
import os
import re
import shutil
import stat
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.request
import xml.etree.ElementTree as ET

from dataclasses import dataclass
from pathlib import Path
from typing import Callable


ROOT = Path(__file__).resolve().parent

APP = Path("app/src/main/java/com/kinescope/app")
TEST = Path("app/src/test/java/com/kinescope/app")
WIN = Path("windows/src/main/kotlin/com/kinescope/desktop")
WIN_UI = WIN / "ui"

MARKER = "Kinescope 001"
BACKUP_ROOT = ROOT / ".git" / "kinescope-patches"

REFERENCE_REPO = "romanvht/ByeByeDPI"
REFERENCE_API = "https://api.github.com/repos/" + REFERENCE_REPO

ALLOWED_SUFFIXES = {".kt"}

MAX_REFERENCE_BYTES = 4 * 1024 * 1024


class PatchError(RuntimeError):
    pass


@dataclass(frozen=True)
class Change:
    path: Path
    old: bytes
    new: bytes
    mode: int


def info(message: str) -> None:
    print(f"[001] {message}", flush=True)


def warn(message: str) -> None:
    print(f"[001] WARNING: {message}", file=sys.stderr, flush=True)


def fail(message: str) -> None:
    raise PatchError(message)


def sha(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def absolute(relative: Path) -> Path:
    relative = Path(relative)

    if relative.is_absolute() or ".." in relative.parts:
        fail(f"Unsafe path: {relative}")

    path = ROOT / relative

    if path.is_symlink():
        fail(f"Refusing to modify a symbolic link: {relative}")

    try:
        path.resolve().relative_to(ROOT)
    except ValueError:
        fail(f"Path escapes the repository: {relative}")

    return path


def read(relative: Path) -> str:
    path = absolute(relative)

    if not path.is_file():
        fail(f"Required file is missing: {relative}")

    return path.read_bytes().decode("utf-8").replace("\r\n", "\n")


def require(text: str, needle: str, label: str) -> None:
    if needle not in text:
        fail(f"{label}: expected anchor not found: {needle!r}")


def once(text: str, old: str, new: str, label: str) -> str:
    count = text.count(old)

    if count != 1:
        fail(
            f"{label}: expected exactly one anchor, found {count}: "
            f"{old[:150]!r}"
        )

    return text.replace(old, new, 1)


def between(
    text: str,
    start: str,
    end: str,
    replacement: str,
    label: str,
) -> str:
    if text.count(start) != 1:
        fail(f"{label}: missing or ambiguous start anchor: {start!r}")

    pos = text.index(start)
    stop = text.find(end, pos + len(start))

    if stop < 0:
        fail(f"{label}: missing end anchor: {end!r}")

    return text[:pos] + replacement + text[stop:]


def sub_once(
    text: str,
    pattern: str,
    replacement: str | Callable,
    label: str,
) -> str:
    result, n = re.subn(
        pattern,
        replacement,
        text,
        flags=re.MULTILINE,
    )

    if n != 1:
        fail(f"{label}: expected one match, found {n}: {pattern!r}")

    return result


def add_import(text: str, name: str) -> str:
    line = f"import {name}"

    if line in text.splitlines():
        return text

    package = re.search(r"^package [^\n]+\n", text, re.MULTILINE)

    if not package:
        fail(f"Cannot insert import: {name}")

    i = package.end()
    return text[:i] + "\n" + line + "\n" + text[i:]


def remove_import(text: str, name: str) -> str:
    return re.sub(
        r"^import " + re.escape(name) + r"[ \t]*\n",
        "",
        text,
        flags=re.MULTILINE,
    )


def append_code(text: str, code: str) -> str:
    return text.rstrip() + "\n\n" + code.strip() + "\n"


def kotlin_mask(text: str) -> str:
    """
    Mask comments, character literals and strings while retaining offsets.

    Kotlin string templates are masked as part of their containing string.
    This is a structural sanity check, not a replacement for the compiler.
    """
    chars = list(text)
    n = len(text)
    i = 0

    def blank(a: int, b: int) -> None:
        for j in range(a, b):
            if chars[j] not in "\r\n":
                chars[j] = " "

    while i < n:
        if text.startswith("//", i):
            j = text.find("\n", i + 2)
            if j < 0:
                j = n
            blank(i, j)
            i = j
            continue

        if text.startswith("/*", i):
            start = i
            depth = 1
            i += 2

            while i < n and depth:
                if text.startswith("/*", i):
                    depth += 1
                    i += 2
                elif text.startswith("*/", i):
                    depth -= 1
                    i += 2
                else:
                    i += 1

            if depth:
                fail("Unterminated Kotlin block comment")

            blank(start, i)
            continue

        if text.startswith('"""', i):
            end = text.find('"""', i + 3)

            if end < 0:
                fail("Unterminated Kotlin raw string")

            blank(i, end + 3)
            i = end + 3
            continue

        if text[i] in ("'", '"'):
            quote = text[i]
            start = i
            i += 1

            while i < n:
                if text[i] == "\\":
                    i += 2
                elif text[i] == quote:
                    i += 1
                    break
                else:
                    i += 1

            blank(start, min(i, n))
            continue

        i += 1

    return "".join(chars)


def validate_kotlin(text: str, label: str) -> None:
    if "\x00" in text:
        fail(f"{label}: unexpected NUL byte")

    if re.search(r"^(<<<<<<< |=======\s*$|>>>>>>> )", text, re.MULTILINE):
        fail(f"{label}: unresolved merge conflict")

    if not re.search(r"^package com\.kinescope\.", text, re.MULTILINE):
        fail(f"{label}: unexpected package")

    masked = kotlin_mask(text)
    stack: list[tuple[str, int]] = []
    matching = {")": "(", "]": "[", "}": "{"}

    for i, c in enumerate(masked):
        if c in "([{":
            stack.append((c, i))
        elif c in ")]}":
            if not stack or stack[-1][0] != matching[c]:
                line = text.count("\n", 0, i) + 1
                fail(f"{label}: unmatched {c!r} near line {line}")
            stack.pop()

    if stack:
        c, i = stack[-1]
        line = text.count("\n", 0, i) + 1
        fail(f"{label}: unmatched {c!r} near line {line}")


def find_closing(text: str, opening: int) -> int:
    masked = kotlin_mask(text)
    pairs = {"(": ")", "{": "}", "[": "]"}
    first = masked[opening]

    if first not in pairs:
        fail("Internal error: expected an opening delimiter")

    last = pairs[first]
    depth = 0

    for pos in range(opening, len(masked)):
        c = masked[pos]

        if c == first:
            depth += 1
        elif c == last:
            depth -= 1

            if depth == 0:
                return pos

    fail("Unterminated Kotlin block")
    return -1


def function_span(text: str, name: str) -> tuple[int, int]:
    pattern = (
        r"^[ \t]*(?:(?:private|internal|public|override|suspend|inline)"
        r"[ \t]+)*fun[ \t]+"
        + re.escape(name)
        + r"\s*\("
    )

    matches = list(re.finditer(pattern, kotlin_mask(text), re.MULTILINE))

    if len(matches) != 1:
        fail(f"Expected one function {name}, found {len(matches)}")

    match = matches[0]
    lparen = match.end() - 1
    rparen = find_closing(text, lparen)
    masked = kotlin_mask(text)
    opening = masked.find("{", rparen + 1)

    if opening < 0:
        fail(f"Missing body of {name}")

    header = masked[rparen + 1:opening]

    if "=" in header:
        fail(f"Expected a block body for {name}")

    closing = find_closing(text, opening)

    return match.start(), closing + 1


def remove_function(text: str, name: str) -> str:
    start, end = function_span(text, name)

    before = text[:start]

    annotation = re.search(
        r"^[ \t]*@Composable[ \t]*\n[ \t]*\Z",
        before,
        re.MULTILINE,
    )

    if annotation:
        start = annotation.start()
        before = text[:start]

    stripped = before.rstrip()

    if stripped.endswith("*/"):
        comment = stripped.rfind("/**")

        if comment >= 0 and stripped.find("*/", comment) == len(stripped) - 2:
            start = comment

    return text[:start].rstrip() + "\n\n" + text[end:].lstrip("\n")


def edit_function(
    text: str,
    name: str,
    transform: Callable[[str], str],
) -> str:
    start, end = function_span(text, name)
    old = text[start:end]
    new = transform(old)

    if old == new:
        fail(f"{name}: transformation made no changes")

    return text[:start] + new + text[end:]


def atomic_write(path: Path, data: bytes, mode: int) -> None:
    fd, temp_name = tempfile.mkstemp(
        prefix=".kinescope-001-",
        dir=str(path.parent),
    )

    temp = Path(temp_name)

    try:
        with os.fdopen(fd, "wb") as stream:
            stream.write(data)
            stream.flush()
            os.fsync(stream.fileno())

        os.chmod(temp, mode)
        os.replace(temp, path)
    finally:
        if temp.exists():
            temp.unlink()


def fetch_reference(url: str, limit: int = MAX_REFERENCE_BYTES) -> bytes:
    if not (
        url.startswith("https://api.github.com/repos/romanvht/ByeByeDPI/")
        or url.startswith(
            "https://raw.githubusercontent.com/romanvht/ByeByeDPI/"
        )
    ):
        fail("Unexpected reference URL")

    request = urllib.request.Request(
        url,
        headers={
            "User-Agent": "Kinescope-001-ReadOnly-Comparison",
            "Accept": "application/vnd.github+json",
        },
    )

    with urllib.request.urlopen(request, timeout=12) as response:
        if not response.geturl().startswith("https://"):
            fail("The reference redirected away from HTTPS")

        data = response.read(limit + 1)

    if len(data) > limit:
        fail("Upstream reference exceeds the size limit")

    return data


def reference_comparison() -> None:
    """
    Read public upstream metadata and compare the bundled strategy inventory.

    The checkout is never modified based on remote data. A network error must
    not change which patch is applied.
    """
    info("Reading the public ByeByeDPI reference (comparison only)")

    try:
        ref = json.loads(fetch_reference(REFERENCE_API + "/commits/master"))
        revision = ref.get("sha", "")

        if not re.fullmatch(r"[0-9a-f]{40}", revision):
            raise ValueError("Invalid upstream revision")

        tree = json.loads(
            fetch_reference(
                f"{REFERENCE_API}/git/trees/{revision}?recursive=1"
            )
        )

        if tree.get("truncated"):
            warn("Upstream tree is truncated; comparison is incomplete")

        entries = tree.get("tree", [])
        files = {
            entry["path"]: entry
            for entry in entries
            if isinstance(entry, dict) and "path" in entry
        }

        info(f"Upstream revision: {revision}")

        for name, entry in sorted(files.items()):
            if entry.get("type") == "commit":
                info(f"Upstream dependency: {name} @ {entry.get('sha', '?')}")

        asset = "app/src/main/assets/proxytest_strategies.list"

        if asset not in files:
            warn("Upstream strategy inventory path has changed")
            return

        raw = fetch_reference(
            f"https://raw.githubusercontent.com/{REFERENCE_REPO}/"
            f"{revision}/{asset}",
            128 * 1024,
        )

        local = read(Path("app/src/main/assets/dpi_strategies_bundled.txt"))

        def inventory(text: str) -> set[str]:
            return {
                line.strip()
                for line in text.splitlines()
                if line.strip() and not line.strip().startswith("#")
            }

        upstream = inventory(raw.decode("utf-8-sig"))
        bundled = inventory(local)

        info(
            "Strategy inventory: "
            f"bundled={len(bundled)}, upstream={len(upstream)}, "
            f"common={len(bundled & upstream)}, "
            f"upstream-only={len(upstream - bundled)}, "
            f"bundled-only={len(bundled - upstream)}"
        )

        source_paths = [
            name
            for name in files
            if name.endswith((".kt", ".java"))
            and re.search(
                r"(ProxyTest|StrategyTest|MainSettingsFragment|VpnService)",
                Path(name).name,
                re.IGNORECASE,
            )
        ]

        for name in sorted(source_paths)[:6]:
            if not re.fullmatch(r"[A-Za-z0-9_./-]+", name):
                continue

            try:
                code = fetch_reference(
                    f"https://raw.githubusercontent.com/{REFERENCE_REPO}/"
                    f"{revision}/{name}",
                    256 * 1024,
                ).decode("utf-8")

                signals = []

                for label, pattern in (
                    ("bounded-timeout", r"(?i)(connectTimeout|readTimeout)"),
                    ("body-length", r"(?i)(contentLength|content-length)"),
                    ("parallel-work", r"(?i)(semaphore|executor|parallelism)"),
                    ("private-dns", r"(?i)(privateDnsServerName|isPrivateDnsActive)"),
                    ("cancellation", r"(?i)(isCancelled|isActive|cancel\()"),
                ):
                    if re.search(pattern, code):
                        signals.append(label)

                info(
                    f"Reference source: {Path(name).name}; "
                    f"observed={','.join(signals) or 'no matching markers'}"
                )

            except (OSError, ValueError, UnicodeError, PatchError):
                warn(f"Could not read reference source: {Path(name).name}")

        info("Reference comparison complete; no upstream code imported")

    except (
        OSError,
        ValueError,
        UnicodeError,
        KeyError,
        TypeError,
        PatchError,
        urllib.error.URLError,
    ) as error:
        warn(
            "Reference comparison unavailable: "
            f"{type(error).__name__}. Continuing with the local baseline."
        )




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


@_hotfix2_normalize_eof
def patch_dashboard_model(text: str) -> str:
    marker = "// Kinescope 001: an active connection must remain stoppable."

    if marker in text:
        require(text, "val visibleCheck =", "dashboard model")
        require(text, "tunnelOff && !ready", "dashboard model")
        return text

    text = once(
        text,
        "val visibleCheck = inputs.searching && !inputs.searchBackground",
        marker + "\n"
        "    val visibleCheck = inputs.searching && "
        "!inputs.searchBackground && tunnelOff",
        "dashboard foreground search",
    )

    text = once(
        text,
        "!ready -> DashHeadline.SETUP",
        "tunnelOff && !ready -> DashHeadline.SETUP",
        "dashboard active connection",
    )

    return text


@_hotfix2_normalize_eof
def patch_dashboard_tests(text: str) -> str:
    marker = "fun connectionRemainsStoppableWhileKnowledgeIsRefreshing()"

    if marker in text:
        return text

    require(text, "class BypassDashboardTest", "dashboard tests")
    require(text, "private fun inputs(", "dashboard tests")

    closing = text.rstrip().rfind("}")

    if closing < 0:
        fail("Invalid dashboard test class")

    extra = r'''
    // Kinescope 001: a transient empty chain must never hide Stop.
    @Test
    fun connectionRemainsStoppableWhileKnowledgeIsRefreshing() {
        for (phase in listOf(TunnelPhase.STARTING, TunnelPhase.ACTIVE)) {
            for (checking in listOf(false, true)) {
                val model = bypassDashboardModel(
                    inputs(ways = 0, tunnel = phase, searching = checking)
                )
                val power = dashPower(model, false)
                assertEquals(DashTap.STOP_TUNNEL, power.tap)
                assertTrue(power.enabled)
                assertFalse(model.showSetupAction)
            }
        }
    }

    @Test
    fun aBackgroundCheckNeverDisablesStoppingAnActiveConnection() {
        val model = bypassDashboardModel(
            inputs(
                ways = 2,
                tunnel = TunnelPhase.ACTIVE,
                flow = FlowVerdict.FLOWING,
                searching = true,
                background = true
            )
        )
        assertEquals(DashTap.STOP_TUNNEL, dashPower(model, false).tap)
        assertTrue(model.showSearchStrip)
        assertFalse(model.strategiesEnabled)
    }

    @Test
    fun aForegroundCheckWithoutAConnectionStillUsesThePowerButton() {
        val model = bypassDashboardModel(inputs(ways = 0, searching = true))
        assertEquals(DashTap.STOP_CHECK, dashPower(model, false).tap)
        assertTrue(dashPower(model, false).enabled)
    }
'''

    return text[:closing].rstrip() + "\n\n" + extra.strip("\n") + "\n}\n"


@_hotfix2_normalize_eof
def patch_dashboard(text: str) -> str:
    marker = "// Kinescope 001: one primary control, one readable status."

    if marker in text:
        for old in (
            "private fun TunnelBar(",
            "private fun TunnelStatusBar(",
            "private fun ActionButton(",
            "rememberInfiniteTransition(",
        ):
            if old in text:
                fail(f"Dashboard contains obsolete code: {old}")

        return text

    for anchor in (
        "internal fun BypassDashboard(",
        "private fun TunnelStatusBar(",
        "private fun TunnelBar(",
        "private fun ActionButton(",
        "private fun AutomaticStrategySection(",
        "private fun ManualStrategyDropdown(",
        "private fun SearchStrip(",
        "PowerCircle(state = power, description = headlineText)",
        "ForceRefresh.start(context, RefreshKind.GOAL)",
    ):
        require(text, anchor, "Android dashboard baseline")

    def transform(body: str) -> str:
        body = sub_once(
            body,
            r"val running = jobs\.filter \{[\s\S]*?\n[ \t]*\}"
            r"\s*\n[ \t]*val activeDownloads = running\.size",
            """val activeDownloads = jobs.count {
        it.state == JobState.PREPARING || it.state == JobState.RUNNING ||
            it.state == JobState.PROCESSING || it.state == JobState.SAVING
    }""",
            "dashboard active download count",
        )

        body = once(
            body,
            "val scheme = MaterialTheme.colorScheme",
            "val scheme = MaterialTheme.colorScheme",
            "dashboard palette",
        )

        start = body.index("val scheme = MaterialTheme.colorScheme")

        new_body = r'''val scheme = MaterialTheme.colorScheme

    // Kinescope 001: one primary control, one readable status.
    val power = dashPower(model, tunnel.errorRes != null)
    val connected = model.tunnel == DashTunnelState.ON
    val warning = model.tunnel == DashTunnelState.NO_ANSWER
    val starting = model.tunnel == DashTunnelState.STARTING
    val failed = tunnel.errorRes != null && !tunnel.active && !tunnel.starting

    val palette = DashPalette(
        container = scheme.surface,
        primary = scheme.onSurface,
        secondary = scheme.onSurfaceVariant,
        divider = scheme.outlineVariant
    )

    val headline = when {
        starting -> R.string.bypass_starting_short
        warning -> R.string.dash_pulse_lost
        model.headline == DashHeadline.CHECKING -> R.string.dash_headline_checking
        model.headline == DashHeadline.SETUP -> R.string.dash_headline_setup
        connected -> R.string.dash_headline_on
        else -> R.string.dash_headline_off
    }

    val headlineText = stringResource(headline)
    val actionDescription = when (power.tap) {
        DashTap.START_CHECK -> stringResource(R.string.dash_check_ways)
        DashTap.STOP_CHECK -> stringResource(R.string.bypass_stop_search)
        DashTap.STOP_TUNNEL -> stringResource(R.string.dash_tunnel_off)
        DashTap.OPEN_APP -> stringResource(R.string.dash_youtube_label)
    }

    val setupMessage = search.resultMessageRes?.takeIf { it in SETUP_MESSAGES }
    val errorRes = tunnel.errorRes

    val detail = when {
        failed && errorRes != null -> stringResource(errorRes)
        warning -> stringResource(R.string.dash_youtube_no_answer)
        starting -> stringResource(R.string.bypass_notification_starting)
        model.headline == DashHeadline.CHECKING -> null
        model.headline == DashHeadline.SETUP ->
            stringResource(setupMessage ?: R.string.dash_sub_setup)
        netClass == null -> stringResource(R.string.error_no_internet)
        connected && traffic.position > 0 && traffic.total > 0 ->
            stringResource(prefs.cls.labelRes()) + " · " +
                stringResource(R.string.dash_way, traffic.position, traffic.total)
        else -> stringResource(prefs.cls.labelRes()) + " · " + waysReadyText(prefs)
    }

    val statusColor = when {
        failed || warning -> scheme.error
        connected -> YtOfflineExtras.colors.success
        else -> palette.primary
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = palette.container,
        tonalElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                PowerCircle(
                    state = power,
                    description = "$headlineText. $actionDescription"
                ) {
                    when (power.tap) {
                        DashTap.START_CHECK -> startCheck()
                        DashTap.STOP_CHECK -> DpiSearchService.stop(context)
                        DashTap.OPEN_APP -> onOpenApp()
                        DashTap.STOP_TUNNEL -> onStopTunnel()
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            Text(
                text = headlineText,
                style = MaterialTheme.typography.headlineSmall,
                color = statusColor,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )

            if (detail != null) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (failed || warning) scheme.error else palette.secondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (model.showSetupAction) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.dash_check_ways),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (model.checkEnabled) scheme.primary else palette.secondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
                CheckHint(model.checkHint, palette)
            }

            if (model.showSearchStrip) {
                Spacer(Modifier.height(12.dp))
                SearchStrip(
                    progress = search.progress,
                    random = search.random,
                    full = search.full,
                    palette = palette,
                    onStop = { DpiSearchService.stop(context) }
                )
            }

            if (model.showControls) {
                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = palette.divider)

                AutomaticStrategySection(
                    prefs = prefs,
                    model = model,
                    palette = palette,
                    onAuto = setAuto,
                    onSelect = selectStrategy
                )
            }

            if (model.showRefresh) {
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.dash_refresh_cd),
                        style = MaterialTheme.typography.labelLarge,
                        color = palette.secondary,
                        modifier = Modifier.weight(1f)
                    )
                    RefreshButton(
                        enabled = model.refreshEnabled,
                        palette = palette,
                        onClick = startRefresh
                    )
                }
            }

            val randomResult = search.randomResult
            if (!search.running && randomResult != null) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (randomResult.tested > 0) {
                        stringResource(
                            R.string.dash_refresh_result,
                            randomResult.tested,
                            randomResult.works,
                            randomResult.added,
                            randomResult.removed
                        )
                    } else {
                        stringResource(
                            search.resultMessageRes ?: R.string.dash_refresh_nothing
                        )
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.secondary,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            val lastEvent = routerEvent
            if ((connected || warning) && lastEvent != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = routerEventText(lastEvent),
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.secondary,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}'''

        return body[:start] + new_body

    text = edit_function(text, "BypassDashboard", transform)

    for function in ("TunnelStatusBar", "TunnelBar", "ActionButton"):
        text = remove_function(text, function)

    text = sub_once(
        text,
        r"/\*\* Buttons keep the 48dp height[^\n]*\*/\s*"
        r"private val ActionMaxWidth = 360\.dp\s*",
        "",
        "obsolete action width",
    )

    def simplify_automatic(body: str) -> str:
        body = sub_once(
            body,
            r"^[ \t]*Text\(\s*"
            r"text = stringResource\(if \(auto\) "
            r"R\.string\.dash_strategy_auto_on else "
            r"R\.string\.dash_strategy_auto_off\),"
            r"[\s\S]*?\n[ \t]*\)\s*"
            r"Text\(\s*text = stringResource\(prefs\.cls\.labelRes\(\)\),"
            r"[\s\S]*?\n[ \t]*\)",
            """                if (!auto) {
                    Text(
                        text = stringResource(R.string.dash_strategy_auto_off),
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.secondary
                    )
                }""",
            "automatic section duplicate explanation",
        )

        body = once(
            body,
            ".padding(vertical = 14.dp)",
            ".padding(vertical = 12.dp)",
            "automatic section padding",
        )

        return body

    text = edit_function(
        text,
        "AutomaticStrategySection",
        simplify_automatic,
    )

    def simplify_manual(body: str) -> str:
        return sub_once(
            body,
            r"^[ \t]*Text\(\s*"
            r"text = stringResource\(R\.string\.dash_strategy_manual_hint\),"
            r"[\s\S]*?\n[ \t]*\)\s*(?=\})",
            "",
            "outdated manual restart hint",
        )

    text = edit_function(text, "ManualStrategyDropdown", simplify_manual)

    for name in (
        "androidx.compose.animation.core.LinearEasing",
        "androidx.compose.animation.core.RepeatMode",
        "androidx.compose.animation.core.animateFloat",
        "androidx.compose.animation.core.animateFloatAsState",
        "androidx.compose.animation.core.infiniteRepeatable",
        "androidx.compose.animation.core.rememberInfiniteTransition",
        "androidx.compose.animation.core.tween",
        "androidx.compose.foundation.Canvas",
        "androidx.compose.foundation.background",
        "androidx.compose.foundation.layout.PaddingValues",
        "androidx.compose.foundation.layout.heightIn",
        "androidx.compose.foundation.layout.size",
        "androidx.compose.foundation.layout.width",
        "androidx.compose.foundation.layout.widthIn",
        "androidx.compose.material3.Button",
        "androidx.compose.ui.draw.clip",
        "androidx.compose.ui.geometry.Offset",
        "androidx.compose.ui.geometry.Size",
        "androidx.compose.ui.graphics.Brush",
        "androidx.compose.ui.graphics.lerp",
    ):
        text = remove_import(text, name)

    return text


@_hotfix2_normalize_eof
def patch_home(text: str) -> str:
    marker = "// Kinescope 001: secondary information is composed on demand."

    if marker in text:
        require(text, "HomeDetails(", "Android Home")
        return text

    text = add_import(
        text,
        "androidx.compose.runtime.saveable.rememberSaveable",
    )

    text = once(
        text,
        "val spec = LocalAdaptive.current",
        """val spec = LocalAdaptive.current
    // Kinescope 001: secondary information is composed on demand.
    var detailsExpanded by rememberSaveable { mutableStateOf(false) }
    var hintsExpanded by rememberSaveable { mutableStateOf(false) }""",
        "Home expandable state",
    )

    for variable, condition in (
        ("networkBannerDismissed", "networkFailure"),
        ("verificationBannerDismissed", "verificationFailure"),
        ("instagramBannerDismissed", "instagramFailure"),
    ):
        text = once(
            text,
            f"var {variable} by remember {{ mutableStateOf(false) }}",
            f"var {variable} by remember({condition}) {{ mutableStateOf(false) }}",
            f"Home banner lifecycle: {variable}",
        )

    text = once(
        text,
        "it.failureKind == FailureKind.NO_INTERNET && "
        "it.state in setOf(JobState.INTERRUPTED, JobState.FAILED)",
        "it.failureKind == FailureKind.NO_INTERNET &&\n"
        "            (it.state == JobState.INTERRUPTED || "
        "it.state == JobState.FAILED)",
        "Home allocation-free failure check",
    )

    def transform(body: str) -> str:
        needle = "if (spec.twoPane) {"
        require(body, needle, "Home layout")

        start = body.index(needle)

        tail = r'''val details: @Composable () -> Unit = {
        HomeDetails(
            showGroups = spec.twoPane || detailsExpanded,
            groupsAlwaysVisible = spec.twoPane,
            showHints = hintsExpanded,
            onGroups = { detailsExpanded = !detailsExpanded },
            onHints = { hintsExpanded = !hintsExpanded }
        )
    }

    if (spec.twoPane) {
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(spec.paneGapDp.dp)
        ) {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                item(key = "home_dashboard") {
                    Column {
                        dashboard()
                        banners()
                    }
                }
            }
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                item(key = "home_details") { details() }
            }
        }
    } else {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier.widthIn(max = HomeMaxWidth).fillMaxSize(),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                item(key = "home_dashboard") {
                    Column {
                        dashboard()
                        banners()
                    }
                }
                item(key = "home_details") { details() }
            }
        }
    }
}'''

        return body[:start] + tail

    text = edit_function(text, "HomeScreen", transform)

    extra = r'''
@Composable
private fun HomeDetails(
    showGroups: Boolean,
    groupsAlwaysVisible: Boolean,
    showHints: Boolean,
    onGroups: () -> Unit,
    onHints: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (!groupsAlwaysVisible) {
            HomeDisclosure(
                title = stringResource(R.string.groups_title),
                expanded = showGroups,
                onClick = onGroups
            )
        }

        if (showGroups) StrategyGroupsCard()

        HomeDisclosure(
            title = stringResource(R.string.hints_title),
            expanded = showHints,
            onClick = onHints
        )

        if (showHints) HintsPanel()
    }
}

@Composable
private fun HomeDisclosure(
    title: String,
    expanded: Boolean,
    onClick: () -> Unit
) {
    FocusRing(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium
    ) {
        TextButton(
            modifier = Modifier.fillMaxWidth(),
            onClick = onClick
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = stringResource(
                    if (expanded) R.string.strategy_hide else R.string.strategy_show
                ),
                style = MaterialTheme.typography.labelLarge
            )
        }
    }
}
'''

    return append_code(text, extra)


@_hotfix2_normalize_eof
def patch_strategy_picker(text: str) -> str:
    marker = "// Kinescope 001: do not read or sort the complete list while collapsed."

    if marker in text:
        return text

    start = "val results = remember(version, refreshKey, cls)"
    end = "Spacer(Modifier.height(8.dp))"

    require(text, start, "strategy picker")
    require(text, end, "strategy picker")

    a = text.index(start)
    b = text.index(end, a)

    heavy = text[a:b].rstrip()

    for anchor in (
        "DpiResultsStore.load(context, cls)",
        "DpiPrefs.ratings(context, cls)",
        "DpiStrategyStore.candidates(context)",
        "DpiStrategyStore.names(context)",
        "val rows = remember(",
    ):
        require(heavy, anchor, "strategy picker expensive reads")

    text = text[:a] + marker + "\n    " + text[b:]

    text = once(
        text,
        "if (!expanded) return",
        "if (!expanded) return\n\n    " + heavy,
        "strategy picker lazy initialization",
    )

    return text


@_hotfix2_normalize_eof
def patch_settings(text: str) -> str:
    marker = "// Kinescope 001: refresh the displayed preference on class changes."

    if marker in text:
        return text

    def transform(body: str) -> str:
        body = once(
            body,
            "LaunchedEffect(cls) {",
            marker + "\n    LaunchedEffect(cls) {\n"
            "        enabled = DpiPrefs.isEnabled(context)",
            "Settings preference synchronization",
        )

        body = once(
            body,
            "checked = enabled,",
            "checked = enabled && verified,",
            "Settings effective download selection",
        )

        body = once(
            body,
            "LaunchedEffect(searchState) {",
            "LaunchedEffect(searching, searchState.resultMessageRes, cls) {",
            "Settings avoid progress-triggered effects",
        )

        return body

    return edit_function(text, "BypassSettingsSection", transform)


@_hotfix2_normalize_eof
def patch_main_activity(text: str) -> str:
    marker = "// Kinescope 001: avoid duplicate and off-screen library reads."

    if marker in text:
        return text

    text = sub_once(
        text,
        r"LaunchedEffect\(completionVersion\) \{ loadLibrary\(\) \}"
        r"\s*// Patch 51:[^\n]*\n"
        r"[ \t]*LaunchedEffect\(section\) \{\s*"
        r"if \(section == AppSection\.LIBRARY\) loadLibrary\(\)\s*\}",
        marker + "\n"
        "    LaunchedEffect(section, completionVersion) {\n"
        "        if (section == AppSection.LIBRARY) loadLibrary()\n"
        "    }",
        "Library refresh lifecycle",
    )

    text = once(
        text,
        "onStopTunnel = { BypassVpnService.stop(context) },",
        """onStopTunnel = {
                        openYouTubeWhenReady = false
                        BypassVpnService.stop(context)
                    },""",
        "cancel pending launch when stopped",
    )

    text = once(
        text,
        "val jobs by DownloadQueueBus.jobs.collectAsState()",
        """val jobs by DownloadQueueBus.jobs.collectAsState()""",
        "queue flow baseline",
    )

    text = once(
        text,
        "val engineBusy = jobs.any { it.state in setOf("
        "JobState.PREPARING, JobState.RUNNING, JobState.PROCESSING, "
        "JobState.SAVING) }",
        """val engineBusy = jobs.any {
            it.state == JobState.PREPARING || it.state == JobState.RUNNING ||
                it.state == JobState.PROCESSING || it.state == JobState.SAVING
        }""",
        "updater busy check",
    )

    return text


@_hotfix2_normalize_eof
def patch_logs(text: str) -> str:
    marker = "// Kinescope 001: split the report only when its content changes."

    if marker in text:
        return text

    return once(
        text,
        "val reportLines = share.trimEnd().lines()",
        marker + "\n"
        "    val reportLines = remember(share) { share.trimEnd().lines() }",
        "strategy report rendering",
    )


@_hotfix2_normalize_eof
def patch_queue_bus(text: str) -> str:
    marker = "// Kinescope 001: preserve order and avoid no-op list allocations."

    if marker in text:
        return text

    def update_body(body: str) -> str:
        return once(
            body,
            "_jobs.update { current -> current.map { "
            "if (it.id == id) transform(it) else it } }",
            marker + r'''
        _jobs.update { current ->
            val index = current.indexOfFirst { it.id == id }
            if (index < 0) return@update current
            val previous = current[index]
            val next = transform(previous)
            if (next == previous) current
            else current.toMutableList().also { it[index] = next }
        }'''.replace(
                "return@update current",
                "return@change current",
            ).replace(
                "_jobs.update { current ->",
                "_jobs.update change@{ current ->",
            ),
            "QueueBus update",
        )

    text = edit_function(text, "update", update_body)

    def remove_body(body: str) -> str:
        return once(
            body,
            "_jobs.update { current -> current.filterNot { it.id == id } }",
            """_jobs.update { current ->
            if (current.none { it.id == id }) current
            else current.filterNot { it.id == id }
        }""",
            "QueueBus remove",
        )

    text = edit_function(text, "remove", remove_body)

    def complete_body(body: str) -> str:
        return once(
            body,
            "_jobs.update { current -> current.filterNot { it.id == id } }",
            "remove(id)",
            "QueueBus complete",
        )

    return edit_function(text, "complete", complete_body)


@_hotfix2_normalize_eof
def patch_queue_tests(text: str) -> str:
    marker = "class QueueProjection001Test"

    if marker in text:
        return text

    return append_code(
        text,
        r'''
/** Kinescope 001: progress updates must not change the queue's order. */
class QueueProjection001Test {
    private fun row(id: String) = DownloadJobStatus(
        id = id,
        url = id,
        qualityLabel = "720p",
        state = JobState.QUEUED,
        progressText = ""
    )

    @org.junit.Test
    fun updatingOneJobKeepsAllOtherRowsInPlace() {
        val previous = DownloadQueueBus.jobs.value
        try {
            val first = row("first")
            val second = row("second")
            DownloadQueueBus.replace(listOf(first, second))
            DownloadQueueBus.update("first") {
                it.copy(state = JobState.RUNNING, progressFraction = 0.5f)
            }

            val current = DownloadQueueBus.jobs.value
            org.junit.Assert.assertEquals(listOf("first", "second"), current.map { it.id })
            org.junit.Assert.assertEquals(JobState.RUNNING, current.first().state)
            org.junit.Assert.assertEquals(second, current.last())
        } finally {
            DownloadQueueBus.replace(previous)
        }
    }

    @org.junit.Test
    fun missingUpdatesNeverRecreateRemovedJobs() {
        val previous = DownloadQueueBus.jobs.value
        try {
            DownloadQueueBus.replace(listOf(row("remaining")))
            DownloadQueueBus.update("missing") {
                throw AssertionError("The missing job must not be transformed")
            }
            DownloadQueueBus.remove("missing")
            org.junit.Assert.assertEquals(
                listOf("remaining"),
                DownloadQueueBus.jobs.value.map { it.id }
            )
        } finally {
            DownloadQueueBus.replace(previous)
        }
    }
}
''',
    )


@_hotfix2_normalize_eof
def patch_network_check(text: str) -> str:
    marker = "// Kinescope 001: a failed Socket.connect can invalidate that socket."

    if marker in text:
        require(text, "internal class HttpStatusPrefix001", "network check")
        return text

    def direct(body: str) -> str:
        start = "val socket = Socket()"
        end = "return PathResult(false, stages)\n    }"

        require(body, start, "direct connection socket")
        require(body, "for (address in addresses.take(MAX_ADDRESS_ATTEMPTS))",
                "direct connection retries")

        pos = body.index(start)

        replacement = r'''// Kinescope 001: a failed Socket.connect can invalidate that socket.
        var lastError: IOException? = null
        for (address in addresses.take(MAX_ADDRESS_ATTEMPTS)) {
            val socket = Socket()
            try {
                try {
                    socket.connect(InetSocketAddress(address, port), stageTimeoutMs)
                    socket.soTimeout = stageTimeoutMs
                } catch (e: IOException) {
                    lastError = e
                    continue
                }

                stages += StageResult(CheckStage.TCP, true, "connected")
                stages += secure.probe(socket, host, port, stageTimeoutMs)
                return PathResult(false, stages)
            } finally {
                closeQuietly(socket)
            }
        }

        stages += StageResult(
            CheckStage.TCP,
            false,
            lastError?.let { describe(it) } ?: "no address"
        )
        return PathResult(false, stages)
    }'''

        return body[:pos] + replacement

    text = edit_function(text, "checkDirect", direct)

    def fetch(body: str) -> str:
        body = once(
            body,
            "var statusOk = false",
            "val statusPrefix = HttpStatusPrefix001()",
            "load response prefix",
        )

        body = once(
            body,
            'if (total == 0 && read >= 7) statusOk = '
            'String(buffer, 0, 7, Charsets.US_ASCII).startsWith("HTTP/1.")',
            "statusPrefix.accept(buffer, read)",
            "fragmented HTTP response",
        )

        body = once(
            body,
            "if (!statusOk) return null",
            "if (!statusPrefix.matches) return null",
            "HTTP prefix validation",
        )

        body = once(
            body,
            "ssl.inputStream.read(buffer)",
            "ssl.inputStream.read(buffer, 0, minOf(buffer.size, maxBytes - total))",
            "load byte cap",
        )

        return body

    text = edit_function(text, "fetchViaBypass", fetch)

    def throughput(body: str) -> str:
        return once(
            body,
            "ssl.inputStream.read(buffer)",
            "ssl.inputStream.read(buffer, 0, minOf(buffer.size, maxBytes - total))",
            "throughput byte cap",
        )

    text = edit_function(text, "throughputViaBypass", throughput)

    extra = r'''
/**
 * Kinescope 001: an HTTP status prefix can span several TLS reads.
 * Retain only the matching position, never a page or response header.
 */
internal class HttpStatusPrefix001 {
    private var position = 0
    private var invalid = false

    val matches: Boolean
        get() = !invalid && position == PREFIX.length

    fun accept(bytes: ByteArray, count: Int) {
        require(count in 0..bytes.size)
        if (invalid || matches) return

        var index = 0
        while (index < count && position < PREFIX.length) {
            if ((bytes[index].toInt() and 0xff) != PREFIX[position].code) {
                invalid = true
                return
            }
            position++
            index++
        }
    }

    private companion object {
        const val PREFIX = "HTTP/1."
    }
}
'''

    return append_code(text, extra)


@_hotfix2_normalize_eof
def patch_network_tests(text: str) -> str:
    if "class HttpStatusPrefix001Test" in text:
        return text

    return append_code(
        text,
        r'''
/** Kinescope 001: response framing must be independent of read boundaries. */
class HttpStatusPrefix001Test {
    private fun feed(prefix: HttpStatusPrefix001, value: String) {
        val bytes = value.toByteArray(Charsets.US_ASCII)
        prefix.accept(bytes, bytes.size)
    }

    @org.junit.Test
    fun acceptsEveryPossibleSplitOfTheStatusPrefix() {
        val response = "HTTP/1.1 200 OK\r\n"
        for (split in 0..response.length) {
            val prefix = HttpStatusPrefix001()
            feed(prefix, response.take(split))
            feed(prefix, response.drop(split))
            org.junit.Assert.assertTrue("split=$split", prefix.matches)
        }
    }

    @org.junit.Test
    fun acceptsOneByteAtATime() {
        val prefix = HttpStatusPrefix001()
        for (character in "HTTP/1.0 204 No Content") {
            feed(prefix, character.toString())
        }
        org.junit.Assert.assertTrue(prefix.matches)
    }

    @org.junit.Test
    fun rejectsInvalidAndIncompletePrefixes() {
        for (value in listOf("", "HT", "HTTP/1", "HTTX/1.", "XHTTP/1.", "HTTP/2.")) {
            val prefix = HttpStatusPrefix001()
            feed(prefix, value)
            org.junit.Assert.assertFalse(value, prefix.matches)
        }
    }

    @org.junit.Test
    fun anInvalidFirstByteCannotBeRepairedByLaterData() {
        val prefix = HttpStatusPrefix001()
        feed(prefix, "X")
        feed(prefix, "HTTP/1.1 200 OK")
        org.junit.Assert.assertFalse(prefix.matches)
    }
}
''',
    )


@_hotfix2_normalize_eof
def patch_search(text: str) -> str:
    marker = "// Kinescope 001: one shared deadline for the parallel checks."

    if marker in text:
        return text

    text = once(
        text,
        "val outcomes = checks.map { (host, future) ->",
        marker + "\n"
        "            val probeDeadline = System.nanoTime() +\n"
        "                TimeUnit.SECONDS.toNanos(PROBE_DEADLINE_SECONDS)\n"
        "            val outcomes = checks.map { (host, future) ->",
        "shared search deadline",
    )

    text = once(
        text,
        "future.get(PROBE_DEADLINE_SECONDS, TimeUnit.SECONDS)",
        """val remaining = (probeDeadline - System.nanoTime()).coerceAtLeast(0L)
                    future.get(remaining, TimeUnit.NANOSECONDS)""",
        "bounded parallel wait",
    )

    return text


@_hotfix2_normalize_eof
def patch_strategy_store(text: str) -> str:
    marker = "// Kinescope 001: seed each class independently on a fresh install."

    if marker in text:
        require(text, "val existingBeforeSeed =", "independent seed")
        return text

    def seed(body: str) -> str:
        body = once(
            body,
            "for (cls in NetClass.entries) {",
            marker + "\n"
            "            val existingBeforeSeed = NetClass.entries.associateWith {\n"
            "                verifiedChain(context, it)\n"
            "            }\n"
            "            val available = candidates(context)\n"
            "            for (cls in NetClass.entries) {",
            "seed snapshot",
        )

        pattern = (
            r"ensureSeeded\(context, cls\)\s*"
            r"if \(verifiedChain\(context, cls\)\.isEmpty\(\)\) \{\s*"
            r"val seed = StrategyRouter\.untestedSeed\("
            r"candidates\(context\), StrategyPriority\.forClass\(cls\), "
            r"ChainPlanner\.MAX_CHAIN\)\s*"
            r"if \(seed\.isNotEmpty\(\)\) "
            r"DpiPrefs\.markStrategiesVerified\("
            r"context, cls, seed\.first\(\), seed\.drop\(1\), seeded = true\)"
            r"\s*\}"
        )

        replacement = r'''if (existingBeforeSeed.getValue(cls).isNotEmpty()) continue

                val learned = DpiLedgerStore.best(
                    context,
                    cls,
                    ChainPlanner.MAX_CHAIN,
                    available.toSet()
                )

                val prior = StrategyRouter.untestedSeed(
                    available,
                    StrategyPriority.forClass(cls),
                    ChainPlanner.MAX_CHAIN
                )

                val previousOther = existingBeforeSeed.getValue(cls.other)
                val seed = (
                    learned +
                        StrategyPriority.forClass(cls).filter { it in available } +
                        previousOther +
                        prior
                    ).distinct().take(ChainPlanner.MAX_CHAIN)

                if (seed.isNotEmpty()) {
                    DpiPrefs.markStrategiesVerified(
                        context, cls, seed.first(), seed.drop(1), seeded = true
                    )
                }'''

        return sub_once(
            body,
            pattern,
            replacement,
            "independent network-class initialization",
        )

    text = edit_function(text, "seedStartingChains", seed)

    def pin(body: str) -> str:
        return sub_once(
            body,
            r"DpiStrategyStore\.ensureSeeded\(context, cls\)\s*"
            r"val existing = DpiStrategyStore\.verifiedChain\(context, cls\)"
            r"[\s\S]*?clearQuarantine\(context, cls, line\)",
            r'''synchronized(writeLock) {
            DpiStrategyStore.ensureSeeded(context, cls)
            val existing = DpiStrategyStore.verifiedChain(context, cls)
            markStrategiesVerified(
                context,
                cls,
                line,
                existing.filter { it != line },
                seeded = isSeeded(context, cls)
            )
            prefs(context).edit()
                .putString(key(KEY_PINNED, cls), line)
                .putBoolean(KEY_ENABLED, true)
                .apply()
            clearQuarantine(context, cls, line)
        }''',
            "atomic manual selection",
        )

    text = edit_function(text, "pin", pin)

    def unpin(body: str) -> str:
        return once(
            body,
            "prefs(context).edit().remove(key(KEY_PINNED, cls)).apply()",
            """synchronized(writeLock) {
            prefs(context).edit().remove(key(KEY_PINNED, cls)).apply()
            reorderByRating(context, cls)
        }""",
            "restore automatic order after unpin",
        )

    return edit_function(text, "unpin", unpin)


@_hotfix2_normalize_eof
def patch_dpi_bypass(text: str) -> str:
    marker = "// Kinescope 001: an absent network cannot validate a search."

    if marker in text:
        require(text, "val applicable =", "outage-safe merge")
        return text

    def record(body: str) -> str:
        body = once(
            body,
            "if (now != null && now != cls) {",
            marker + "\n"
            "        if (now != cls) {",
            "reject disconnected search results",
        )

        body = once(
            body,
            "${now.key}",
            '${now?.key ?: "none"}',
            "nullable network logging",
        )

        body = once(
            body,
            "val usable = withoutReachFaults(results)",
            "val usable = withoutReachFaults(results).filter { it.started }",
            "discard unstarted searches",
        )

        body = once(
            body,
            "DpiResultsStore.save(context, cls, recorded)",
            """if (recorded.isEmpty()) return true
        DpiResultsStore.save(context, cls, recorded)""",
            "avoid empty evidence writes",
        )

        return body

    text = edit_function(text, "recordSearch", record)

    def apply(body: str) -> str:
        body = once(
            body,
            "val ranked = DpiStrategySearch.ranked(results)",
            """if (NetworkState.connectionClass(context) != cls) return false

        // Never turn an incomplete engine start or a route fault into a failed strategy.
        val usable = withoutReachFaults(results).filter { it.started }
        val outage = OutageGuard.isOutage(usable)
        val applicable = if (outage) OutageGuard.recordable(usable) else usable

        // An outage may contribute positive evidence but must not evict a working chain.
        if (outage && DpiStrategyStore.verifiedChain(context, cls).isNotEmpty()) {
            AppLog.i("DpiBypass", "search net=${cls.key} outage: keeping existing chain")
            return false
        }

        val ranked = DpiStrategySearch.ranked(applicable)""",
            "outage-safe search application",
        )

        body = once(
            body,
            "val failed = results.filter { !it.fullPass && !it.connectFault }"
            ".map { it.line }.toSet()",
            """val failed = applicable.filter { !it.fullPass && !it.connectFault }
            .map { it.line }.toSet()""",
            "outage-safe failure set",
        )

        return body

    text = edit_function(text, "applySearchResults", apply)

    return text


@_hotfix2_normalize_eof
def patch_android_service(text: str) -> str:
    marker = "// Kinescope 001: ignore observations from a previous connection."

    if marker in text:
        return text

    def probe(body: str) -> str:
        body = once(
            body,
            "val load = DpiBypass.checkLoad(session.port, PROBE_CONNECTIONS)",
            """val observedClass = tunnelClass
        val load = DpiBypass.checkLoad(session.port, PROBE_CONNECTIONS)

        // Kinescope 001: ignore observations from a previous connection.
        if (
            stopRequested.get() || restarting || updating ||
            !isCurrent() || engineSession !== session ||
            currentLine != line || tunnelClass != observedClass ||
            NetClassWatcher.state.value != observedClass
        ) {
            failStreak = 0
            return
        }""",
            "discard stale probes",
        )

        return body

    text = edit_function(text, "probeTunnel", probe)

    def tick(body: str) -> str:
        return once(
            body,
            "if (!updating && !restarting) followConnection()",
            """if (!updating && !restarting) followConnection()
        if (stopRequested.get()) return false

        // A handover or an offline interval is not evidence about a strategy.
        if (!updating && !restarting && NetClassWatcher.state.value != tunnelClass) {
            failStreak = 0
            oneWayStreak = 0
            stallState = StallState()
            val now = SystemClock.elapsedRealtime()
            val counters = TunnelCounters.fromStats(
                runCatching { TProxyService.TProxyGetStats() }.getOrNull()
            )
            if (counters != null) {
                stallPrevious = counters
                flowPrevious = counters
            }
            stallPreviousAt = now
            nextStallSampleAt = now + TunnelStall.SAMPLE_MS
            nextFlowCheckAt = now + FLOW_INTERVAL_MS
            return true
        }""",
            "handover observation reset",
        )

    text = edit_function(text, "monitorTick", tick)

    def rotate(body: str) -> str:
        body = once(
            body,
            "val cls = tunnelClass",
            """val cls = tunnelClass
        if (!isCurrent() || currentLine != line) return

        val connectionChanged = NetClassWatcher.state.value != cls
        if (connectionChanged && kind != RouterEventKind.TRANSPORT) {
            failStreak = 0
            oneWayStreak = 0
            return
        }""",
            "ignore stale rotation triggers",
        )

        body = once(
            body,
            "rotations.addLast(now)",
            """if (stopRequested.get() || !isCurrent() || currentLine != line) return
        if (NetClassWatcher.state.value != cls) {
            // A dead transport may still need rebuilding after a handover.
            if (kind == RouterEventKind.TRANSPORT) {
                BypassVpnController.publishEvent(RouterEventKind.RECONNECTED)
                restartTunnel()
            }
            return
        }
        rotations.addLast(now)""",
            "final rotation ownership guard",
        )

        return body

    text = edit_function(text, "rotateStrategy", rotate)

    def select(body: str) -> str:
        return once(
            body,
            "TunnelStartupPolicy.failuresToLearn(failedLines, line).forEach {",
            """val observations = if (
                        !stopRequested.get() &&
                        NetClassWatcher.state.value == cls &&
                        isCurrent()
                    ) {
                        TunnelStartupPolicy.failuresToLearn(failedLines, line)
                    } else {
                        emptyList()
                    }
                    observations.forEach {""",
            "startup learning ownership guard",
        )

    text = edit_function(text, "selectRoute", select)

    def flow(body: str) -> str:
        return once(
            body,
            "if (provedLine != line && TunnelFlow.proves(previous, current)) {",
            """if (
            provedLine != line &&
            !stopRequested.get() &&
            !restarting &&
            isCurrent() &&
            NetClassWatcher.state.value == tunnelClass &&
            TunnelFlow.proves(previous, current)
        ) {""",
            "real traffic observation ownership",
        )

    return edit_function(text, "checkTunnelFlow", flow)


@_hotfix2_normalize_eof
def patch_search_service(text: str) -> str:
    marker = "// Kinescope 001: keep a late stop from creating an idle service."

    if marker in text:
        return text

    text = once(
        text,
        "ACTION_STOP -> stopRequested.set(true)",
        """ACTION_STOP -> {
                // Kinescope 001: keep a late stop from creating an idle service.
                stopRequested.set(true)
                if (!DpiSearchController.state.value.running) stopSelf(startId)
            }""",
        "search notification stop",
    )

    def destroy(body: str) -> str:
        return once(
            body,
            "stopRequested.set(true)",
            """stopRequested.set(true)
        // No new work can be accepted after destruction. Let the running
        // task complete its existing cancellation and cleanup path.
        executor.shutdown()""",
            "search executor lifetime",
        )

    text = edit_function(text, "onDestroy", destroy)

    text = once(
        text,
        "report.status == RandomCheck.NO_ROUTE -> R.string.bypass_search_no_route",
        """report.status == RandomCheck.NO_ROUTE -> R.string.bypass_search_no_route
                    report.status == RandomCheck.NET_CHANGED ->
                        R.string.bypass_search_network_changed""",
        "network-change result message",
    )

    return text


@_hotfix2_normalize_eof
def patch_windows_fluent(text: str) -> str:
    """
    Preserve patch 94's public component signatures and motion constants.

    Fluent.kt uses one shared rememberSteps() clock for the busy ring and
    indeterminate progress bar. Gate that clock at its single delay(stepMs)
    rather than looking for literal delay(FluentMotion.RING_STEP_MS) calls.
    """
    marker = "private suspend fun awaitVisibleFrame001("

    if marker in text:
        if "awaitVisibleFrame001(stepMs)" not in text:
            fail("Windows clock helper is present but has no verified shared-clock caller")
        return text

    require(text, "FluentMotion.RING_STEP_MS", "Windows stepping clock")
    require(text, "private fun rememberSteps(stepMs: Long, steps: Int)", "Windows shared stepping clock")

    wait_marker = "            delay(stepMs)"
    if text.count(wait_marker) != 1:
        fail(
            "Windows Fluent.kt: expected exactly one delay(stepMs) "
            f"inside rememberSteps(); found {text.count(wait_marker)}. "
            "No files were changed."
        )

    text = once(
        text,
        wait_marker,
        "            awaitVisibleFrame001(stepMs)",
        "patch-94 shared stepping clock",
    )

    extra = r"""
/**
 * Kinescope 001: stop advancing decorative busy clocks in the tray or
 * while all native frames are minimised. Network work remains independent.
 *
 * Visibility is sampled only by an already running busy indicator. There is
 * no permanent polling job when the interface is idle.
 */
private suspend fun awaitVisibleFrame001(stepMs: Long) {
    kotlinx.coroutines.delay(stepMs.coerceAtLeast(16L))

    while (!desktopHasVisibleFrame001()) {
        kotlinx.coroutines.delay(750L)
    }
}

private fun desktopHasVisibleFrame001(): Boolean {
    return try {
        val frames = java.awt.Frame.getFrames()

        // Do not block startup or a non-AWT test environment.
        if (frames.isEmpty()) {
            true
        } else {
            frames.any { frame ->
                frame.isShowing &&
                    (frame.extendedState and java.awt.Frame.ICONIFIED) == 0
            }
        }
    } catch (_: java.awt.HeadlessException) {
        true
    } catch (_: SecurityException) {
        true
    }
}
"""

    return append_code(text, extra)


@_hotfix2_normalize_eof
def patch_windows_power(text: str) -> str:
    """
    Hook a separately implemented power-button clock only when the original
    patch-94 clock is actually present in this file.
    """
    marker = "// Kinescope 001: suspend the power clock while the window is hidden."

    if marker in text:
        return text

    pattern = (
        r"(?<![A-Za-z0-9_.])"
        r"(?:kotlinx\.coroutines\.)?delay\(\s*"
        r"(FluentMotion\.RING_STEP_MS(?:\.toLong\(\))?)\s*\)"
    )

    matches = list(re.finditer(pattern, text))

    if not matches:
        return text

    if len(matches) > 2:
        fail("Unexpected Windows power clock structure")

    text = re.sub(
        pattern,
        lambda m: (
            "awaitPowerFrame001(" + m.group(1)
            + ("" if m.group(1).endswith(".toLong()") else ".toLong()")
            + ")"
        ),
        text,
    )

    return append_code(
        text,
        r'''
// Kinescope 001: suspend the power clock while the window is hidden.
private suspend fun awaitPowerFrame001(stepMs: Long) {
    kotlinx.coroutines.delay(stepMs.coerceAtLeast(16L))
    while (true) {
        val visible = try {
            val frames = java.awt.Frame.getFrames()
            frames.isEmpty() || frames.any { frame ->
                frame.isShowing &&
                    (frame.extendedState and java.awt.Frame.ICONIFIED) == 0
            }
        } catch (_: java.awt.HeadlessException) {
            true
        } catch (_: SecurityException) {
            true
        }
        if (visible) return
        kotlinx.coroutines.delay(750L)
    }
}
''',
    )


@_hotfix2_normalize_eof
def patch_windows_home(text: str) -> str:
    """
    Remove only the standalone duplicate start-with-Windows control when
    its complete composable call is identifiable. Keep the Settings control.
    """
    marker = "// Kinescope 001: startup preferences belong to Settings."

    if marker in text:
        return text

    settings = read(WIN_UI / "SettingsScreen.kt")

    if not re.search(r"(?i)(autostart|startWithWindows)", settings):
        warn("Windows Home: no confirmed Settings equivalent for autostart")
        return text

    masked = kotlin_mask(text)

    calls = list(
        re.finditer(
            r"^(?P<indent>[ \t]*)(?P<name>"
            r"(?:Fluent|Setting|Settings|Home|Preference|App)?"
            r"(?:ToggleRow|SwitchRow|ToggleSetting|SwitchSetting|ToggleLine)"
            r")\s*\(",
            masked,
            re.MULTILINE,
        )
    )

    candidates: list[tuple[int, int, str]] = []

    for match in calls:
        opening = masked.find("(", match.start(), match.end())
        closing = find_closing(text, opening)
        end = closing + 1

        suffix = masked[end:]
        trailing_lambda = re.match(r"[ \t]*\{", suffix)

        if trailing_lambda:
            lambda_start = end + trailing_lambda.end() - 1
            end = find_closing(text, lambda_start) + 1

        call = text[match.start():end]

        if not re.search(
            r"(?i)(autostart|start_with_windows|startWithWindows)",
            call,
        ):
            continue

        if re.search(
            r"(?i)(strategy_auto|automaticStrategy|setAutomatic|setAuto\b)",
            call,
        ):
            continue

        if len(call) > 2500:
            continue

        candidates.append((match.start(), end, match.group("indent")))

    if len(candidates) == 1:
        start, end, indent = candidates[0]
        text = text[:start] + indent + marker + text[end:]
        info("Windows Home: removed the duplicated autostart setting")
    elif len(candidates) > 1:
        warn("Windows Home: ambiguous startup controls; preserved")
    else:
        info("Windows Home: no safely removable standalone startup control")

    return text


@_hotfix2_normalize_eof
def patch_windows_logs(text: str) -> str:
    """
    Memoize a plain report split if the desktop screen has that exact shape.
    Never cache a composable string lookup or a mutable service snapshot.
    """
    marker = "// Kinescope 001: reuse report lines between redraws."

    if marker in text:
        return text

    pattern = (
        r"^(?P<indent>[ \t]*)val (?P<out>reportLines|strategyLines) = "
        r"(?P<source>share|report|strategyReport)\.trimEnd\(\)\.lines\(\)"
        r"[ \t]*$"
    )

    matches = list(re.finditer(pattern, text, re.MULTILINE))

    if len(matches) != 1:
        return text

    match = matches[0]
    indent = match.group("indent")
    out = match.group("out")
    source = match.group("source")

    replacement = (
        f"{indent}{marker}\n"
        f"{indent}val {out} = androidx.compose.runtime.remember({source}) "
        f"{{ {source}.trimEnd().lines() }}"
    )

    return text[:match.start()] + replacement + text[match.end():]


@_hotfix2_normalize_eof
def patch_queue_rows(text: str) -> str:
    marker = "// Kinescope 001: avoid constructing a set for every progress tick."

    if marker in text:
        return text

    return once(
        text,
        "if (job.state in setOf(JobState.PREPARING, JobState.RUNNING, "
        "JobState.PROCESSING, JobState.SAVING)) {",
        marker + "\n"
        "                if (\n"
        "                    job.state == JobState.PREPARING ||\n"
        "                    job.state == JobState.RUNNING ||\n"
        "                    job.state == JobState.PROCESSING ||\n"
        "                    job.state == JobState.SAVING\n"
        "                ) {",
        "queue progress allocation",
    )


@_hotfix2_normalize_eof
def patch_router_policy(text: str) -> str:
    if "internal object EvidenceWindow001" in text:
        return text

    extra = r'''
/**
 * Kinescope 001: pure, bounded accounting for correlated negative evidence.
 *
 * The policy is scoped by the caller to one connection class. A burst is
 * ambiguous rather than proof that unrelated methods all independently
 * failed. Existing quarantine and recovery can still operate immediately.
 *
 * Times are wall-clock milliseconds because evidence survives process restarts.
 * A backwards clock jump discards future timestamps rather than extending
 * a penalty indefinitely.
 */
internal object EvidenceWindow001 {
    const val BURST_MS = 60_000L
    const val DAY_MS = 86_400_000L
    const val MAX_NEGATIVE_UNITS = 10
    const val HARD_UNITS = 5
    const val SOFT_UNITS = 2
    const val MAX_ROWS = 256

    data class Entry(
        val line: String,
        val at: Long,
        val units: Int
    )

    data class Decision(
        val entries: List<Entry>,
        val record: Boolean,
        val commonMode: Boolean,
        val capped: Boolean
    )

    fun parse(raw: String?, now: Long): List<Entry> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.lineSequence().mapNotNull { row ->
            val fields = row.split('\t', limit = 3)
            if (fields.size != 3) return@mapNotNull null
            val at = fields[0].toLongOrNull() ?: return@mapNotNull null
            val units = fields[1].toIntOrNull() ?: return@mapNotNull null
            val line = fields[2]
            if (at <= 0L || at > now || now - at >= DAY_MS) return@mapNotNull null
            if (units !in listOf(0, SOFT_UNITS, HARD_UNITS)) return@mapNotNull null
            if (line.isBlank() || line.length > 4096 || '\t' in line) return@mapNotNull null
            Entry(line, at, units)
        }.toList().takeLast(MAX_ROWS)
    }

    fun serialize(entries: List<Entry>): String =
        entries.takeLast(MAX_ROWS).joinToString("\n") {
            "${it.at}\t${it.units}\t${it.line}"
        }

    fun decide(
        existing: List<Entry>,
        line: String,
        soft: Boolean,
        now: Long
    ): Decision {
        val current = existing.filter {
            it.at > 0L && it.at <= now && now - it.at < DAY_MS
        }

        val recent = current.asSequence()
            .filter { now - it.at < BURST_MS }
            .map { it.line }
            .plus(line)
            .distinct()
            .toList()

        val commonMode = recent.size >= 4 &&
            recent.map { StrategyCluster.key(it) }.distinct().size >= 3

        val units = if (soft) SOFT_UNITS else HARD_UNITS
        val used = current.filter { it.line == line }.sumOf { it.units }
        val capped = used + units > MAX_NEGATIVE_UNITS
        val record = !commonMode && !capped

        // Keep a zero-weight observation for the burst detector only.
        // Do not retain unlimited zero-weight rows for the same line.
        val retained = current.filterNot {
            it.units == 0 && (it.line == line || now - it.at >= BURST_MS)
        }

        val next = (retained + Entry(line, now, if (record) units else 0))
            .takeLast(MAX_ROWS)

        return Decision(next, record, commonMode, capped)
    }

    fun afterSuccess(entries: List<Entry>, line: String): List<Entry> =
        entries.filterNot { it.line == line && it.units == 0 }
}
'''

    return append_code(text, extra)


@_hotfix2_normalize_eof
def patch_evidence_storage(text: str) -> str:
    marker = 'private const val KEY_EVIDENCE_WINDOW_001 = "evidence_window_001"'

    if marker in text:
        require(text, "EvidenceWindow001.decide(", "negative evidence policy")
        return text

    text = once(
        text,
        'private const val KEY_LEARNED = "learned"',
        'private const val KEY_LEARNED = "learned"\n'
        "    " + marker,
        "negative evidence preference",
    )

    def quarantine(body: str) -> str:
        body = once(
            body,
            "recordOutcome(context, cls, line, outcome, now)",
            """// Kinescope 001: cap repeated negative evidence, not recovery.
            val store = prefs(context)
            val evidenceKey = key(KEY_EVIDENCE_WINDOW_001, cls)
            val evidence = EvidenceWindow001.parse(
                store.getString(evidenceKey, null),
                now
            )
            val decision = EvidenceWindow001.decide(
                evidence,
                line,
                outcome == StrategyOutcome.SOFT_BAD,
                now
            )
            store.edit()
                .putString(evidenceKey, EvidenceWindow001.serialize(decision.entries))
                .apply()

            if (decision.record) {
                recordOutcome(context, cls, line, outcome, now)
            }""",
            "bounded failure learning",
        )

        body = once(
            body,
            "val entry = learned(context, cls)[line]",
            """val entry = if (decision.record) learned(context, cls)[line] else null""",
            "temporary quarantine evidence",
        )

        body = once(
            body,
            "val length = forMs ?: QuarantinePolicy.durationMs("
            "QuarantinePolicy.level(entry?.badStreak ?: 1, "
            "entry?.lastBadAt ?: now, now))",
            """val length = forMs ?: if (decision.record) {
                QuarantinePolicy.durationMs(
                    QuarantinePolicy.level(entry?.badStreak ?: 1, entry?.lastBadAt ?: now, now)
                )
            } else {
                QUARANTINE_MS
            }""",
            "bounded temporary quarantine",
        )

        body = once(
            body,
            "val next = QuarantineList.add(current, line, now + length)",
            """val next = QuarantineList.add(
                current, line, maxOf(current[line] ?: 0L, now + length)
            )""",
            "preserve existing quarantine expiry",
        )

        body = once(
            body,
            "val primary = prefs(context).getString("
            "key(KEY_VERIFIED_STRATEGY, cls), null) ?: return",
            """if (!decision.record) return
            val primary = prefs(context).getString(
                key(KEY_VERIFIED_STRATEGY, cls), null
            ) ?: return""",
            "do not permanently demote capped evidence",
        )

        return body

    text = edit_function(text, "quarantine", quarantine)

    def promote(body: str) -> str:
        return once(
            body,
            "recordOutcome(context, cls, line, StrategyOutcome.REAL_OK, now)",
            """recordOutcome(context, cls, line, StrategyOutcome.REAL_OK, now)
            // Successful real use clears an obsolete temporary penalty.
            clearQuarantine(context, cls, line)
            val evidenceKey = key(KEY_EVIDENCE_WINDOW_001, cls)
            val recorded = EvidenceWindow001.parse(store.getString(evidenceKey, null), now)
            val cleaned = EvidenceWindow001.afterSuccess(recorded, line)
            if (cleaned != recorded) {
                store.edit()
                    .putString(evidenceKey, EvidenceWindow001.serialize(cleaned))
                    .apply()
            }""",
            "successful connection clears temporary penalty",
        )

    return edit_function(text, "promoteVerified", promote)


@_hotfix2_normalize_eof
def patch_router_tests(text: str) -> str:
    if "class EvidenceWindow001Test" in text:
        return text

    return append_code(
        text,
        r'''
/** Kinescope 001: negative evidence is bounded independently of recovery. */
class EvidenceWindow001Test {
    private val now = 10L * EvidenceWindow001.DAY_MS

    @org.junit.Test
    fun twoHardFailuresAreTheDailyLimit() {
        val line = StrategyPriority.WIFI.first()
        val first = EvidenceWindow001.decide(emptyList(), line, false, now)
        val second = EvidenceWindow001.decide(first.entries, line, false, now + 1)
        val third = EvidenceWindow001.decide(second.entries, line, false, now + 2)

        org.junit.Assert.assertTrue(first.record)
        org.junit.Assert.assertTrue(second.record)
        org.junit.Assert.assertFalse(third.record)
        org.junit.Assert.assertTrue(third.capped)
        org.junit.Assert.assertEquals(10, third.entries.sumOf { it.units })
    }

    @org.junit.Test
    fun fiveWeakFailuresHaveTheSameMaximumWeight() {
        val line = StrategyPriority.MOBILE.first()
        var entries = emptyList<EvidenceWindow001.Entry>()
        repeat(5) { index ->
            val decision = EvidenceWindow001.decide(entries, line, true, now + index)
            org.junit.Assert.assertTrue(decision.record)
            entries = decision.entries
        }
        val sixth = EvidenceWindow001.decide(entries, line, true, now + 10)
        org.junit.Assert.assertFalse(sixth.record)
        org.junit.Assert.assertTrue(sixth.capped)
    }

    @org.junit.Test
    fun evidenceExpiresAndClockReversalDoesNotFreezeTheRecord() {
        val line = StrategyPriority.WIFI.first()
        val previous = listOf(
            EvidenceWindow001.Entry(line, now - EvidenceWindow001.DAY_MS, 5),
            EvidenceWindow001.Entry(line, now + 100_000L, 5)
        )
        val decision = EvidenceWindow001.decide(previous, line, false, now)
        org.junit.Assert.assertTrue(decision.record)
        org.junit.Assert.assertEquals(1, decision.entries.size)
    }

    @org.junit.Test
    fun aBurstAcrossIndependentFamiliesDoesNotAddAnotherNegativeMark() {
        val all = (StrategyPriority.ALL + DpiBuiltInStrategies.lines)
            .distinct()
            .distinctBy { StrategyCluster.key(it) }

        org.junit.Assert.assertTrue(all.size >= 3)

        val fourth = (StrategyPriority.ALL + DpiBuiltInStrategies.lines)
            .distinct()
            .first { it !in all.take(3) }

        val previous = all.take(3).mapIndexed { index, line ->
            EvidenceWindow001.Entry(line, now - 1_000L - index, 5)
        }

        val decision = EvidenceWindow001.decide(previous, fourth, false, now)
        org.junit.Assert.assertTrue(decision.commonMode)
        org.junit.Assert.assertFalse(decision.record)
        org.junit.Assert.assertEquals(0, decision.entries.last().units)
    }

    @org.junit.Test
    fun unrelatedOldFailuresDoNotFormABurst() {
        val lines = (StrategyPriority.ALL + DpiBuiltInStrategies.lines)
            .distinct().take(5)
        val previous = lines.take(4).map {
            EvidenceWindow001.Entry(it, now - EvidenceWindow001.BURST_MS - 1, 5)
        }
        val decision = EvidenceWindow001.decide(previous, lines.last(), false, now)
        org.junit.Assert.assertFalse(decision.commonMode)
        org.junit.Assert.assertTrue(decision.record)
    }

    @org.junit.Test
    fun persistedWindowIgnoresCorruptRows() {
        val line = StrategyPriority.WIFI.first()
        val expected = listOf(EvidenceWindow001.Entry(line, now, 5))
        val encoded = EvidenceWindow001.serialize(expected)
        val decoded = EvidenceWindow001.parse(
            "bad\n0\t5\tinvalid\n$encoded\nbroken",
            now
        )
        org.junit.Assert.assertEquals(expected, decoded)
    }

    @org.junit.Test
    fun successDoesNotEraseTheDailyEvidenceBudget() {
        val line = StrategyPriority.WIFI.first()
        val previous = listOf(
            EvidenceWindow001.Entry(line, now - 2, 5),
            EvidenceWindow001.Entry(line, now - 1, 5),
            EvidenceWindow001.Entry(line, now, 0)
        )
        val cleaned = EvidenceWindow001.afterSuccess(previous, line)
        org.junit.Assert.assertEquals(2, cleaned.size)
        org.junit.Assert.assertTrue(
            EvidenceWindow001.decide(cleaned, line, false, now + 1).capped
        )
    }
}
''',
    )


@_hotfix2_normalize_eof
def patch_download_saving(text: str) -> str:
    marker = "// Kinescope 001: never let a refresh interrupt a publication commit."

    if marker in text:
        return text

    def pause_all(body: str) -> str:
        body = once(
            body,
            "workerThread?.interrupt()",
            """// Kinescope 001: never let a refresh interrupt a publication commit.
        val active = activeJobId?.let { DownloadJobStore.find(this, it) }
        if (active?.state != JobState.SAVING) workerThread?.interrupt()""",
            "protect publication from forced refresh",
        )

        body = once(
            body,
            "if (job.state in EXECUTION_STATES) {",
            "if (job.state in EXECUTION_STATES && job.state != JobState.SAVING) {",
            "protect saving journal state",
        )

        return body

    text = edit_function(text, "handlePauseAll", pause_all)

    def stop(body: str) -> str:
        return once(
            body,
            "if (job.state in TERMINAL_STATES) return",
            "if (job.state in TERMINAL_STATES || job.state == JobState.SAVING) return",
            "protect saving job from stale stop",
        )

    return edit_function(text, "handleStop", stop)


@_hotfix2_normalize_eof
def patch_download_ui(text: str) -> str:
    marker = "// Kinescope 001: the service owns removal after a confirmed stop."

    if marker in text:
        return text

    return once(
        text,
        "if (sendControl(context, ACTION_STOP, id, foreground = false)) "
        "DownloadQueueBus.remove(id)",
        marker + "\n"
        "            if (DownloadQueueBus.find(id)?.state == JobState.SAVING) return\n"
        "            sendControl(context, ACTION_STOP, id, foreground = false)",
        "stop row visibility",
    )


@_hotfix2_normalize_eof
def patch_strategy_storage(text: str) -> str:
    text = patch_strategy_store(text)
    text = patch_evidence_storage(text)
    return text


@_hotfix2_normalize_eof
def patch_download_service(text: str) -> str:
    text = patch_download_saving(text)
    text = patch_download_ui(text)
    return text


def check_baseline() -> None:
    required = (
        Path("gradlew"),
        Path("settings.gradle.kts"),
        Path("app/build.gradle.kts"),
        Path("windows/build.gradle.kts"),
        Path("windows/shared-sources.txt"),
        Path("windows/shared-tests.txt"),
        Path("STRATEGY_ROUTER.md"),
        Path("ROADMAP.md"),
        Path("CHANGELOG.md"),
        APP / "StrategyPosterior.kt",
        APP / "StrategyCluster.kt",
        APP / "OutageGuard.kt",
        APP / "UpdateChain.kt",
        APP / "RandomCheck.kt",
        APP / "NetworkCheck.kt",
        APP / "ChainPlanner.kt",
        WIN_UI / "Fluent.kt",
        WIN_UI / "HomeScreen.kt",
    )

    for relative in required:
        if not absolute(relative).is_file():
            fail(f"Incorrect checkout or missing prerequisite: {relative}")

    require(
        read(Path("CHANGELOG.md")),
        "## Patch 95",
        "baseline patch level",
    )

    require(
        read(APP / "UpdateChain.kt"),
        "log:",
        "patch 95 UpdateChain callback",
    )

    require(
        read(APP / "DpiStrategyStore.kt"),
        "QuarantinePolicy.durationMs(",
        "patch 91 quarantine policy",
    )

    require(
        read(APP / "DpiBypass.kt"),
        "OutageGuard.isOutage(",
        "patch 93 outage guard",
    )

    shared = read(Path("windows/shared-sources.txt"))

    for filename in (
        "StrategyRouter.kt",
        "StrategyCluster.kt",
        "DpiStrategyStore.kt",
        "NetworkCheck.kt",
        "DpiBypass.kt",
        "DpiSearch.kt",
    ):
        require(shared, filename, "Windows shared-source contract")

    shared_tests = read(Path("windows/shared-tests.txt"))

    for filename in (
        "StrategyRouterTest.kt",
        "NetworkCheckTest.kt",
        "DownloadQueueBusTest.kt",
        "BypassDashboardTest.kt",
    ):
        require(shared_tests, filename, "Windows shared-test contract")

    for relative in (
        Path("app/src/main/res/values/strings.xml"),
        Path("app/src/main/res/values-ru/strings.xml"),
    ):
        root = ET.fromstring(read(relative))
        keys = {
            node.attrib.get("name")
            for node in root.findall("string")
        }

        for key in (
            "dash_tunnel_off",
            "dash_check_ways",
            "dash_youtube_label",
            "dash_refresh_cd",
            "dash_youtube_no_answer",
            "bypass_stop_search",
            "bypass_notification_starting",
            "groups_title",
            "hints_title",
            "strategy_show",
            "strategy_hide",
            "error_no_internet",
        ):
            if key not in keys:
                fail(f"Missing existing resource {key} in {relative}")


def validate_cross_file_contract(files: dict[Path, str]) -> None:
    def current(path: Path) -> str:
        return files[path] if path in files else read(path)

    dashboard = current(APP / "BypassDashboard.kt")
    model = current(APP / "BypassDashboardModel.kt")
    home = current(APP / "HomeScreen.kt")
    store = current(APP / "DpiStrategyStore.kt")
    bypass = current(APP / "DpiBypass.kt")
    policy = current(APP / "StrategyRouter.kt")
    network = current(APP / "NetworkCheck.kt")
    queue = current(APP / "DownloadQueueBus.kt")

    if dashboard.count("PowerCircle(") != 1:
        fail("Android Home must have exactly one primary power control")

    for token in (
        "rememberInfiniteTransition(",
        "infiniteRepeatable(",
        "TunnelBar(",
        "TunnelStatusBar(",
        "HeartbeatLine(",
        "ActionButton(",
    ):
        if token in dashboard:
            fail(f"Android dashboard still contains {token}")

    for token in (
        "DpiSearchService.stop(context)",
        "onStopTunnel()",
        "onOpenApp()",
        "startCheck()",
        "RefreshButton(",
        "AutomaticStrategySection(",
        "ManualStrategyDropdown(",
        "CheckHint(",
        "SearchStrip(",
        "routerEventText(",
    ):
        require(dashboard, token, "dashboard action preservation")

    require(model, "DashTap.STOP_TUNNEL", "dashboard stop action")
    require(home, "StrategyGroupsCard()", "network groups preservation")
    require(home, "HintsPanel()", "hints preservation")
    require(home, "VerificationBanner(", "verification banner preservation")
    require(home, "ErrorBanner(", "network banner preservation")

    for token in (
        "MAX_FALLBACKS = ChainPlanner.MAX_CHAIN - 1",
        "DpiStrategyParser.parse(primary)",
        "StrategyDenylist.filter(",
        "DpiPrefs.consistently",
        "EvidenceWindow001.decide(",
        "clearQuarantine(context, cls, line)",
        "val existingBeforeSeed =",
    ):
        require(store, token, "strategy storage contract")

    for token in (
        "val outage = OutageGuard.isOutage(usable)",
        "OutageGuard.recordable(usable)",
        "NetworkState.connectionClass(context) != cls",
        "DpiStrategySearch.ranked(applicable)",
    ):
        require(bypass, token, "search evidence contract")

    require(policy, "const val BONUS = 0", "posterior priority contract")
    require(policy, "internal object EvidenceWindow001", "evidence window")

    if network.count('endpointIdentificationAlgorithm = "HTTPS"') < 4:
        fail("TLS hostname-verification contract changed unexpectedly")

    for token in (
        "fun complete(id: String)",
        "_completionVersion.update { it + 1L }",
        "MutableStateFlow<List<DownloadJobStatus>>",
    ):
        require(queue, token, "queue completion contract")

    for relative, text in files.items():
        if relative.suffix not in ALLOWED_SUFFIXES:
            fail(f"Non-source file selected for modification: {relative}")

        if relative.name in {
            "DpiStrategies.kt",
            "DnsFallback.kt",
            "PrivateDns.kt",
            "TunnelConfig.kt",
            "CookieJarFile.kt",
            "YouTubeAuth.kt",
            "InstagramAuth.kt",
            "WebSessionLogin.kt",
            "EngineController.kt",
        }:
            fail(f"Protected source selected for modification: {relative}")

        if "AppLog." in text and relative.name in {
            "StrategyRouter.kt",
            "StrategyPosterior.kt",
            "UpdateChain.kt",
        }:
            fail(f"Unexpected Android logging in pure policy: {relative}")


def build_plan() -> list[Change]:
    transforms: list[tuple[Path, Callable[[str], str]]] = [
        (APP / "BypassDashboardModel.kt", patch_dashboard_model),
        (TEST / "BypassDashboardTest.kt", patch_dashboard_tests),
        (APP / "BypassDashboard.kt", patch_dashboard),
        (APP / "HomeScreen.kt", patch_home),
        (APP / "StrategyPicker.kt", patch_strategy_picker),
        (APP / "BypassSettings.kt", patch_settings),
        (APP / "MainActivity.kt", patch_main_activity),
        (APP / "LogsScreen.kt", patch_logs),
        (APP / "QueueAndLibrary.kt", patch_queue_rows),
        (APP / "DownloadQueueBus.kt", patch_queue_bus),
        (TEST / "DownloadQueueBusTest.kt", patch_queue_tests),
        (APP / "NetworkCheck.kt", patch_network_check),
        (TEST / "NetworkCheckTest.kt", patch_network_tests),
        (APP / "DpiSearch.kt", patch_search),
        (APP / "StrategyRouter.kt", patch_router_policy),
        (TEST / "StrategyRouterTest.kt", patch_router_tests),
        (APP / "DpiStrategyStore.kt", patch_strategy_storage),
        (APP / "DpiBypass.kt", patch_dpi_bypass),
        (APP / "BypassVpnService.kt", patch_android_service),
        (APP / "DpiSearchService.kt", patch_search_service),
        (APP / "DownloadService.kt", patch_download_service),
        (WIN_UI / "Fluent.kt", patch_windows_fluent),
        (WIN_UI / "PowerButton.kt", patch_windows_power),
        (WIN_UI / "HomeScreen.kt", patch_windows_home),
        (WIN_UI / "LogsScreen.kt", patch_windows_logs),
    ]

    changes: list[Change] = []
    outputs: dict[Path, str] = {}

    for relative, transform in transforms:
        path = absolute(relative)

        if not path.is_file():
            fail(f"Source file is missing: {relative}")

        old_bytes = path.read_bytes()
        old_text = old_bytes.decode("utf-8").replace("\r\n", "\n")

        try:
            result = transform(old_text)
            second = transform(result)
            third = transform(second)
        except PatchError as error:
            fail(f"{relative}: {error}")

        if result != second or second != third:
            fail(f"Transformation is not idempotent: {relative}")

        outputs[relative] = result

        if result == old_text:
            info(f"Unchanged: {relative}")
            continue

        validate_kotlin(result, str(relative))

        if b"\r\n" in old_bytes:
            new_bytes = result.replace("\n", "\r\n").encode("utf-8")
        else:
            new_bytes = result.encode("utf-8")

        mode = stat.S_IMODE(path.stat().st_mode)

        changes.append(
            Change(
                path=relative,
                old=old_bytes,
                new=new_bytes,
                mode=mode,
            )
        )

        info(f"Prepared: {relative}")

    validate_cross_file_contract(outputs)

    return changes


def actual_backup_root() -> Path:
    if (ROOT / ".git").is_dir():
        return BACKUP_ROOT

    result = subprocess.run(
        ["git", "rev-parse", "--git-dir"],
        cwd=ROOT,
        capture_output=True,
        text=True,
    )

    if result.returncode != 0:
        fail("This script requires a Git checkout for recoverable backups")

    git_dir = Path(result.stdout.strip())

    if not git_dir.is_absolute():
        git_dir = ROOT / git_dir

    return git_dir.resolve() / "kinescope-patches"


def save_backup(changes: list[Change]) -> Path:
    root = actual_backup_root()
    root.mkdir(parents=True, exist_ok=True)

    directory = Path(tempfile.mkdtemp(prefix="001-", dir=root))
    directory.chmod(0o700)

    manifest = {
        "patch": "001",
        "created_at": int(time.time()),
        "files": [],
    }

    for index, change in enumerate(changes):
        backup_name = f"{index:03d}.source"
        target = directory / backup_name
        target.write_bytes(change.old)
        target.chmod(0o600)

        manifest["files"].append(
            {
                "path": change.path.as_posix(),
                "backup": backup_name,
                "before": sha(change.old),
                "after": sha(change.new),
                "mode": change.mode,
            }
        )

    metadata = directory / "manifest.json"
    metadata.write_text(
        json.dumps(manifest, indent=2),
        encoding="utf-8",
    )
    metadata.chmod(0o600)

    info(f"Recovery snapshot: {directory}")

    return directory


def restore_snapshot(directory: Path) -> None:
    directory = directory.expanduser().resolve()

    try:
        directory.relative_to(actual_backup_root().resolve())
    except ValueError:
        fail("Snapshot must be inside this checkout's patch backup directory")

    manifest_file = directory / "manifest.json"

    if not manifest_file.is_file():
        fail("Snapshot manifest is missing")

    manifest = json.loads(manifest_file.read_text(encoding="utf-8"))

    if manifest.get("patch") != "001":
        fail("Unexpected snapshot version")

    pending = []

    for entry in manifest["files"]:
        relative = Path(entry["path"])

        if relative.suffix != ".kt":
            fail(f"Unexpected snapshot target: {relative}")

        path = absolute(relative)
        backup_name = entry["backup"]

        if not re.fullmatch(r"\d{3}\.source", backup_name):
            fail("Unexpected snapshot member")

        original = (directory / backup_name).read_bytes()

        if sha(original) != entry["before"]:
            fail(f"Corrupt backup for {relative}")

        existing = path.read_bytes()

        if sha(existing) == entry["before"]:
            continue

        if sha(existing) != entry["after"]:
            fail(
                f"{relative} was changed after applying the patch. "
                "Refusing to discard newer work."
            )

        pending.append((path, original, entry["mode"]))

    for path, data, mode in pending:
        atomic_write(path, data, mode)

    info(f"Restored {len(pending)} source files")


def show_diff(changes: list[Change]) -> None:
    for change in changes:
        before = change.old.decode("utf-8").splitlines(keepends=True)
        after = change.new.decode("utf-8").splitlines(keepends=True)

        sys.stdout.writelines(
            difflib.unified_diff(
                before,
                after,
                fromfile="a/" + change.path.as_posix(),
                tofile="b/" + change.path.as_posix(),
            )
        )


def apply_changes(changes: list[Change]) -> None:
    for change in changes:
        path = absolute(change.path)

        if path.read_bytes() != change.old:
            fail(f"Source changed during preparation: {change.path}")

    for change in changes:
        path = absolute(change.path)

        if path.read_bytes() != change.old:
            fail(f"Concurrent modification detected: {change.path}")

        atomic_write(path, change.new, change.mode)

        if path.read_bytes() != change.new:
            fail(f"Write verification failed: {change.path}")

        info(f"Applied: {change.path}")


def rollback_changes(changes: list[Change]) -> None:
    errors = []

    for change in reversed(changes):
        try:
            path = absolute(change.path)
            existing = path.read_bytes()

            if existing == change.old:
                continue

            if existing != change.new:
                errors.append(
                    f"{change.path}: modified externally; not overwritten"
                )
                continue

            atomic_write(path, change.old, change.mode)

        except Exception as error:
            errors.append(f"{change.path}: {error}")

    if errors:
        for message in errors:
            warn(message)

        fail("Rollback was incomplete. Use the recovery snapshot.")

    info("All source files restored to their original contents")


def run_command(command: list[str]) -> None:
    info("Running: " + " ".join(command))

    result = subprocess.run(
        command,
        cwd=ROOT,
        env=os.environ.copy(),
    )

    if result.returncode != 0:
        fail(
            f"Verification failed with exit code {result.returncode}: "
            + " ".join(command)
        )


def gradle_command(*arguments: str) -> list[str]:
    wrapper = absolute(Path("gradlew"))

    if os.access(wrapper, os.X_OK):
        return ["./gradlew", *arguments]

    if shutil.which("bash") is None:
        fail("The Gradle wrapper is not executable and bash is unavailable")

    return ["bash", "./gradlew", *arguments]


def verify_sources(changes: list[Change]) -> None:
    for change in changes:
        actual = absolute(change.path).read_bytes()

        if actual != change.new:
            fail(f"Unexpected source modification: {change.path}")

    if shutil.which("git") and changes:
        run_command(
            ["git", "diff", "--check", "--"]
            + [change.path.as_posix() for change in changes]
        )


def verify_builds() -> None:
    run_command(
        gradle_command(
            "-p",
            "windows",
            "--no-daemon",
            "test",
        )
    )

    run_command(
        gradle_command(
            "--no-daemon",
            "testDebugUnitTest",
            "lintDebug",
            "assembleDebug",
        )
    )


def verify_merged_manifest() -> None:
    base = ROOT / "app" / "build" / "intermediates"

    if not base.is_dir():
        return

    candidates = [
        path
        for path in base.rglob("AndroidManifest.xml")
        if "merged_manifest" in path.as_posix()
        and "debug" in path.as_posix().lower()
    ]

    if not candidates:
        warn("No merged debug manifest was found for the permission audit")
        return

    android_name = "{http://schemas.android.com/apk/res/android}name"

    for path in candidates:
        root = ET.parse(path).getroot()

        if root.attrib.get("package") != "com.kinescope.app":
            continue

        permissions = {
            node.attrib.get(android_name)
            for node in root.findall("uses-permission")
        }

        if (
            "android.permission.ACCESS_FINE_LOCATION" in permissions
            and "android.permission.ACCESS_COARSE_LOCATION" not in permissions
        ):
            fail(
                "Merged debug manifest contains fine location without coarse "
                f"location: {path.relative_to(ROOT)}"
            )

        info("Merged manifest: location permission pair verified")
        return

    warn("No application merged manifest matched the expected package")


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Apply and verify the Kinescope 001 source patch."
    )

    parser.add_argument(
        "--dry-run",
        action="store_true",
        help="Show a unified diff without changing any source files.",
    )

    parser.add_argument(
        "--offline-reference",
        action="store_true",
        help="Skip the optional public upstream comparison.",
    )

    parser.add_argument(
        "--keep-on-failure",
        action="store_true",
        help="Keep patched sources if Gradle verification fails.",
    )

    parser.add_argument(
        "--restore",
        type=Path,
        metavar="SNAPSHOT",
        help="Restore the specified recovery snapshot without overwriting later edits.",
    )

    return parser.parse_args()


def main() -> int:
    args = parse_args()

    if args.restore:
        restore_snapshot(args.restore)
        return 0

    info("Kinescope 001 — conservative source-only reliability sprint")
    info(f"Repository: {ROOT}")

    check_baseline()

    info("Checking source anchors and three-pass idempotency")
    changes = build_plan()

    if args.dry_run:
        show_diff(changes)
        info(f"Dry run complete: {len(changes)} files would change")
        return 0

    if not args.offline_reference:
        reference_comparison()

    if not changes:
        info("Patch is already applied; no source changes required")
        verify_builds()
        verify_merged_manifest()
        info("Verification completed")
        return 0

    info(f"Source files selected for modification: {len(changes)}")

    backup = save_backup(changes)
    applied = False

    try:
        applied = True
        apply_changes(changes)

        info("Checking the applied checkout for idempotency")
        repeated = build_plan()

        if repeated:
            fail(
                "A second application would modify: "
                + ", ".join(str(change.path) for change in repeated)
            )

        verify_sources(changes)

        info("Starting Windows and Android verification")
        verify_builds()
        verify_merged_manifest()
        verify_sources(changes)

    except BaseException:
        if applied and not args.keep_on_failure:
            warn("Verification did not complete; restoring original sources")
            rollback_changes(changes)
        else:
            warn("Patched sources retained for inspection")

        warn(f"Recovery snapshot: {backup}")
        warn(f"Restore command: python3 001.py --restore {backup}")
        raise

    info("Windows JVM tests passed")
    info("Android unit tests, lint and debug assembly passed")
    info(f"Modified Kotlin files: {len(changes)}")
    info("Documentation, native sources and release workflows were not modified")
    info("No Git commit or push was performed")
    info("Real-device connectivity and desktop performance remain unverified")
    info(f"Recovery snapshot: {backup}")

    return 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except KeyboardInterrupt:
        warn("Interrupted")
        sys.exit(130)
    except (PatchError, OSError, ValueError, ET.ParseError) as error:
        print(f"[001] ERROR: {error}", file=sys.stderr, flush=True)
        sys.exit(1)
