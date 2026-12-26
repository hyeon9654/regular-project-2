"""Shadow-only triage. The V2 score and isAnomaly remain authoritative."""
import json
from pathlib import Path

from customer_log_engine.schemas import Level


def policy():
    cfg = json.loads(Path(__file__).with_name("experimental_policy.json").read_text(encoding="utf8"))
    thresholds = cfg["tx10_won"]
    levels = ["MEDIUM", "HIGH", "CRITICAL"]
    amounts = [thresholds[k] for k in levels]
    if (cfg["stage"] != "experimental" or set(thresholds) != set(levels)
            or any(type(v) is not int or not 0 < v < 10**18 for v in amounts)
            or amounts != sorted(set(amounts)) or type(cfg["critical_min_groups"]) is not int
            or cfg["critical_min_groups"] < 2):
        raise ValueError("invalid shadow policy")
    return cfg


def decide(cfg, prediction, amount, report, missing):
    """Output an allow-listed projection only, without customer or transaction identifiers."""
    triggered = prediction["isAnomaly"]
    if triggered != (prediction["riskScore"] >= prediction["threshold"]):
        raise ValueError("inconsistent V2 outcome")
    status = missing
    support = None
    profile = "NOT_AVAILABLE"
    states, grouped, sources = {}, {}, []
    if report is not None:
        status = report["validation"]["status"]
        if status == "PASS":
            profile = report["profile"]["state"]
            support = report["profile"]["support"]
            sources = sorted(report["sources"])
            states = {r["rule_id"]: r["status"] for r in report["rules"]}
            grouped = {g["group"]: dict(g, rules=list(g["rules"])) for g in report["signals"]}
            if "ERROR" in states.values():
                status = "ERROR"
            elif profile != "ESTABLISHED":
                status = "UNKNOWN"
        elif status == "FAIL":
            status = "INVALID"
    # Max observed customer signal severity, ordinal 0..4, never an estimated probability.
    personal = max((list(Level).index(g["level"]) for g in grouped.values()),
                   default=0 if status == "PASS" else None)
    personal_ids = sorted(rule for g in grouped.values() for rule in g["rules"])
    personal_count = len(grouped)
    # Amount is the validated V2 request amount, not a value taken from an optional log.
    amount_level = max((level for level, n in cfg["tx10_won"].items() if amount >= n),
                       key=list(Level).index, default=None)
    states["TX10"] = "FAIL" if amount_level else "PASS"
    if amount_level:
        g = grouped.setdefault("amount", {"group": "amount", "level": "INFO", "rules": []})
        g["level"] = max(g["level"], amount_level, key=list(Level).index)
        g["rules"].append("TX10")

    strong = sum(x["level"] in ("MEDIUM", "HIGH", "CRITICAL") for x in grouped.values())
    if triggered:
        level, reason = "CRITICAL", "V2_POSITIVE"
    elif status == "PASS" and strong >= cfg["critical_min_groups"]:
        level, reason = "CRITICAL", "MULTIPLE_GROUPS"
    elif grouped:
        level, reason = "WARNING", "RULE_REVIEW"
    elif status != "PASS":
        level, reason = None, "INSUFFICIENT_EVIDENCE"
    else:
        level, reason = "NORMAL", "NO_OBSERVED_SIGNAL"
    return {
        "policy": cfg["name"], "mode": "shadow", "level": level, "reason": reason,
        "personalRiskIndex": personal, "personalRules": personal_ids,
        "personalGroupCount": personal_count, "absoluteAmountLevel": amount_level,
        "validation": report["validation"]["status"] if report else missing,
        "evidenceStatus": status, "profile": profile, "scope": "observed_sources_only",
        "historyCount": support, "sources": sources, "ruleStatus": states,
        "groups": list(grouped.values()),
        "disagreement": (bool(personal_ids) != triggered) if status == "PASS" else None,
        "review": level != "NORMAL" or status != "PASS",
    }
