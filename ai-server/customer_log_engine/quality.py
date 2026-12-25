"""State what the checked data could not show. A quiet report is not evidence of normality."""
from collections import Counter

from .schemas import Status


def assess(parsed, profile, results, policy):
    """Warnings never change a rule. They qualify how far its result can be trusted."""
    t0 = parsed.current.at
    warnings = []
    for name, source in parsed.windows.items():
        def add(code, count=None):
            warnings.append({"source": name, "code": code, "count": count})
        if not source.complete:
            add("INCOMPLETE")
        if source.as_of < t0:
            # Events between as_of and the request are unseen, so a short burst can be missed.
            add("UNOBSERVED_TAIL")
        same = sum(e.at >= t0 or (e.processed_at is not None and e.processed_at >= t0) for e in source.events)
        if same:
            add("SAME_INSTANT_EXCLUDED", same)
    history = parsed.windows.get("history")
    if history:
        rows = Counter((e.transaction.account_id, e.transaction.request_type, e.transaction.amount,
                        e.transaction.recipient_key, e.at) for e in history.events)
        copies = sum(n - 1 for n in rows.values())
        if copies:
            warnings.append({"source": "history", "code": "POSSIBLE_DUPLICATE", "count": copies})
        if profile["observed_days"] < policy["profile_days"]:
            warnings.append({"source": "history", "code": "SHORT_OBSERVATION", "count": None})
    unresolved = {}
    for r in results:
        if r["status"] not in (Status.PASS, Status.FAIL):
            unresolved.setdefault(r["failure_reason"], []).append(r["rule_id"])
    return {"warnings": warnings, "checked": sum(r["data_available"] for r in results),
            "requested": len(results), "unresolved": unresolved}
