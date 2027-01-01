"""Small deterministic tests for both the detector and Android capture boundary."""
import json
import math
import tempfile
from pathlib import Path
import unittest

from decision import BUDGET, LOOKS, decide, interval


def pairs(n, **changes):
    rows = []
    for i in range(n):
        base = dict.fromkeys(BUDGET, 1000)
        candidate = {k: v + changes.get(k, 0) for k, v in base.items()}
        rows.append(("AB" if i % 2 else "BA", base, candidate))
    return rows


class Decisions(unittest.TestCase):
    def test_exact_family_budget(self):
        spending = 0
        for n in LOOKS:
            lo, hi = interval(range(n))
            self.assertEqual(lo, n - 1 - hi)
            spending += 2 * sum(math.comb(n, k) for k in range(lo + 1)) / 2**n
        self.assertLessEqual(spending * len(BUDGET), 0.05)
        self.assertEqual([interval(range(n))[0] for n in LOOKS], [0, 2, 4])

    def test_no_peeking_or_single_order_conclusion(self):
        self.assertEqual(decide(pairs(10, fullMs=90))["status"], "continue")
        single = [("AB", a, b) for _, a, b in pairs(24, fullMs=-90)]
        self.assertEqual(decide(single)["status"], "inconclusive")
        rows = pairs(24, fullMs=90)
        rows = [("AB" if i >= 3 else "BA", a, b) for i, (_, a, b) in enumerate(rows)]
        for row in rows[:3]:
            row[2]["fullMs"] -= 180
        self.assertEqual(decide(rows)["status"], "inconclusive")

    def test_noise_gains_and_losses(self):
        self.assertEqual(decide(pairs(24))["status"], "within_bounds")
        self.assertEqual(decide(pairs(24, fullMs=-90))["status"], "improvement")
        self.assertEqual(decide(pairs(24, fullMs=-90, initialMs=-80))["status"], "improvement")
        noisy = pairs(24)
        for i, (_, _, b) in enumerate(noisy):
            b["fullMs"] += 90 if i % 2 else -90
        self.assertEqual(decide(noisy)["status"], "inconclusive")
        for key in BUDGET:
            rows = pairs(11, **{key: BUDGET[key] + 1})
            self.assertEqual(decide(rows)["status"], "regression", key)
        self.assertNotEqual(decide(pairs(24, fullMs=BUDGET["fullMs"]))["status"], "regression")

    def test_shifted_work_and_rare_harm_cannot_earn_a_win(self):
        for key in ("scrollMs", "maxOverrunMs", "missedFrames", "rssAnonKb", "frameCpuMs", "artMs"):
            rows = pairs(11, fullMs=-100, **{key: BUDGET[key] * 2})
            self.assertEqual(decide(rows)["status"], "regression")
            rows = pairs(24, fullMs=-100)
            rows[3][2][key] += BUDGET[key] * 5
            verdict = decide(rows)
            self.assertEqual(verdict["status"], "inconclusive")
            self.assertEqual(verdict["metrics"][key]["worstPair"], 4)

    def test_late_stall_survives_early_favorable_looks(self):
        from experiment import stop
        rows = pairs(24, fullMs=-100)
        rows[19][2]["scrollMs"] += 600
        for n in LOOKS[:-1]:
            self.assertEqual(decide(rows[:n])["status"], "continue")
            self.assertEqual(decide(pairs(n))["status"], "continue")
        self.assertEqual(stop(rows)["status"], "inconclusive")

    def test_bound_on_remaining_evidence(self):
        # Even 13 further unanimous pairs could neither certify safety nor harm.
        rows = pairs(11)
        for i in range(5):
            rows[i][2]["fullMs"] += 75
        result = decide(rows)
        self.assertEqual(result["status"], "inconclusive")
        self.assertTrue(result["futile"])
        # An alternative finding is still reachable at 24.
        rows[4][2]["fullMs"] -= 75
        self.assertEqual(decide(rows)["status"], "continue")
        for i in range(7):
            rows[i][2]["initialMs"] += 100
        self.assertEqual(decide(rows)["status"], "continue")
        self.assertEqual(decide(rows + pairs(13, initialMs=100))["status"], "regression")

    def test_non_android_calibration_uses_same_stopping_rule(self):
        rows = [(order, {"cpu": 20}, {"cpu": 30}) for order, _, _ in pairs(11)]
        self.assertEqual(decide(rows, {"cpu": 1}, {"cpu"})["status"], "regression")

    def test_replay_measured_fft_controls(self):
        from experiment import host
        for size in (4096, 8192, 16384):
            results = host(Path(__file__).with_name("fixtures") / f"fft-{size}.csv")
            self.assertEqual(results["aa"]["status"], "inconclusive")
            self.assertEqual(results["regression"]["status"], "regression")
            self.assertEqual(results["improvement"]["status"],
                             "improvement" if size == 16384 else "inconclusive")

    def test_bad_values_and_missing_pairs(self):
        for value in (float("inf"), float("nan"), True, "1000"):
            rows = pairs(11)
            rows[6][1]["fullMs"] = value
            with self.assertRaises(ValueError):
                decide(rows)
        rows = pairs(11)
        del rows[-1][2]["rssAnonKb"]
        with self.assertRaises(ValueError):
            decide(rows)


    def test_invalid_decision_protocol_and_arithmetic_range(self):
        def rows(a, b, n=24):
            return [("AB" if i % 2 else "BA", {"x": a}, {"x": b}) for i in range(n)]

        invalid = (
            (rows(-1e308, 1e308, 11), {"x": 1}, {"x"}),
            (rows(0.0, 1e308), {"x": 1}, {"x"}),
            (rows(0, 0), {"x": -1}, {"x"}),
            (rows(10**400, 0, 1), {"x": 1}, {"x"}),
            (rows(0, 0), {"x": 1}, {"y"}),
            ([("AB", [], {"x": 1})], {"x": 1}, {"x"}),
            ([("AB", {"x": 0})], {"x": 1}, {"x"}),
            ([], {"x": 1}, {"x"}),
        )
        for index, (observations, budgets, primary) in enumerate(invalid):
            with self.subTest(case=index), self.assertRaises(ValueError):
                decide(observations, budgets, primary)

    def test_strict_margin_ties_and_full_window_at_every_look(self):
        prefixes = ("continue", "continue", "continue", "inconclusive", "regression")
        final = ("improvement", "inconclusive", "within_bounds", "inconclusive", "regression")
        for n in LOOKS:
            statuses = final if n == LOOKS[-1] else prefixes
            for delta, status in zip((-1.1, -1, 0, 1, 1.1), statuses):
                with self.subTest(pairs=n, delta=delta):
                    rows = [("AB" if i % 2 else "BA", {"x": 0}, {"x": delta}) for i in range(n)]
                    self.assertEqual(decide(rows, {"x": 1}, {"x"})["status"], status)
        # The single-spike veto is strictly greater than four margins.
        rows = pairs(24, fullMs=-100)
        rows[0][2]["scrollMs"] += 4 * BUDGET["scrollMs"]
        self.assertEqual(decide(rows)["status"], "improvement")
        rows[0][2]["scrollMs"] += 1
        self.assertEqual(decide(rows)["status"], "inconclusive")

    def test_fft_fixture_rejects_malformed_or_extra_observations(self):
        from io import StringIO
        from unittest.mock import patch
        from experiment import host

        fixture = (Path(__file__).with_name("fixtures") / "fft-4096.csv").read_text()
        malformed = (
            fixture + "junk,AB,1,1\n",
            fixture.replace("experiment,order,a_ms,b_ms", "experiment,order,a_ms,b_ms,duplicate", 1),
            fixture.replace("aa,BA", "aa,XX", 1),
            fixture.replace("39.817664", "NaN", 1),
            fixture.replace("39.817664", "0", 1),
            fixture.replace("aa,BA,39.817664,33.523395", "aa,BA,39.817664,33.523395,extra", 1),
        )
        for index, text in enumerate(malformed):
            with self.subTest(case=index), patch("experiment.open", return_value=StringIO(text), create=True):
                with self.assertRaises(ValueError):
                    host("fixture")


