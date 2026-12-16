"""Build the feature row for one transaction using the training transformations."""
import pandas as pd

from fds.features import compute_features
from fds.legacy import rebuild_legacy
from fds.model import load_model
from fds.schemas import PredictionRequest, PredictionResult


def build_feature_row(request: PredictionRequest) -> pd.DataFrame:
    rows = [row.model_dump() for row in (*request.history, request.current)]
    raw = pd.DataFrame(rows).set_index("request_id")
    raw.index = raw.index.astype(str)
    raw["to_account_no"] = raw["to_account_no"].astype("string")
    # The training functions divide .asi8 timestamps using nanosecond constants.
    for field in ("created_at", "processed_at"):
        raw[field] = pd.to_datetime(raw[field]).astype("datetime64[ns]")
    features = raw[["amount", "request_type"]].join(rebuild_legacy(raw)).join(compute_features(raw))
    return features.loc[[str(request.current.request_id)]]


def predict_transfer(request: PredictionRequest) -> PredictionResult:
    model = load_model()
    score = model.score(build_feature_row(request))
    return PredictionResult(
        requestNo=request.requestNo, riskScore=score, isSuspicious=score >= model.threshold,
    )
