"""Adapt live transactions to the point-in-time transformations used for training."""
import pandas as pd

from fds_model.features import compute_features
from fds_model.legacy import rebuild_legacy
from fds.schemas import PENDING, PredictionRequest


def build_feature_row(request: PredictionRequest) -> pd.DataFrame:
    rows = [row.model_dump() for row in (*request.history, request.current)]
    raw = pd.DataFrame(rows).set_index("request_id")
    raw.index = raw.index.astype(str)
    raw["to_account_no"] = raw["to_account_no"].astype("string")
    # The training transformations read timestamps as nanoseconds.
    for field in ("created_at", "processed_at"):
        raw[field] = pd.to_datetime(raw[field]).astype("datetime64[ns]")

    current_id = str(request.current.request_id)
    # Apply the same snapshot cutoff to direct API calls and queued requests.
    unavailable = raw["processed_at"] >= raw.at[current_id, "created_at"]
    raw.loc[unavailable, "processed_at"] = pd.NaT
    raw.loc[unavailable, "status"] = PENDING

    features = raw[["amount", "request_type"]].join(rebuild_legacy(raw)).join(compute_features(raw))
    return features.loc[[current_id]]
