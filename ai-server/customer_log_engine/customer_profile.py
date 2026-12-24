"""Customer-scoped, aggregate-only summaries. No account or counterparty keys leave this module."""
from datetime import timedelta
from statistics import median, fmean, pstdev

from .schemas import Inputs, KST


def describe(values):
    if not values:
        return None
    midpoint = median(values)
    return {"mean": fmean(values), "median": midpoint, "stddev": pstdev(values),
            "mad": median(abs(x - midpoint) for x in values)}


def build_profile(data: Inputs, settings: dict) -> dict:
    hist = data.windows.get("history")
    if not hist:
        return {"state": "NOT_AVAILABLE", "support": None}
    cur = data.current
    observed = (hist.as_of - hist.since).total_seconds() / 86400
    transactions = [e.transaction for e in hist.events]
    n = len(transactions)
    ready = (hist.complete and observed >= settings["profile_days"]
             and n >= settings["min_history"])
    # Zero events cannot distinguish a new account from a quiet existing one.
    state = ("ESTABLISHED" if ready else "INCOMPLETE" if not hist.complete else
             "NO_HISTORY" if not n else "SPARSE")
    short = settings["recent_days"]
    left = cur.at - timedelta(days=short)
    old = [x.amount for x in transactions if x.at < left]
    new = [x.amount for x in transactions if x.at >= left]
    hours = [0] * 24
    for tx in transactions:
        hours[tx.at.astimezone(KST).hour] += 1
    transfers = [x for x in transactions if x.request_type == "이체"]
    pair = None
    if cur.recipient_key is not None:
        matched = [x.amount for x in transfers if x.recipient_key == cur.recipient_key]
        pair = {"count": len(matched), "amount": describe(matched)}
    same = [x.amount for x in transactions if x.request_type == cur.request_type]
    return {
        "state": state, "support": n, "observed_days": observed, "amount": describe(
            [x.amount for x in transactions]),
        "same_kind": describe(same), "same_kind_count": len(same),
        "transactions_per_day": n / observed, "hour_counts_kst": hours,
        "recipients": len({x.recipient_key for x in transfers}), "current_pair": pair,
        "older": describe(old), "older_count": len(old), "recent": describe(new),
        "recent_count": len(new), "recent_days": short,
        "recent_daily_rate": len(new) / short if observed >= short else None,
        "older_daily_rate": len(old) / (observed - short) if observed > short else None,
    }
