from fds.detection import build_feature_row
from fds.model import load_model
from fds.schemas import PredictionRequest, PredictionResult

DEMO_HIGH_RISK_THRESHOLD = 0.80


def predict_transfer(request: PredictionRequest) -> PredictionResult:
    model = load_model()
    score = model.score(build_feature_row(request))
    suspicious = score >= model.threshold
    if not suspicious:
        level = "NORMAL"
    elif score < DEMO_HIGH_RISK_THRESHOLD:
        level = "LOW"
    else:
        level = "HIGH"
    return PredictionResult(
        requestNo=request.requestNo,
        riskScore=score,
        isSuspicious=suspicious,
        riskLevel=level,
    )
