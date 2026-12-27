"""Describe which independent signals occur together. Adds no score, probability or level."""
from .schemas import Level

ACCESS = {"identity", "credential", "session", "device", "network"}
PAYMENT = {"amount", "velocity", "relationship", "clock"}
MATERIAL = (Level.MEDIUM, Level.HIGH, Level.CRITICAL)

PATTERNS = (
    ("NEW_PEER_AND_AMOUNT", lambda rules, groups: "TX06" in rules and "amount" in groups),
    ("NEW_PEER_AND_UNUSUAL_HOUR", lambda rules, groups: {"TX05", "TX06"} <= rules),
    ("VELOCITY_AND_AMOUNT", lambda rules, groups: {"velocity", "amount"} <= groups),
    ("ACCESS_AND_PAYMENT", lambda rules, groups: bool(groups & ACCESS and groups & PAYMENT)),
)


def combine(signals):
    """signals holds one entry per group, so related rules are never counted twice."""
    groups = {s["group"] for s in signals}
    rules = {rule for s in signals for rule in s["rules"]}
    order = list(Level)
    return {
        "groups": len(groups), "material_groups": sum(s["level"] in MATERIAL for s in signals),
        "highest_level": max((s["level"] for s in signals), key=order.index, default=None),
        "patterns": [name for name, match in PATTERNS if match(rules, groups)],
    }
