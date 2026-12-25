"""Continuous behaviour inputs, computed from the validated input and profile of the rule engine.

The shadow worker builds the same two objects for a live request, so training and serving can not
use different definitions. No label, scenario or later request is available here.
"""
from datetime import timedelta
from math import log, nan

from ..rules import RULES
from ..rules.common import Context
from ..schemas import KST

TX = [k for k in RULES if k.startswith("TX")]
GROUPS = {
    "amount": ["amount_to_median_log", "amount_share_below", "amount_robust_z", "amount_to_max_log"],
    "time": ["hour_share", "hour_surprise"],
    "frequency": ["count_24h", "count_24h_to_usual_log", "gap_to_usual_log"],
    "recipient": ["pair_count_log", "amount_to_pair_log", "recipients_log"],
    "daily_total": ["day_total_to_max_log", "day_total_to_amount_log"],
    "change": ["recent_amount_change_log", "recent_rate_change_log"],
    "confidence": ["history_log", "observed_days", "same_kind_log", "profile_confidence"],
}
BEHAVIOUR = sum(GROUPS.values(), [])
RULE_INPUTS = [f"rule_{k}" for k in TX] + ["rule_causes"]
PRIOR = 10  # requests of evidence at which a personal value counts half


def ratio_log(a, b):
    return log(a / b) if a and b else nan


def behaviour(inputs, profile):
    current, support = inputs.current, profile["support"]
    past = [e.transaction for e in inputs.windows["history"].events] if support else []
    same, place, pair, out = (profile.get(k) for k in ("same_kind", "current_position", "current_pair", "outflow"))
    cadence = profile.get("cadence") or {}
    day = sum(tx.at >= current.at - timedelta(days=1) for tx in past)
    hours, now = profile.get("hour_counts_kst") or [0] * 24, current.at.astimezone(KST).hour
    near = sum(hours[(now + i) % 24] for i in (-1, 0, 1))
    # Pulled towards an even spread while there is little history, so a new customer never looks extreme.
    share = (near + PRIOR * 3 / 24) / (support + PRIOR)
    return {
        "amount_to_median_log": ratio_log(current.amount, same["median"]) if same else nan,
        "amount_share_below": place["share_at_or_below"] if place else nan,
        "amount_robust_z": max(-20, min(50, place["robust_z"])) if place and place["robust_z"] is not None else nan,
        "amount_to_max_log": ratio_log(current.amount, same["max"]) if same else nan,
        "hour_share": share, "hour_surprise": -log((hours[now] + PRIOR / 24) / (support + PRIOR)),
        "count_24h": day,
        "count_24h_to_usual_log": log((day + 1) / (profile["transactions_per_day"] + 1)) if support else nan,
        "gap_to_usual_log": ratio_log(cadence.get("since_last_s"), cadence.get("median_gap_s")),
        "pair_count_log": log(1 + pair["count"]) if pair else nan,
        "amount_to_pair_log": ratio_log(current.amount, pair["amount"]["median"]) if pair and pair["amount"] else nan,
        "recipients_log": log(1 + profile.get("recipients", 0)),
        "day_total_to_max_log": ratio_log(out["last_24h_with_current"], out["prior_daily_max"]) if out else nan,
        "day_total_to_amount_log": ratio_log(out["last_24h_with_current"], current.amount) if out else nan,
        "recent_amount_change_log": ratio_log(profile["recent"]["median"], profile["older"]["median"])
        if profile.get("recent") and profile.get("older") else nan,
        "recent_rate_change_log": ratio_log(profile.get("recent_daily_rate"), profile.get("older_daily_rate")),
        "history_log": log(1 + support), "observed_days": profile.get("observed_days", 0),
        "same_kind_log": log(1 + profile.get("same_kind_count", 0)),
        "profile_confidence": support / (support + PRIOR),
    }


def rule_results(inputs, profile, config):
    """1 signal, 0 checked without signal, -1 could not be checked."""
    context = Context(inputs, profile)
    return {k: {"FAIL": 1, "PASS": 0}.get(RULES[k].check(context, **config["rules"][k]["params"]).status.value, -1)
            for k in TX}
