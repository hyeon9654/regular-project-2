"""Research classification of one checked request. Never approves, holds or blocks anything."""
import json
from pathlib import Path

POLICY = Path(__file__).with_name("research_policy.json")


def load_policy(path=POLICY):
    policy = json.loads(Path(path).read_text(encoding="utf-8"))
    if policy["stage"] != "research" or policy["min_causes"] < 2:
        raise ValueError("invalid research policy")
    return policy


def fired_rules(report, candidates=()):
    """Signals of an engine report. A candidate rule counts only when it is named."""
    extra = (report["candidates"] or {"rules": []})["rules"]
    return {r["rule_id"] for r in report["rules"] if r["signal"]} | {
        r["rule_id"] for r in extra if r["signal"] and r["rule_id"] in candidates}


def classify(fired, v2_alert, policy):
    """fired: rule ids with a signal. Several rules with one cause count once."""
    causes = sorted({policy["causes"][rule] for rule in fired})
    if v2_alert:
        tier = "V2_ALERT"  # the existing result, passed through unchanged
    elif len(causes) >= policy["min_causes"]:
        tier = "CRITICAL_CANDIDATE"
    elif fired & set(policy["review_rules"]):
        tier = "REVIEW"
    elif fired:
        tier = "REFERENCE"
    else:
        tier = "NONE"
    return {"tier": tier, "causes": causes, "newPeer": "RAISED" if "TX06" in fired and len(causes) > 1
            else "REFERENCE" if "TX06" in fired else None}
