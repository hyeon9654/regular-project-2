"""Point-in-time features keyed by source account."""
import heapq
from collections import Counter

import numpy as np
import pandas as pd

DEPOSIT, WITHDRAWAL, TRANSFER = "\uc785\uae08", "\ucd9c\uae08", "\uc774\uccb4"
COMPLETED = "\uc644\ub8cc"
SECOND = 10**9
HOUR = 3600 * SECOND
DAY = 24 * HOUR
GROUPS = {
    "A": ["time_since_last_transaction", "transaction_count_10m", "transaction_count_24h"],
    "B": ["transaction_amount_1h", "transaction_amount_24h"],
    "C": ["amount_std_3m", "amount_zscore_3m", "amount_max_3m"],
    "D": ["recipient_frequency_ratio", "transaction_hour_deviation"],
}
FEATURES = sum(GROUPS.values(), [])


def completed_windows(indices, candidates, activation, created, lower, amounts, recipients=None):
    """Activate on both timestamps, then expire by creation time."""
    events = sorted(candidates, key=activation.__getitem__)
    expiry, maximum = [], []
    active = set()
    counts = Counter()
    total = squares = cursor = 0
    for i in indices:
        while cursor < len(events) and activation[events[cursor]] < created[i]:
            j = events[cursor]
            cursor += 1
            if created[j] < lower[i]:
                continue
            heapq.heappush(expiry, (created[j], j))
            if recipients is None:
                heapq.heappush(maximum, (-amounts[j], j))
                active.add(j)
                total += amounts[j]
                squares += amounts[j] ** 2
            else:
                counts[recipients[j]] += 1
        while expiry and expiry[0][0] < lower[i]:
            _, j = heapq.heappop(expiry)
            if recipients is None:
                active.remove(j)
                total -= amounts[j]
                squares -= amounts[j] ** 2
            else:
                counts[recipients[j]] -= 1
        n = len(expiry)
        if recipients is not None:
            recipient = recipients[i]
            yield i, (counts[recipient] / n if n and recipient is not None else np.nan,)
            continue
        while maximum and maximum[0][1] not in active:
            heapq.heappop(maximum)
        std = np.sqrt((n * squares - total**2) / (n * n)) if n else np.nan
        zscore = (amounts[i] - total / n) / std if std > 0 else np.nan
        yield i, (std, zscore, -maximum[0][0] if n else np.nan)


def compute_features(transactions):
    """Input timestamps are timezone-naive local business times, in nanoseconds."""
    ordered = transactions.sort_values(["account_id", "created_at"], kind="stable")
    result = np.full((len(ordered), len(FEATURES)), np.nan)
    three_months = (ordered.created_at - pd.DateOffset(months=3)).array.asi8
    for positions in ordered.groupby("account_id", sort=False).indices.values():
        rows = ordered.iloc[positions]
        created = rows.created_at.array.asi8
        processed = rows.processed_at.array.asi8
        amounts = [int(amount) for amount in rows.amount]
        activation = np.maximum(created, processed)
        completed = (rows.status.eq(COMPLETED).fillna(False) & rows.processed_at.notna()).to_numpy()
        types = rows.request_type.to_numpy()
        left = lambda times: np.searchsorted(created, times, side="left")
        end = left(created)
        start_10m, start_1h, start_24h = (left(created - duration) for duration in (10 * 60 * SECOND, HOUR, DAY))
        previous = end > 0
        result[positions[previous], 0] = (created[previous] - created[end[previous] - 1]) / SECOND
        result[positions, 1] = end - start_10m
        result[positions, 2] = end - start_24h
        prefix = np.r_[0, np.cumsum(amounts, dtype=np.float64)]
        result[positions, 3] = prefix[end] - prefix[start_1h]
        result[positions, 4] = prefix[end] - prefix[start_24h]
        lower = three_months[positions]
        for request_type in (DEPOSIT, WITHDRAWAL, TRANSFER):
            indices = np.flatnonzero(types == request_type)
            for i, values in completed_windows(
                indices, indices[completed[indices]], activation, created, lower, amounts,
            ):
                result[positions[i], 5:8] = values
        transfer = np.flatnonzero(types == TRANSFER)
        recipients = rows.to_account_no.astype(object).where(rows.to_account_no.notna(), None).to_numpy()
        for i, values in completed_windows(
            transfer, transfer[completed[transfer]], activation, created, created - 7 * DAY, amounts, recipients,
        ):
            result[positions[i], 8] = values[0]

        angle = (created % DAY) * (2 * np.pi / DAY)
        sin_prefix = np.r_[0, np.cumsum(np.sin(angle))]
        cos_prefix = np.r_[0, np.cumsum(np.cos(angle))]
        start = left(lower)
        sin_sum = sin_prefix[end] - sin_prefix[start]
        cos_sum = cos_prefix[end] - cos_prefix[start]
        defined = np.hypot(sin_sum, cos_sum) > 1e-12 * np.maximum(1, end - start)
        mean = np.arctan2(sin_sum, cos_sum)
        distance = np.abs((angle - mean + np.pi) % (2 * np.pi) - np.pi)
        result[positions[defined], 9] = distance[defined] * (12 / np.pi)
    return pd.DataFrame(result, columns=FEATURES, index=ordered.index).reindex(transactions.index)
