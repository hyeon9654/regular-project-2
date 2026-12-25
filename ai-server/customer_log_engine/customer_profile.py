"""Customer-scoped, aggregate-only summaries. No account or counterparty keys leave this module."""
from datetime import timedelta
from math import ceil
from statistics import median, fmean, pstdev

from .schemas import Inputs, KST


def quantile(ordered, q):
    place = (len(ordered) - 1) * q
    low = int(place)
    high = min(low + 1, len(ordered) - 1)
    return ordered[low] + (ordered[high] - ordered[low]) * (place - low)


def describe(values):
    if not values:
        return None
    ordered = sorted(values)
    midpoint = median(values)
    return {"mean": fmean(values), "median": midpoint, "stddev": pstdev(values),
            "mad": median(abs(x - midpoint) for x in values),
            "min": ordered[0], "p25": quantile(ordered, 0.25), "p75": quantile(ordered, 0.75),
            "p90": quantile(ordered, 0.9), "max": ordered[-1]}


def position(amount, values):
    """Where the request lies among the customer's own past amounts. Not a probability of fraud."""
    if not values:
        return None
    centre = median(values)
    spread = median(abs(x - centre) for x in values)
    return {"share_at_or_below": sum(x <= amount for x in values) / len(values),
            "to_median": amount / centre, "to_max": amount / max(values),
            # Undefined when the usual amounts barely vary. Do not report it as zero or infinite.
            "robust_z": (amount - centre) / (1.4826 * spread) if spread else None}


def outflow(current, transactions):
    """Totals over 24 hour blocks counted back from the request, so no block looks ahead."""
    if current.request_type == "입금":
        return None
    blocks = {}
    for tx in transactions:
        if tx.request_type != "입금":
            # An event exactly 24 hours old belongs to the last block, like every other window.
            age = (current.at - tx.at) / timedelta(days=1)
            block = max(0, ceil(age) - 1)
            blocks[block] = blocks.get(block, 0) + tx.amount
    recent = blocks.pop(0, 0)
    return {"last_24h_with_current": recent + current.amount, "prior_daily_max": max(blocks.values(), default=None),
            "prior_active_days": len(blocks)}


def cadence(current, transactions):
    if not transactions:
        return None
    times = [tx.at for tx in transactions]
    gaps = [(b - a).total_seconds() for a, b in zip(times, times[1:])]
    return {"since_last_s": (current.at - times[-1]).total_seconds(), "median_gap_s": median(gaps) if gaps else None}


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
        "current_position": position(cur.amount, same), "outflow": outflow(cur, transactions),
        "cadence": cadence(cur, transactions),
        "accounts": {"used": len({x.account_id for x in transactions}),
                     "current_count": sum(x.account_id == cur.account_id for x in transactions)},
    }
