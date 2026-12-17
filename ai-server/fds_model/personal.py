"""Account-only features and compact, strictly earlier sequence slices."""
import numpy as np
import pandas as pd

from fds_model.features import DAY, HOUR, SECOND, TRANSFER

GROUPS = {
    "amount": ["history_count", "history_days", "history_sufficient", "account_amount_mean",
               "account_amount_median", "account_amount_std", "account_amount_min", "account_amount_max",
               "account_amount_percentile", "amount_ratio_mean", "amount_ratio_median", "amount_zscore",
               "amount_robust_zscore"],
    "clock": ["day_of_week", "is_weekend", "hour_sin", "hour_cos"],
    "personal_time": ["hour_frequency", "hour_probability", "weekday_probability", "time_rarity"],
    "flow": ["request_count_7d", "prior_amount_7d", "activity_ratio_24h_7d", "same_type_count_7d",
             "previous_type_same", "previous_amount_ratio", "gap_ratio"],
    "recipient": ["recipient_prior_count", "recipient_prior_amount", "recipient_last_gap",
                  "recipient_familiarity", "recipient_diversity", "recipient_unseen"],
}
COLUMNS = sum(GROUPS.values(), [])


def generate(raw, same_type=True):
    ordered = raw.sort_values(["account_id", "created_at", "request_id"], kind="stable")
    f = np.full((len(ordered), len(COLUMNS)), np.nan)
    starts, stops = np.zeros(len(ordered), dtype=np.int32), np.zeros(len(ordered), dtype=np.int32)
    same_prior_recipient = np.full(len(ordered), -1, dtype=np.int32)
    for pos in ordered.groupby("account_id", sort=False).indices.values():
        rows = ordered.iloc[pos]
        types = rows.request_type.to_numpy()
        amounts = rows.amount.to_numpy(dtype=np.float64)
        time = rows.created_at.array.asi8
        hours = rows.created_at.dt.hour.to_numpy()
        weekday = rows.created_at.dt.dayofweek.to_numpy()
        recipient = rows.to_account_no.astype(object).where(rows.to_account_no.notna(), None).to_numpy()
        lower_week = np.searchsorted(time, time - 7 * DAY)
        lower_day = np.searchsorted(time, time - DAY)
        ends = np.searchsorted(time, time)
        starts[pos], stops[pos] = pos[0], pos[0] + ends
        for i, end in enumerate(ends):
            h = hours[i]
            angle = (time[i] % DAY) * 2 * np.pi / DAY
            w = weekday[i]
            hist = slice(max(0, end - 64), end)
            prev_amount = amounts[hist]
            if same_type:
                prev_amount = prev_amount[types[hist] == types[i]]
            n = len(prev_amount)
            f[pos[i], 0:3] = end, (time[i] - time[0]) / DAY if end else np.nan, int(n >= 5)
            if n:
                value = amounts[i]
                mean, median, std = np.mean(prev_amount), np.median(prev_amount), np.std(prev_amount)
                mad = np.median(np.abs(prev_amount - median))
                f[pos[i], 3:13] = (
                    mean, median, std, np.min(prev_amount), np.max(prev_amount),
                    (np.sum(prev_amount < value) + 0.5 * np.sum(prev_amount == value)) / n,
                    value / mean if mean else np.nan, value / median if median else np.nan,
                    (value - mean) / std if std else np.nan,
                    0.67448975 * (value - median) / mad if mad else np.nan,
                )
            f[pos[i], 13:17] = w, w >= 5, np.sin(angle), np.cos(angle)
            hour_count = np.count_nonzero(hours[hist] == h)
            hour_prob = (hour_count + 1) / (end - hist.start + 24)
            f[pos[i], 17:21] = (hour_count, hour_prob,
                               (np.count_nonzero(weekday[hist] == w) + 1) / (end - hist.start + 7),
                               -np.log(hour_prob))
            week = slice(lower_week[i], end)
            count = end - lower_week[i]
            f[pos[i], 21:25] = (count, np.sum(amounts[week]), 7 * (end - lower_day[i]) / count if count else np.nan,
                               np.count_nonzero(types[week] == types[i]))
            if end and (end == 1 or time[end-2] != time[end-1]):
                gap = np.diff(np.unique(time[hist]))
                f[pos[i], 25:28] = (
                    types[i] == types[end - 1], amounts[i] / amounts[end - 1] if amounts[end - 1] else np.nan,
                    (time[i] - time[end - 1]) / np.median(gap) if len(gap) else np.nan,
                )
            if types[i] == TRANSFER and recipient[i] is not None:
                past = np.flatnonzero((types[hist] == TRANSFER) & (recipient[hist] != None)) + hist.start
                matches = past[recipient[past] == recipient[i]]
                f[pos[i], 28:34] = (
                    len(matches), np.sum(amounts[matches]),
                    (time[i] - time[matches[-1]]) / SECOND if len(matches) else np.nan,
                    len(matches) / len(past) if len(past) else np.nan,
                    len(set(recipient[past])), int(len(matches) == 0),
                )
                if len(matches):
                    same_prior_recipient[pos[i]] = pos[matches[-1]]
    features = pd.DataFrame(f, index=ordered.index, columns=COLUMNS).reindex(raw.index)
    if np.isinf(features.to_numpy()).any():
        raise ValueError("Personalization returned infinity")
    return features, ordered, starts, stops, same_prior_recipient


def padded_positions(start, stop, length):
    """Left-pad with -1; mask True denotes a real history event."""
    if length < 1 or start < 0 or stop < start:
        raise ValueError("Invalid sequence slice")
    positions = np.arange(stop - length, stop)
    mask = positions >= start
    return np.where(mask, positions, -1), mask
