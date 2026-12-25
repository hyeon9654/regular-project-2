"""Offline comparison of warning policies on one labelled population. Labels never enter the engine.

Rules have no score to tune, so operating points differ between arms. Compare recall and false
positive rate together. A result on synthetic data is not evidence about real customers.
"""
from collections import Counter, defaultdict
from random import Random

from .combination import PATTERNS

ENGINE_ARMS = {
    "ENGINE_ANY": lambda c: c["groups"] >= 1,
    "ENGINE_TWO_GROUPS": lambda c: c["groups"] >= 2,
    "ENGINE_MATERIAL": lambda c: c["material_groups"] >= 1,
    "ENGINE_MULTIPLE": lambda c: c["material_groups"] >= 2,
}


def _ratio(a, b):
    return a / b if b else None


def metrics(c):
    tp, fp, fn, tn = (c[k] for k in ("tp", "fp", "fn", "tn"))
    return {"tp": tp, "fp": fp, "fn": fn, "tn": tn, "recall": _ratio(tp, tp + fn), "fpr": _ratio(fp, fp + tn),
            "precision": _ratio(tp, tp + fp), "f1": _ratio(2 * tp, 2 * tp + fp + fn)}


def _cell(y, flag):
    return ("tp" if flag else "fn") if y else ("fp" if flag else "tn")


def _bootstrap(counts, arms, baseline, repeats, seed):
    """Resample whole customers, because requests of one customer are not independent."""
    rng, customers = Random(seed), sorted(counts)
    draws = defaultdict(list)
    for _ in range(repeats):
        total = {arm: Counter() for arm in arms}
        for customer in rng.choices(customers, k=len(customers)):
            for arm in arms:
                total[arm].update(counts[customer][arm])
        base = metrics(total[baseline]) if baseline else None
        for arm in arms:
            m = metrics(total[arm])
            for name in ("recall", "fpr"):
                if m[name] is not None:
                    draws[arm, name].append(m[name])
                    if base and arm != baseline:
                        draws[arm, name + "_minus_baseline"].append(m[name] - base[name])
    result = defaultdict(dict)
    for (arm, name), values in draws.items():
        values.sort()
        result[arm][name] = [values[int(0.025 * (len(values) - 1))], values[int(0.975 * (len(values) - 1))]]
    return result


def compare(rows, *, repeats=0, seed=0):
    """rows: id, customer, y (0/1), report, optional v2 (bool, all rows or none) and segments (list)."""
    rows = list(rows)
    if len({r["id"] for r in rows}) != len(rows):
        raise ValueError("duplicate id")
    if {r["y"] for r in rows} != {0, 1} or any(type(r["y"]) is not int for r in rows):
        raise ValueError("confirmed labels of both classes required")
    with_v2 = {type(r.get("v2")) for r in rows}
    if with_v2 not in ({bool}, {type(None)}):
        raise ValueError("v2 must be a flag on every row or on none")
    v2 = with_v2 == {bool}
    arms = [*(["V2", "V2_OR_MULTIPLE"] if v2 else []), *ENGINE_ARMS]
    segments = defaultdict(lambda: {arm: Counter() for arm in arms})
    customers = defaultdict(lambda: {arm: Counter() for arm in arms})
    rules, patterns, states = defaultdict(Counter), defaultdict(Counter), Counter()
    for r in rows:
        report = r["report"]
        if report["validation"]["status"] != "PASS" or any(x["status"] == "ERROR" for x in report["rules"]):
            # Dropping failures quietly would flatter every arm.
            raise ValueError("unresolved validation or rule error")
        flags = {name: test(report["combination"]) for name, test in ENGINE_ARMS.items()}
        if v2:
            flags.update(V2=r["v2"], V2_OR_MULTIPLE=r["v2"] or flags["ENGINE_MULTIPLE"])
        state = report["profile"]["state"]
        states[state] += 1
        for segment in ("ALL", "PROFILE_" + state, *r.get("segments", ())):
            for arm in arms:
                segments[segment][arm][_cell(r["y"], flags[arm])] += 1
        for arm in arms:
            customers[r["customer"]][arm][_cell(r["y"], flags[arm])] += 1
        for name, _ in PATTERNS:
            patterns[name][_cell(r["y"], name in report["combination"]["patterns"])] += 1
        extra = (report["candidates"] or {"rules": []})["rules"]
        for x in (*report["rules"], *extra):
            rules[x["rule_id"]][_cell(r["y"], x["signal"]) if x["data_available"] else "undetermined"] += 1
    return {
        "n": len(rows), "customers": len(customers), "positives": sum(r["y"] for r in rows),
        "states": dict(states), "segments": {s: {a: metrics(c) for a, c in x.items()} for s, x in segments.items()},
        "rules": {k: {**metrics(c), "undetermined": c["undetermined"]} for k, c in rules.items()},
        "patterns": {k: metrics(c) for k, c in patterns.items()},
        "interval_95": dict(_bootstrap(customers, arms, "V2" if v2 else None, repeats, seed)) if repeats else None,
    }
