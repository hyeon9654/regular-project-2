from typing import Annotated

from fastapi import APIRouter
from pydantic import BaseModel, Field, StringConstraints

from service import get_health, predict_transfer


router = APIRouter()


class TransferPredictionRequest(BaseModel):
    requestNo: Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=30)]
    amount: Annotated[int, Field(gt=0, le=999_999_999_999_999_999)]


@router.get("/health")
def health() -> dict[str, str]:
    return get_health()


@router.post("/predict")
def predict(request: TransferPredictionRequest) -> dict[str, str | None]:
    return predict_transfer(request.requestNo)
