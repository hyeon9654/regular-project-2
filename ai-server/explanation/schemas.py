from typing import Annotated, Literal

from pydantic import BaseModel, ConfigDict, Field, PositiveInt, StringConstraints


class OcrPage(BaseModel):
    page: PositiveInt
    text: str


class OcrDocument(BaseModel):
    fileId: PositiveInt
    pages: Annotated[list[OcrPage], Field(min_length=1)]


NonEmptyText = Annotated[str, StringConstraints(strip_whitespace=True, min_length=1)]


class CitedText(BaseModel):
    model_config = ConfigDict(extra="forbid")
    fileId: PositiveInt
    page: PositiveInt
    quote: NonEmptyText


class Finding(BaseModel):
    model_config = ConfigDict(extra="forbid")
    item: NonEmptyText
    verdict: Literal["일치", "불일치", "확인불가"]
    reason: NonEmptyText
    evidence: list[CitedText]


class ReviewFindings(BaseModel):
    model_config = ConfigDict(extra="forbid")
    findings: Annotated[list[Finding], Field(min_length=1)]
