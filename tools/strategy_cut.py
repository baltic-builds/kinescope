#!/usr/bin/env python3
"""Cut the strategy preset and the exclusion list from tester reports (patch 85).

Reads any number of `kinescope-strategies` reports (the long fmt=1 report from Logs -> Strategies -> Copy report, or the short good/bad
list from Copy good/bad list, in a .txt, or a .docx the report was pasted into), merges them per connection class and strategy, and prints:
  * the best strategies per class (the preset candidates) and the worst (the exclusion candidates), with the rule that put them there;
  * ready-to-paste Kotlin for `StrategyPriority.WIFI` / `MOBILE` and `StrategyDenylist.LINES`;
  * conflicts with what the app has now (a preset line that failed, an excluded line that worked).

    python3 tools/strategy_cut.py report1.txt report2.docx [--min-reports 1] [--top 8] [--worst 10] [--json]

The rules are in STRATEGY_ROUTER.md section 7g. The "best" rule (a Wilson lower bound over weighted successes) is the one the app's own report uses
for `v=top` (StrategyVerdict.kt); this tool applies it to the SUM of many reports, and its "worst" rule needs 4 failures in total (the app marks
`v=out` after 3 on one class). When run from the repository it also compares the result with the lists in StrategyRouter.kt.
Standard library only (a .docx is read with zipfile).
"""
import argparse
import json
import math
import re
import sys
import zipfile

# fmt=1 rows end "seen=D s=..."; fmt=2 rows may carry " v=top|out" and " tag=preset|excluded" before " s=". Digest lines ("net=wifi lb=79 ok=...")
# repeat rows that are already there and match neither pattern, so nothing is counted twice.
LONG = re.compile(r"net=(\w+) rate=\d+% test=(\d+)/(\d+) real=(\d+)/(\d+) stall=(\d+) avg=(\d+) best=\d+ last=\d+ used=\S+ first=\S+ seen=\S+(?: v=\w+)?(?: tag=\w+)? s=(.*)$")
SHORT = re.compile(r"net=(\w+) ok=(\d+) fail=(\d+) stall=(\d+) rate=\d+%(?: tag=\w+)? s=(.*)$")

# The rules (keep in step with StrategyVerdict.kt).
Z = 1.64            # Wilson lower bound, about 90% confidence
REAL_WEIGHT = 2     # a real use counts double a test
STALL_WEIGHT = 0.5  # a weak failure counts half a failure
TOP_MIN_OK = 3      # at least this many weighted successes on the class
TOP_MIN_LOWER = 0.5
DENY_MIN_FAILS = 4  # failed tests + real failures, summed over every report and class, with no success anywhere


# Patch 88 (fmt=3): the one simple record, `net=wifi ok=3 fail=1 s=<strategy>` (a stall is already counted as a failure).
SIMPLE = re.compile(r"net=(\w+) ok=(\d+) fail=(\d+) s=(.*)$")


def text_of(path):
    if path.lower().endswith(".docx"):
        with zipfile.ZipFile(path) as z:
            xml = z.read("word/document.xml").decode("utf-8")
        xml = re.sub(r"</w:p>", "\n", xml)
        xml = re.sub(r"<[^>]+>", "", xml)
        return xml.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", '"').replace("&apos;", "'")
    with open(path, encoding="utf-8") as f:
        return f.read()


def parse(text):
    rows = []
    for raw in text.splitlines():
        line = raw.strip()
        m = LONG.match(line)
        if m:
            net, tw, tt, ro, rb, st, avg, s = m.groups()
            rows.append(dict(net=net, tests=int(tt), tests_ok=int(tw), real_ok=int(ro), real_bad=int(rb), stall=int(st), s=s.strip()))
            continue
        m = SHORT.match(line)
        if m:
            net, ok, fail, st, s = m.groups()
            rows.append(dict(net=net, tests=int(ok) + int(fail), tests_ok=int(ok), real_ok=0, real_bad=0, stall=int(st), s=s.strip()))
            continue
        m = SIMPLE.match(line)
        if m:
            net, ok, fail, s = m.groups()
            rows.append(dict(net=net, tests=int(ok) + int(fail), tests_ok=int(ok), real_ok=0, real_bad=0, stall=0, s=s.strip()))
    return rows


def wilson_lower(successes, n, z=Z):
    if n <= 0:
        return 0.0
    p = successes / n
    return (p + z * z / (2 * n) - z * math.sqrt((p * (1 - p) + z * z / (4 * n)) / n)) / (1 + z * z / n)


class Agg:
    def __init__(self):
        self.tests = self.tests_ok = self.real_ok = self.real_bad = self.stall = self.reports = 0

    def add(self, r):
        self.tests += r["tests"]; self.tests_ok += r["tests_ok"]; self.real_ok += r["real_ok"]; self.real_bad += r["real_bad"]; self.stall += r["stall"]
        self.reports += 1

    @property
    def ok(self):
        return self.tests_ok + self.real_ok

    @property
    def fails(self):
        return (self.tests - self.tests_ok) + self.real_bad

    @property
    def weighted_ok(self):
        return (self.tests_ok + REAL_WEIGHT * self.real_ok)

    @property
    def weighted_n(self):
        return self.tests + REAL_WEIGHT * (self.real_ok + self.real_bad) + STALL_WEIGHT * self.stall

    @property
    def lower(self):
        return wilson_lower(self.weighted_ok, self.weighted_n)


def merge(files):
    table = {}  # (net, line) -> Agg
    for path in files:
        for r in parse(text_of(path)):
            table.setdefault((r["net"], r["s"]), Agg()).add(r)
    return table


