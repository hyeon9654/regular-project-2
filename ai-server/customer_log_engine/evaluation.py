"""Offline, aggregate-only evaluation of paired predictions. No labels enter RuleEngine."""
from collections import Counter, defaultdict
from fractions import Fraction
import math


def _ratio(num, den):
    return num / den if den else None


def _metrics(rows, name, target):
    positives = sorted((r[name] for r in rows if r["y"]), reverse=True)
    npos = len(positives)
    cutoff = positives[math.ceil(target * npos) - 1]
    tp = sum(r[name] >= cutoff and r["y"] == 1 for r in rows)
    fp = sum(r[name] >= cutoff and r["y"] == 0 for r in rows)
    fn, tn = npos - tp, len(rows) - npos - fp
    return {"threshold": cutoff, "recall": tp / npos, "precision": _ratio(tp, tp + fp),
            "fpr": fp / (fp + tn), "f1": _ratio(2 * tp, 2 * tp + fp + fn),
            "tp": tp, "fp": fp, "tn": tn, "fn": fn}


def evaluate(pairs, target_recall=0.90):
    """One approved paired population. Require known labels and both externally produced scores.

    Never synthesize a combination. A tie that changes recall precludes an equal-recall claim.
    """
    target = Fraction(str(target_recall))
    if not 0 < target <= 1:
        raise ValueError("invalid recall")
    rows = list(pairs)
    seen = set()
    counts = defaultdict(Counter)
    by_type = defaultdict(Counter)
    elapsed = 0
    for row in rows:
        key = row.get("id")
        if not isinstance(key, str) or not key or key in seen:
            raise ValueError("paired population requires unique keys")
        seen.add(key)
        if type(row.get("y")) is not int or row["y"] not in (0, 1):
            raise ValueError("confirmed binary labels required")
        for name in ("ml", "candidate"):
            x = row.get(name)
            if type(x) not in (int, float) or not 0 <= x <= 1 or not math.isfinite(x):
                raise ValueError("missing or invalid paired prediction")
        report = row["engine"]
        if report["validation"]["status"] != "PASS" or any(r["status"] == "ERROR" for r in report["rules"]):
            raise ValueError("unresolved validation or rule error")
        state = report["profile"]["state"]
        group = by_type[state]
        group["n"] += 1
        group["any_signal"] += bool(report["signals"])
        group["known_positive"] += row["y"]
        elapsed += report["elapsed_ns"]
        for r in report["rules"]:
            c = counts[r["rule_id"]]
            c["evaluated"] += r["status"] in ("PASS", "FAIL")
            c["hits"] += r["signal"]
            c["normal_hits"] += r["signal"] and row["y"] == 0
            group[r["status"]] += 1
    if len({r["y"] for r in rows}) != 2:
        raise ValueError("both classes required")
    ml = _metrics(rows, "ml", target)
    candidate = _metrics(rows, "candidate", target)
    equal = ml["tp"] == candidate["tp"]
    return {"n": len(rows), "target": float(target), "ml": ml, "candidate": candidate,
            "same_recall": equal, "fp_reduction": ml["fp"] - candidate["fp"] if equal else None,
            "per_rule": dict(counts), "per_profile": dict(by_type), "engine_elapsed_ns": elapsed}
