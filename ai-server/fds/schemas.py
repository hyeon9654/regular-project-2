from typing import Annotated, Literal, Self

from pydantic import BaseModel, ConfigDict, Field, NaiveDatetime, PositiveInt, StringConstraints, model_validator

AccountNumber = Annotated[str, StringConstraints(min_length=1, max_length=30)]
PENDING = "처리중"


class Transaction(BaseModel):
    model_config = ConfigDict(extra="forbid")

    request_id: PositiveInt
    account_id: PositiveInt
    request_type: Literal["입금", "출금", "이체"]
    amount: Annotated[int, Field(gt=0, le=999_999_999_999_999_999)]
    to_account_no: AccountNumber | None
    created_at: NaiveDatetime
    processed_at: NaiveDatetime | None
    status: Literal["처리중", "완료", "거절"]

    @model_validator(mode="after")
    def valid_transaction(self) -> Self:
        if (self.request_type == "이체") != (self.to_account_no is not None):
            raise ValueError("Only transfers have a recipient account")
        if (self.status == PENDING) != (self.processed_at is None):
            raise ValueError("A completed or rejected request requires a processing time")
        if self.processed_at is not None and self.processed_at < self.created_at:
            raise ValueError("Processing time cannot precede creation time")
        return self


class PredictionRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")

    requestNo: Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=30)]
    current: Transaction
    history: list[Transaction]

    @model_validator(mode="after")
    def valid_history(self) -> Self:
        if self.current.status != PENDING:
            raise ValueError("Current transaction must be pending")
        seen = {self.current.request_id}
        for row in self.history:
            if row.account_id != self.current.account_id or row.created_at >= self.current.created_at:
                raise ValueError("History must precede the current request and belong to the same account")
            if row.request_id in seen:
                raise ValueError("Duplicate transaction")
            seen.add(row.request_id)
        return self


class PredictionResult(BaseModel):
    requestNo: str
    status: Literal["evaluated"] = "evaluated"
    riskScore: Annotated[float, Field(ge=0, le=1)]
    isSuspicious: bool
    riskLevel: Literal["NORMAL", "LOW", "HIGH"]