def report(token="t"):
    def metric(x):
        return dict(runs=[x], minimum=x, maximum=x, median=x, coefficientOfVariation=0)
    def frames(x):
        return dict(runs=[[x] * 40], P50=x, P90=x, P95=x, P99=x)
    metrics = {k: metric(v) for k, v in {
        "timeToInitialDisplayMs": 300, "timeToFullDisplayMs": 600,
        "artJitSumMs": 1, "artJitCount": 1, "artVerifyClassSumMs": 2, "artVerifyClassCount": 1,
        "memoryRssAnonMaxKb": 200000, "memoryRssFileMaxKb": 70000, "frameCount": 40,
    }.items()}
    return dict(
        context=dict(build=dict(brand="b", device="d", model="m", fingerprint="f",
                                version=dict(sdk=35)), payload=dict(turn=token)),
        benchmarks=[dict(
            name="coldHomeAndScroll", className="com.nuvio.android.baselineprofile.PairedHomeBenchmark",
            totalRunTimeNs=10000000000, repeatIterations=1, warmupIterations=0,
            thermalThrottleSleepSeconds=0, metrics=metrics,
            sampledMetrics=dict(frameOverrunMs=frames(-2), frameDurationCpuMs=frames(4)),
            profilerOutputs=[dict(type="PerfettoTrace", label="Trace Iteration 0",
                                  filename="home.perfetto-trace")])])


