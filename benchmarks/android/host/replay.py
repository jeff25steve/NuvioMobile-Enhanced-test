"""Analyze local work counters. No installation, Android verdict or CI gate."""
import csv
import math
import sys
from pathlib import Path
from statistics import median

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from decision import decide

CASES = ("mix", "same", "rollback", "save", "restore", "legacy", "continue", "posters",
         "streams", "cached", "calendar", "allChanged", "resume", "ingest")
METRICS = ("CpuNs", "Bytes")


def analyze(rows):
    results = {}
    for case in CASES:
        group = [r for r in rows if r["case"] == case]
        if [int(r["pair"]) for r in group] != list(range(1, 25)) or len({r["checksum"] for r in group}) != 1:
            raise ValueError(f"{case}: require all 24 pairs with stable results")
        def metrics(row, arm):
            return {key: math.log(int(row[arm + key])) for key in METRICS}

        pairs = [(r["order"], metrics(r, "a"), metrics(r, "b")) for r in group]
        decision = decide(pairs, {key: math.log(1.05) for key in METRICS}, set(METRICS))
        summary = []
        for key in METRICS:
            a, b = [median(int(r[arm + key]) for r in group) for arm in "ab"]
            delta = math.expm1(decision["metrics"][key]["medianDelta"])
            summary.append(f"{a:9.0f} {b:9.0f} {delta:+7.1%}")
        results[case] = (*summary, decision["status"])
    if len(rows) != len(CASES) * 24:
        raise ValueError("unexpected rows")
    return results


if __name__ == "__main__":
    with open(sys.argv[1], newline="") as stream:
        report = analyze(list(csv.DictReader(stream)))
    print("case              A ns      B ns   change    A bytes   B bytes   change   joint")
    for name, (cpu, alloc, status) in report.items():
        print(f"{name:12} {cpu}  {alloc}   {status}")
