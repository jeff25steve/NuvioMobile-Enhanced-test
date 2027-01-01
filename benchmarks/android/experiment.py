"""Reproducible falsification experiments. Never writes Android evidence."""
from collections import Counter
import csv
from math import isfinite, log
from random import Random
from statistics import median
import sys

from decision import BUDGET, LOOKS, decide


def stop(rows, *policy, symmetric=False):
    for n in LOOKS:
        result = decide(rows[:n], *policy)
        if symmetric and result["status"] == "continue" and not result["unresolved"]:
            result["status"] = "improvement" if result["gains"] else "within_bounds"
        if result["status"] != "continue":
            return result


def compare(rng, effect, slope, sigma, shift=0, step=0, stall=-1):
    """Common time series for all schedules. Compare 48 launches at most."""
    background = [slope * i + (step if i >= 24 else 0) + rng.gauss(0, sigma)
                  for i in range(48)]
    pairs = []
    for i in range(24):
        order = rng.choice(("AB", "BA"))
        a = dict.fromkeys(BUDGET, 0)
        b = a.copy()
        a["fullMs"] = background[2 * i + order.index("A")]
        b["fullMs"] = background[2 * i + order.index("B")] + effect
        b["scrollMs"] = shift + (600 if i == stall else 0)
        pairs.append((order, a, b))
    grouped = median(background[24:]) - median(background[:24]) + effect
    # ABBA/BAAB cancels an additive linear trend over four equal time slots.
    blocks = [rng.choice((-1, 1)) * (b + c - a - d) / 2 + effect
              for a, b, c, d in zip(*[iter(background)] * 4)]
    paired = [b["fullMs"] - a["fullMs"] for _, a, b in pairs]
    return (grouped, median(blocks), median(paired)), stop(pairs), decide(pairs), stop(pairs, symmetric=True)


def simulations(count=200):
    rng = Random(819)
    for name, args in (
        ("quiet A/A", (0, 0, 8)), ("linear A/A", (0, 4, 8)),
        ("step A/A", (0, 0, 8, 0, 150)), ("noisy A/A", (0, 0, 50)),
        ("slow", (80, -4, 8)), ("gain", (-80, 4, 8)),
        ("marginal", (60, 0, 12)), ("shift", (-100, 0, 8, 180)),
        ("stall", (-100, 0, 8, 0, 0, 4)),
        ("late stall", (-100, 0, 8, 0, 0, 19)),
    ):
        errors = [[], [], []]
        counts, fixed, symmetric = Counter(), Counter(), Counter()
        launches = 0
        for _ in range(count):
            estimates, adaptive, full, early = compare(rng, *args)
            for column, estimate in zip(errors, estimates):
                column.append(abs(estimate - args[0]))
            counts[adaptive["status"]] += 1
            fixed[full["status"]] += 1
            symmetric[early["status"]] += 1
            launches += 2 * adaptive["pairs"]
        print(name, "median absolute errors grouped/ABBA/pairs",
              *(round(median(column), 2) for column in errors),
              "adaptive", dict(counts), "launches", round(launches / count, 2), "fixed", dict(fixed), "symmetric", dict(symmetric))


def host(path):
    # A separate one-endpoint CPU protocol. Symmetric ratio margin, no phone inference.
    labels = ("aa", "regression", "improvement")
    expected_rows = len(labels) * LOOKS[-1]
    with open(path, newline="", encoding="utf-8") as stream:
        reader = csv.DictReader(stream)
        if reader.fieldnames != ["experiment", "order", "a_ms", "b_ms"]:
            raise ValueError("unexpected CPU fixture columns")
        samples = []
        for row in reader:
            if len(samples) >= expected_rows or row["experiment"] not in labels or row["order"] not in ("AB", "BA") or None in row:
                raise ValueError("unexpected CPU fixture observation")
            try:
                values = tuple(float(row[k]) for k in ("a_ms", "b_ms"))
            except (TypeError, ValueError, OverflowError) as error:
                raise ValueError("invalid CPU timing") from error
            if not all(isfinite(value) and value > 0 for value in values):
                raise ValueError("invalid CPU timing")
            samples.append(row)
        if len(samples) != expected_rows:
            raise ValueError("expected 24 pairs per intervention")
    results = {}
    for label in ("aa", "regression", "improvement"):
        rows = [(s["order"], {"logCpu": log(float(s["a_ms"]))}, {"logCpu": log(float(s["b_ms"]))})
                for s in samples if s["experiment"] == label]
        if len(rows) != LOOKS[-1]:
            raise ValueError("expected 24 pairs per intervention")
        results[label] = stop(rows, {"logCpu": log(1.05)}, {"logCpu"})
    return results


if __name__ == "__main__":
    if len(sys.argv) == 1:
        simulations()
    else:
        for path in sys.argv[1:]:
            for label, result in host(path).items():
                print(path, label, result["status"], result["pairs"], result["metrics"]["logCpu"])
