from fds.detection import build_feature_row
from fds.model import load_model
from fds.schemas import PredictionRequest, PredictionResult


def predict_transfer(request: PredictionRequest) -> PredictionResult:
    model = load_model()
    score = model.score(build_feature_row(request))
    return PredictionResult(
        requestNo=request.requestNo,
        riskScore=score,
        isSuspicious=score >= model.threshold,
    )
