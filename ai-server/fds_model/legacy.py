"""Rebuild the legacy feature family using outcomes visible at scoring time."""
from collections import Counter
import heapq

import numpy as np
import pandas as pd

from fds_model.features import COMPLETED, DAY, DEPOSIT, HOUR, SECOND, TRANSFER, WITHDRAWAL

REJECTED = "\uac70\uc808"
LEGACY = [
    "night_flag", "avg_amount_3m", "count_3m", "completed_count_3m", "same_hour_count_3m",
    "recent_count_1h", "amount_ratio_3m", "same_recipient_count_7d", "same_recipient_amount_7d",
    "is_new_recipient", "last_deposit_amount", "deposit_to_transfer_time",
    "deposit_to_transfer_ratio", "rejected_count_1h", "unique_recipients_12h",
]


def visible_windows(queries, events, created, available, lower, keys, amounts):
    """Return the active count and aggregates keyed by type, hour or recipient."""
    events = iter(sorted(events, key=available.__getitem__))
    event = next(events, None)
    expiry = []
    counts, sums = Counter(), Counter()
    for i in queries:
        while event is not None and available[event] < created[i]:
            if created[event] >= lower[i]:
                key = keys[event]
                counts[key] += 1
                sums[key] += amounts[event]
                heapq.heappush(expiry, (created[event], event))
            event = next(events, None)
        while expiry and expiry[0][0] < lower[i]:
            _, j = heapq.heappop(expiry)
            key = keys[j]
            counts[key] -= 1
            sums[key] -= amounts[j]
            if counts[key] == 0:
                del counts[key], sums[key]
        yield i, len(expiry), counts, sums


def rebuild_legacy(raw):
    ordered = raw.sort_values(["account_id", "created_at"], kind="stable")
    lower_3m = (ordered.created_at - pd.DateOffset(months=3)).array.asi8
    output = np.full((len(ordered), len(LEGACY)), np.nan)
    for positions in ordered.groupby("account_id", sort=False).indices.values():
        g = ordered.iloc[positions]
        created, processed = g.created_at.array.asi8, g.processed_at.array.asi8
        available = np.maximum(created, processed)
        amounts = g.amount.to_list()
        keys = g.request_type.to_numpy()
        hours = g.created_at.dt.hour.to_numpy()
        complete = (g.status.eq(COMPLETED) & g.processed_at.notna()).to_numpy()
        reject = (g.status.eq(REJECTED) & g.processed_at.notna()).to_numpy()
        everyone = np.arange(len(g))
        transfers = np.flatnonzero(keys == TRANSFER)
        recipients = g.to_account_no.astype(object).where(g.to_account_no.notna(), None).to_numpy()
        valid_transfers = np.array([i for i in transfers if recipients[i] is not None], dtype=int)
        transfer_events = valid_transfers[complete[valid_transfers]]
        lower = lower_3m[positions]

        output[positions, 0] = (hours >= 1) & (hours <= 5)
        output[positions, 5] = (np.searchsorted(created, created) -
                                np.searchsorted(created, created - HOUR))
        output[positions[:, None], [7, 8, 9, 14]] = 0
        complete_events = np.flatnonzero(complete)
        for i, n, counts, sums in visible_windows(everyone, complete_events, created, available, lower, keys, amounts):
            count = counts[keys[i]]
            average = sums[keys[i]] / count if count else np.nan
            output[positions[i], 1:4] = average, count, n
            output[positions[i], 6] = amounts[i] / average if average > 0 else np.nan
        for i, _, counts, _ in visible_windows(everyone, complete_events, created, available, lower, hours, amounts):
            output[positions[i], 4] = counts[hours[i]]
        for i, _, counts, sums in visible_windows(
            valid_transfers, transfer_events, created, available, created - 7 * DAY, recipients, amounts,
        ):
            key = recipients[i]
            output[positions[i], 7:10] = counts[key], sums[key], int(counts[key] == 0)
        for i, _, counts, _ in visible_windows(
            transfers, transfer_events, created, available, created - 12 * HOUR, recipients, amounts,
        ):
            output[positions[i], 14] = len(counts)
        for i, n, _, _ in visible_windows(
            everyone, np.flatnonzero(reject), created, available, created - HOUR, keys, amounts,
        ):
            output[positions[i], 13] = n

        deposits = iter(sorted(np.flatnonzero(complete & (keys == DEPOSIT)), key=available.__getitem__))
        event = next(deposits, None)
        last = None
        for i, t in enumerate(created):
            while event is not None and available[event] < t:
                if last is None or (created[event], processed[event], str(g.index[event])) > (
                    created[last], processed[last], str(g.index[last]),
                ):
                    last = event
                event = next(deposits, None)
            if last is not None and created[last] >= lower[i]:
                output[positions[i], 10] = amounts[last]
                if keys[i] == TRANSFER:
                    output[positions[i], 11] = (t - created[last]) / SECOND
                    if amounts[last] > 0:
                        output[positions[i], 12] = amounts[i] / amounts[last]
    return pd.DataFrame(output, columns=LEGACY, index=ordered.index).reindex(raw.index)
