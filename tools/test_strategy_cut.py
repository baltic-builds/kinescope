import io, os, sys, tempfile, unittest, zipfile, contextlib
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import strategy_cut as sc

LONG1 = """#kinescope-strategies fmt=1
net=wifi rate=100% test=8/8 real=1/0 stall=0 avg=90 best=95 last=90 used=3m first=2026-11-01 seen=2026-12-01 s=-good
net=wifi rate=0% test=0/5 real=0/0 stall=0 avg=0 best=0 last=0 used=0m first=2026-11-01 seen=2026-12-01 s=-bad
net=mobile rate=100% test=1/1 real=0/0 stall=0 avg=60 best=60 last=60 used=0m first=2026-11-01 seen=2026-12-01 s=-lucky
"""
LONG2 = """net=wifi rate=100% test=3/3 real=0/0 stall=0 avg=90 best=95 last=90 used=3m first=2026-11-01 seen=2026-12-01 v=top tag=preset s=-good
#best net=wifi n=1 of 1
net=wifi lb=79 ok=3 fail=0 stall=0 tag=preset s=-good
net=wifi rate=0% test=0/1 real=0/0 stall=0 avg=0 best=0 last=0 used=0m first=2026-11-01 seen=2026-12-01 v=out tag=excluded s=-bad
net=mobile ok=2 fail=0 stall=0 rate=100% tag=excluded s=-bad
"""


def tmp(text, suffix=".txt"):
    f = tempfile.NamedTemporaryFile("w", suffix=suffix, delete=False, encoding="utf-8")
    f.write(text); f.close()
    return f.name


class CutTest(unittest.TestCase):
    def test_parses_both_report_formats_and_ignores_digest_lines(self):
        rows = sc.parse(LONG2)
        self.assertEqual(3, len(rows))
        self.assertEqual({"-good", "-bad"}, {r["s"] for r in rows})
        self.assertEqual(2, sc.parse(LONG1.replace("-lucky", "-bad"))[1]["tests_ok"] + 2)

    def test_parses_the_simple_record_of_patch_88(self):
        rows = sc.parse("net=wifi ok=3 fail=2 s=-d1 -s1+s\n#summary strategies=1 ok=3 fail=2\nnet=mobile ok=0 fail=4 s=-f-1")
        self.assertEqual([(r["net"], r["tests_ok"], r["tests"], r["s"]) for r in rows], [("wifi", 3, 5, "-d1 -s1+s"), ("mobile", 0, 4, "-f-1")])

    def test_wilson_matches_the_apps_numbers(self):
        self.assertAlmostEqual(0.788, sc.wilson_lower(10, 10), places=2)
        self.assertAlmostEqual(0.527, sc.wilson_lower(3, 3), places=2)
        self.assertEqual(0.0, sc.wilson_lower(0, 0))

    def test_merge_sums_reports_per_class_and_line(self):
        t = sc.merge([tmp(LONG1), tmp(LONG2)])
        g = t[("wifi", "-good")]
        self.assertEqual((11, 11, 2), (g.tests, g.tests_ok, g.reports))

    def test_best_and_worst_cut(self):
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            sc.main([tmp(LONG1), "--router", "/nonexistent"])
        text = out.getvalue()
        self.assertIn("-good", text.split("== worst")[0])
        self.assertIn("-bad", text.split("== worst")[1])
        self.assertNotIn("-lucky", text.split("== worst")[1])

    def test_a_docx_is_read(self):
        path = tempfile.mktemp(suffix=".docx")
        body = "".join("<w:p><w:r><w:t>%s</w:t></w:r></w:p>" % l.replace("&", "&amp;") for l in LONG1.splitlines())
        with zipfile.ZipFile(path, "w") as z:
            z.writestr("word/document.xml", "<w:document><w:body>%s</w:body></w:document>" % body)
        self.assertEqual(3, len(sc.parse(sc.text_of(path))))

    def test_conflicts_with_the_current_lists(self):
        router = tmp('internal object StrategyPriority {\n  val A = listOf("-good", "-bad")\n}\ninternal object StrategyDenylist {\n  val L = listOf("-lucky")\n}\n', ".kt")
        preset, denied = sc.current_lists(router)
        self.assertEqual((["-good", "-bad"], ["-lucky"]), (preset, denied))
        found = sc.conflicts(sc.merge([tmp(LONG1)]), preset, denied)
        self.assertEqual({"preset line never worked", "excluded line worked"}, {k for k, _, _ in found})

    def test_kotlin_output_escapes_dollar(self):
        self.assertIn('\\$', sc.kotlin_list("X", ["-a $b"]))


if __name__ == "__main__":
    unittest.main()
