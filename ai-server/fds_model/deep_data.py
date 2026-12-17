"""Development-only sequence and tabular inputs; no ML framework required."""
from pathlib import Path

import numpy as np
import pandas as pd

from fds_model.personal import COLUMNS, GROUPS

LENGTHS = (8, 16, 32, 64)
PERSONAL = COLUMNS + ["all_" + col for col in GROUPS["amount"][2:]]
EVENT_COLUMNS = ("amount", "event_time_ns", "request_type", "gap_seconds", "same_recipient_prior_position",
                 "account_start", "history_stop", "split")
CONTINUOUS = ("log_amount_z", "hour_sin", "hour_cos", "weekday_sin", "weekday_cos",
              "log_gap", "gap_missing", "same_recipient_in_window", "log_recipient_gap_in_window")


class FdsDataset:
    """One instance stores both development splits and fits transforms on Train only."""

    def __init__(self, directory, identity_csv, fit_before=None):
        directory = Path(directory)
        self.events = pd.read_parquet(directory / "sequence_events.parquet")
        self.queries = pd.read_parquet(directory / "sequence_queries.parquet")
        identity = pd.read_csv(identity_csv, dtype={"request_id": "string"}, keep_default_na=False)
        if tuple(self.events.columns) != EVENT_COLUMNS or set(self.queries) != {
                "event_position", "split", "target", *PERSONAL}:
            raise ValueError("Unexpected V3 event or query schema")
        if not self.events.split.isin(["warmup", "train", "validation"]).all():
            raise ValueError("Only development events are allowed")
        indices = self.events.index.to_numpy()
        pos = self.queries.event_position.to_numpy()
        if not np.array_equal(pos, indices[self.events.split.ne("warmup")]):
            raise ValueError("Query positions must identify every labeled development event exactly once")
        if not identity.event_position.equals(self.queries.event_position.astype(identity.event_position.dtype)):
            raise ValueError("Identity bridge row order or membership changed")
        if (identity.request_id.duplicated().any() or identity.request_id.eq("").any() or
                not self.queries.target.isin([0, 1]).all() or
                not np.array_equal(self.events.split.to_numpy()[pos], self.queries.split.to_numpy()) or
                not identity.split.equals(self.queries.split)):
            raise ValueError("Query identity, split or label mismatch")
        self.identity = identity
        self.time = self.events.event_time_ns.to_numpy(dtype=np.int64)
        self.start = self.events.account_start.to_numpy(dtype=np.int64)
        self.stop = self.events.history_stop.to_numpy(dtype=np.int64)
        self.peer = self.events.same_recipient_prior_position.to_numpy(dtype=np.int64)
        if ((self.start < 0) | (self.stop < self.start) | (self.stop > indices)).any():
            raise ValueError("Invalid account or history bounds")
        if len(indices) and (self.start[0] != 0 or not np.array_equal(
                self.start, np.maximum.accumulate(np.where(self.start == indices, indices, 0)))):
            raise ValueError("Invalid contiguous account boundaries")
        same_account = np.r_[False, self.start[1:] == self.start[:-1]]
        if same_account[1:].any() and (np.diff(self.time)[same_account[1:]] < 0).any():
            raise ValueError("Events must be sorted within account")
        observed = self.stop > self.start
        if (self.time[self.stop[observed] - 1] >= self.time[observed]).any() or (
                self.time[self.stop] != self.time).any():
            raise ValueError("History includes a tied/future event or omits earlier events")
        linked = self.peer >= 0
        if (self.peer < -1).any() or ((self.peer[linked] < self.start[linked]) |
                                      (self.peer[linked] >= self.stop[linked])).any():
            raise ValueError("Invalid earlier recipient link")
        train = self.events.split.eq("train").to_numpy()
        if fit_before is not None:
            cutoff = pd.Timestamp(fit_before)
            if cutoff.tzinfo is not None:
                raise ValueError("Use a local timezone-naive Train cutoff")
            train &= self.time < cutoff.value
        amount = self.events.amount.to_numpy(dtype=float)
        gap = self.events.gap_seconds.to_numpy(dtype=float)
        if (not train.any() or not np.isfinite(amount).all() or (amount < 0).any() or
                np.isinf(gap).any() or (gap[np.isfinite(gap)] < 0).any()):
            raise ValueError("Invalid amount, gap or Train rows")
        log_amount = np.log1p(amount)
        self.amount_mean = float(log_amount[train].mean())
        self.amount_scale = float(log_amount[train].std()) or 1.
        self.categories = sorted(self.events.loc[train, "request_type"].unique())
        # 0 reserved for padding and 1 for unknown request types.
        self.types = pd.Index(self.categories).get_indexer(self.events.request_type).astype(np.int64) + 2
        day = 86_400_000_000_000
        hour_angle = (self.time % day) * 2 * np.pi / day
        weekday_angle = ((self.time // day + 3) % 7) * 2 * np.pi / 7
        self.base = np.column_stack(((log_amount - self.amount_mean) / self.amount_scale,
                                    np.sin(hour_angle), np.cos(hour_angle), np.sin(weekday_angle),
                                    np.cos(weekday_angle), np.log1p(np.nan_to_num(gap)), np.isnan(gap)))
        personal = self.queries[PERSONAL].to_numpy(dtype=float)
        if np.isinf(personal).any():
            raise ValueError("Infinite personal feature")
        frame = pd.DataFrame(personal[train[pos]])
        self.personal_mean = frame.mean().fillna(0).to_numpy()
        self.personal_scale = frame.std(ddof=0).fillna(1).replace(0, 1).to_numpy()
        self.personal = np.column_stack((np.nan_to_num((personal-self.personal_mean)/self.personal_scale),
                                         np.isnan(personal))).astype(np.float32)

    def rows(self, split):
        if split not in {"train", "validation"}:
            raise ValueError("Only Train and Validation are available")
        return np.flatnonzero(self.queries.split.eq(split))

    def _continuous(self, positions, lower):
        peer = self.peer[positions]
        linked = (peer >= 0) & (peer >= lower)
        delay = np.where(linked, (self.time[positions] - self.time[np.maximum(peer, 0)]) / 1e9, 0)
        return np.concatenate((self.base[positions], linked[..., None], np.log1p(delay)[..., None]),
                              axis=-1).astype(np.float32)

    def batch(self, rows, length=32):
        if length not in LENGTHS:
            raise ValueError(f"Sequence length must be one of {LENGTHS}")
        rows = np.asarray(rows)
        if rows.ndim != 1 or not np.issubdtype(rows.dtype, np.integer) or (
                (rows < 0) | (rows >= len(self.queries))).any():
            raise ValueError("Expected an array of valid query row positions")
        current = self.queries.event_position.to_numpy()[rows]
        lower = np.maximum(self.start[current], self.stop[current] - length)
        history = self.stop[current, None] - length + np.arange(length)
        mask = history >= lower[:, None]
        safe = np.where(mask, history, lower[:, None])
        return {
            "current_continuous": self._continuous(current, lower),
            "current_type": self.types[current],
            "history_continuous": np.where(mask[..., None], self._continuous(safe, lower[:, None]), 0),
            "history_type": np.where(mask, self.types[safe], 0),
            "observed_mask": mask,
            "personal": self.personal[rows],
            "target": self.queries.target.to_numpy()[rows].astype(np.int64),
            "request_id": self.identity.request_id.to_numpy()[rows],
        }
