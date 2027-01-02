"""Replay committed measurements only. No timing gates on CI hosts."""
import csv
from pathlib import Path
import unittest

from host.replay import JOURNEY_CASES, analyze


class HostJourneyReplay(unittest.TestCase):
    def read(self, name):
        path = Path(__file__).parent / "host" / "journeys" / f"{name}.csv"
        with path.open(newline="") as stream:
            return list(csv.DictReader(stream))

    def test_equal_work_controls_and_role_reversal(self):
        for base in ("21f34a6a9", "e5a6e3f28"):
            for name, forward, reverse in (
                (base, "improvement", "regression"),
                (base + "-reversed", "regression", "improvement"),
            ):
                with self.subTest(name=name):
                    rows = self.read(name)
                    results = analyze(rows, JOURNEY_CASES)
                    self.assertEqual(results["mix"][-1], forward)
                    self.assertEqual(results["rollback"][-1], reverse)
                    self.assertEqual(results["same"][-1], "inconclusive")
                    for row in rows:
                        if row["case"] == "same":
                            self.assertEqual(row["aBytes"], row["bBytes"])

    def test_new_mode_cannot_hide_a_missing_pair_or_changed_output(self):
        rows = self.read("21f34a6a9")
        with self.assertRaises(ValueError):
            analyze(rows[:-1], JOURNEY_CASES)
        rows[0]["checksum"] = "changed"
        with self.assertRaises(ValueError):
            analyze(rows, JOURNEY_CASES)