def current_lists(path):
    """The preset and exclusion lines now in StrategyRouter.kt: every dash-led string literal inside each object."""
    try:
        with open(path, encoding="utf-8") as f:
            src = f.read()
    except OSError:
        return None, None
    def literals(start_marker, end_marker):
        a = src.find(start_marker)
        if a < 0:
            return []
        b = src.find(end_marker, a + 1) if end_marker else len(src)
        b = len(src) if b < 0 else b
        return [m for m in re.findall(r'"(-[^"\n]*)"', src[a:b])]
    preset = literals("object StrategyPriority", "object StrategyDenylist")
    denied = literals("object StrategyDenylist", None)
    return list(dict.fromkeys(preset)), list(dict.fromkeys(denied))


def conflicts(table, preset, denied):
    """What the reports say against the lists the app has now."""
    per_line = {}
    for (net, line), agg in table.items():
        t = per_line.setdefault(line, dict(ok=0, fails=0))
        t["ok"] += agg.ok; t["fails"] += agg.fails
    out = []
    for line in preset or []:
        t = per_line.get(line)
        if t and t["ok"] == 0 and t["fails"] >= 3:
            out.append(("preset line never worked", t["fails"], line))
    for line in denied or []:
        t = per_line.get(line)
        if t and t["ok"] > 0:
            out.append(("excluded line worked", t["ok"], line))
    return out


def kotlin_list(name, lines):
    out = ["    val %s: List<String> = listOf(" % name]
    out += ["        %s%s" % (json.dumps(l, ensure_ascii=False).replace("$", "\\$"), "," if i < len(lines) - 1 else "") for i, l in enumerate(lines)]
    out.append("    )")
    return "\n".join(out)


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("files", nargs="+")
    ap.add_argument("--top", type=int, default=8)
    ap.add_argument("--worst", type=int, default=10)
    ap.add_argument("--min-reports", type=int, default=1, help="a strategy must appear in at least this many report rows to be cut")
    ap.add_argument("--min-lower", type=float, default=TOP_MIN_LOWER)
    ap.add_argument("--router", default="app/src/main/java/com/kinescope/app/StrategyRouter.kt", help="where the current lists are read from")
    ap.add_argument("--json", action="store_true")
    a = ap.parse_args(argv)
    table = merge(a.files)
    nets = sorted({n for n, _ in table})
    result = {"top": {}, "worst": []}
    for net in nets:
        ranked = [(agg.lower, line, agg) for (n, line), agg in table.items()
                  if n == net and agg.weighted_ok >= TOP_MIN_OK and agg.lower >= a.min_lower and agg.reports >= a.min_reports]
        ranked.sort(key=lambda t: (-t[0], -t[2].weighted_ok, t[1]))
        result["top"][net] = [(l, round(lo, 2), g) for lo, l, g in ranked[:a.top]]
    # worst: no success anywhere, summed over classes
    by_line = {}
    for (n, line), agg in table.items():
        t = by_line.setdefault(line, dict(ok=0, fails=0, stall=0, nets=set(), reports=0))
        t["ok"] += agg.ok; t["fails"] += agg.fails; t["stall"] += agg.stall; t["nets"].add(n); t["reports"] += agg.reports
    worst = [(t["fails"], t["stall"], len(t["nets"]), line) for line, t in by_line.items()
             if t["ok"] == 0 and t["fails"] >= DENY_MIN_FAILS and t["reports"] >= a.min_reports]
    worst.sort(key=lambda t: (-t[0], -t[1], -t[2], t[3]))
    result["worst"] = worst[:a.worst]
    if a.json:
        print(json.dumps({"top": {n: [(l, lo) for l, lo, _ in v] for n, v in result["top"].items()}, "worst": [w[3] for w in result["worst"]]}, indent=1))
        return 0
    print("reports: %s  strategies (class x line): %d" % (", ".join(a.files), len(table)))
    for net in nets:
        print("\n== best on %s (lower bound >= %.2f, weighted ok >= %d)" % (net, a.min_lower, TOP_MIN_OK))
        for l, lo, g in result["top"][net]:
            print("  %.2f  tests %d/%d real %d/%d stall %d  %s" % (lo, g.tests_ok, g.tests, g.real_ok, g.real_bad, g.stall, l[:100]))
    print("\n== worst (no success anywhere, >= %d failures in total)" % DENY_MIN_FAILS)
    for fails, st, nn, line in result["worst"]:
        print("  fails %d stall %d on %d class(es)  %s" % (fails, st, nn, line[:100]))
    preset, denied = current_lists(a.router)
    if preset is not None:
        tops = {l for v in result["top"].values() for l, _, _ in v}
        print("\n== against %s" % a.router)
        for kind, count, line in conflicts(table, preset, denied):
            print("  CONFLICT %s (%d)  %s" % (kind, count, line[:100]))
        print("  new candidates (best now, not in the preset):  %d" % len([l for l in tops if l not in preset]))
        for l in sorted(tops - set(preset)):
            print("    + %s" % l[:110])
        print("  drop candidates (in the preset, not among the best):  %d" % len([l for l in preset if l not in tops]))
        for l in preset:
            if l not in tops:
                print("    - %s" % l[:110])
    print("\n// ---- paste into StrategyRouter.kt ----")
    for net in nets:
        print(kotlin_list(net.upper() + "_CUT", [l for l, _, _ in result["top"][net]]))
    print(kotlin_list("DENY_CUT", [w[3] for w in result["worst"]]))
    return 0


if __name__ == "__main__":
    sys.exit(main())
