from fastapi import APIRouter

from fds.detection import predict_transfer
from fds.schemas import PredictionRequest, PredictionResult

router = APIRouter()


@router.post("/predict")
def predict(request: PredictionRequest) -> PredictionResult:
    return predict_transfer(request)
