from typing import Annotated

from fastapi import APIRouter, HTTPException, Request
from fastapi.responses import JSONResponse
from pydantic import BaseModel, Field, StringConstraints, field_validator

from service import FdsUnavailable


router = APIRouter()


class TransferPredictionRequest(BaseModel):
    requestNo: Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=30)]
    amount: Annotated[int, Field(gt=0, le=999_999_999_999_999_999)]

    @field_validator("amount", mode="before")
    @classmethod
    def validate_amount(cls, amount):
        if type(amount) is int or (
            isinstance(amount, str) and len(amount) <= 18 and amount.isascii() and amount.isdecimal()
        ):
            return amount
        raise ValueError("amount must be an integer or a decimal digit string")


@router.get("/health")
def health() -> dict[str, str]:
    return {"status": "ok"}


@router.get("/fds/health")
def fds_health(http: Request):
    state = http.app.state.fds.state
    return JSONResponse({"status": state}, status_code=200 if state == "ready" else 503)


@router.post("/predict")
def predict(request: TransferPredictionRequest, http: Request):
    try:
        return http.app.state.fds.predict(request.requestNo, request.amount)
    except FdsUnavailable as error:
        raise HTTPException(503, "FDS prediction unavailable") from error