class Evidence(unittest.TestCase):
    def test_instrumentation_contract(self):
        source = (Path(__file__).resolve().parents[2] /
                  "baselineProfile/src/main/java/com/nuvio/android/baselineprofile/PairedHomeBenchmark.java").read_text()
        for token in ("BaselineProfileMode.Require", "StartupMode.COLD", "new ArtMetric()",
                      "TYPE_VIEW_SCROLLED", "getScrollY()", "nuvio_benchmark_catalog_row",
                      "new FrameTimingMetric()", "new StartupTimingMetric()", "MemoryUsageMetric.Mode.Max",
                      "StartupReadiness.awaitHomeAndFullyDrawn", "Direction.DOWN", "Direction.UP",
                      "NUVIO_JOURNEY", "androidx.benchmark.output.payload.turn"):
            self.assertIn(token, source)
        self.assertLess(source.index("awaitHomeAndFullyDrawn"), source.index("Direction.DOWN"))

    def test_single_trace_and_consistent_frame_data(self):
        from evidence import observation
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            (root / "home.perfetto-trace").write_bytes(b"trace")
            def read(data):
                (root / "report.json").write_text(json.dumps(data))
                return observation(root, "t", [800, 1400])
            sample = read(report())
            self.assertEqual(sample["metrics"], dict(
                initialMs=300, fullMs=600, readyMs=800, scrollMs=600, journeyMs=1400,
                maxOverrunMs=-2, missedFrames=0, frameCpuMs=160, rssAnonKb=200000, rssFileKb=70000, artMs=3))
            with self.assertRaises(ValueError):
                read(report("stale"))
            for mutate in (
                lambda b: b.update(repeatIterations=2),
                lambda b: b.update(thermalThrottleSleepSeconds=5),
                lambda b: b["metrics"].pop("memoryRssAnonMaxKb"),
                lambda b: b["sampledMetrics"]["frameOverrunMs"].update(P99=100),
                lambda b: b["sampledMetrics"]["frameOverrunMs"]["runs"][0].pop(),
                lambda b: b["profilerOutputs"][0].update(label="Trace Iteration 1"),
                lambda b: b.update(className="wrong"),
            ):
                data = report()
                mutate(data["benchmarks"][0])
                with self.assertRaises(ValueError):
                    read(data)
            (root / "home.perfetto-trace").write_bytes(b"")
            with self.assertRaises(ValueError):
                read(report())


if __name__ == "__main__":
    unittest.main()
