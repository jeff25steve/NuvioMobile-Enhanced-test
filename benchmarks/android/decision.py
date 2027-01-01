"""One independent observation per randomized install pair. Higher is worse."""
from functools import lru_cache
from math import comb
from sys import float_info
from statistics import median

# Predeclared engineering tolerances, in the units of the keys. Never fit to a run.
BUDGET = {
    "initialMs": 32, "fullMs": 50, "readyMs": 100, "scrollMs": 100, "journeyMs": 120,
    "maxOverrunMs": 16, "frameCpuMs": 100, "rssAnonKb": 8192, "rssFileKb": 8192,
    "artMs": 25, "missedFrames": 4,
}
PRIMARY = {"fullMs", "readyMs", "journeyMs"}
# Allocate 50/1000 family error across three looks. Discrete binomial tails
# at 11, 18 and 24 pairs permit respectively 0, 2 and 4 contrary signs.
SPENDING = {11: 12, 18: 18, 24: 20}
LOOKS = tuple(SPENDING)
# Keep input, two-arm subtraction, even median addition and the four-margin
# veto arithmetically finite even for hostile JSON integers/floats.
MAX_SAFE_MAGNITUDE = float_info.max / 4


def valid_number(value):
    return type(value) in (float, int) and -MAX_SAFE_MAGNITUDE <= value <= MAX_SAFE_MAGNITUDE


@lru_cache(None)
def rank(n, endpoints=len(BUDGET)):
    """Largest inclusive binomial tail fitting 5% split over endpoints, looks and sides."""
    if n not in LOOKS:
        raise ValueError("unscheduled analysis")
    tail = 0
    for i in range(n):
        tail += comb(n, i)
        if tail * 1000 * 2 * endpoints > SPENDING[n] * 2**n:
            return i - 1


def interval(values, endpoints=len(BUDGET)):
    ordered = sorted(values)
    k = rank(len(ordered), endpoints)
    if k < 0:
        raise ValueError("insufficient pairs for the family error budget")
    return ordered[k], ordered[-1 - k]


def decide(pairs, budgets=BUDGET, primary=PRIMARY):
    """Simultaneous sign intervals for median paired differences, including ties."""
    if (not isinstance(budgets, dict) or not budgets
            or not all(isinstance(key, str) and key and valid_number(limit) and limit > 0
                       for key, limit in budgets.items())
            or not isinstance(primary, (set, frozenset)) or not primary or not primary <= budgets.keys()):
        raise ValueError("invalid decision protocol")
    if not isinstance(pairs, (list, tuple)) or not 0 < len(pairs) <= LOOKS[-1]:
        raise ValueError("invalid experiment length")
    n = len(pairs)
    for pair in pairs:
        if not isinstance(pair, (list, tuple)) or len(pair) != 3:
            raise ValueError("invalid pair")
        order, a, b = pair
        if order not in ("AB", "BA"):
            raise ValueError("invalid order")
        for arm in (a, b):
            if not isinstance(arm, dict) or arm.keys() != budgets.keys() or not all(
                valid_number(x) for x in arm.values()
            ):
                raise ValueError("incomplete or invalid observation")
    if n not in LOOKS:
        return {"pairs": n, "status": "continue"}

    metrics = {}
    harm, gains, unresolved = [], [], []
    # Once more than k observations contradict an interval endpoint,
    # even unanimous future pairs cannot recover it at any remaining look.
    k = max(rank(m, len(budgets)) for m in LOOKS if m >= n)
    possible_harm = False
    possible_clear = True
    for key, limit in budgets.items():
        delta = [b[key] - a[key] for _, a, b in pairs]
        low, high = interval(delta, len(budgets))
        by_order = {}
        for order in ("AB", "BA"):
            group = [d for d, (o, _, _) in zip(delta, pairs) if o == order]
            if len(group) >= 2:
                by_order[order] = median(group)
        worst = max(delta)
        possible_harm |= sum(d <= limit for d in delta) <= k
        possible_clear &= sum(d >= limit for d in delta) <= k and worst <= 4 * limit
        metrics[key] = {
            "limit": limit, "medianDelta": median(delta), "interval": [low, high],
            "medianByOrder": by_order, "worstDelta": worst, "worstPair": delta.index(worst) + 1,
        }
        # The order split and spike veto can only withhold evidence. Neither
        # can declare a regression from a single stall or from a small subgroup.
        if len(by_order) == 2 and low > limit and min(by_order.values()) > 0:
            harm.append(key)
        elif (len(by_order) < 2 or high >= limit or max(by_order.values()) >= limit
              or worst > 4 * limit):
            unresolved.append(key)
        elif high < -limit and max(by_order.values()) < 0:
            if key in primary:
                gains.append(key)
        elif low <= -limit:
            unresolved.append(key)

    futile = n < LOOKS[-1] and not possible_clear and not possible_harm
    if harm:
        status = "regression"
    elif n < LOOKS[-1] and not futile:
        # A favorable prefix cannot rule out a late stall. Only negative
        # decisions may stop before the full observation window.
        status = "continue"
    elif unresolved:
        status = "inconclusive"
    else:
        status = "improvement" if gains else "within_bounds"
    return {"pairs": n, "status": status, "futile": futile, "metrics": metrics,
            "regressions": harm, "gains": gains, "unresolved": unresolved}
