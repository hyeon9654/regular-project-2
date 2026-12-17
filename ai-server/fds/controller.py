from fastapi import APIRouter

from fds.schemas import PredictionRequest, PredictionResult
from fds.service import predict_transfer

router = APIRouter()


@router.post("/predict")
def predict(request: PredictionRequest) -> PredictionResult:
    return predict_transfer(request)
