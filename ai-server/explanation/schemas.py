from typing import Annotated, Literal

from pydantic import BaseModel, ConfigDict, Field, PositiveInt, StringConstraints, model_validator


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


class AnalysisFindings(ReviewFindings):
    documentSummary: NonEmptyText


FileKey = Annotated[
    str,
    StringConstraints(pattern=r"^explanation/[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$"),
]


class EvidenceFile(BaseModel):
    fileId: PositiveInt
    storageKey: FileKey


class OcrRequest(BaseModel):
    explanationId: PositiveInt
    files: Annotated[list[EvidenceFile], Field(min_length=1, max_length=5)]


class OcrResult(BaseModel):
    explanationId: PositiveInt
    documents: Annotated[list[OcrDocument], Field(min_length=1, max_length=5)]


class ReviewRequest(OcrResult):
    narrative: NonEmptyText

    @model_validator(mode="after")
    def unique_sources(self):
        if len({doc.fileId for doc in self.documents}) != len(self.documents):
            raise ValueError("Duplicate fileId")
        for doc in self.documents:
            if len({page.page for page in doc.pages}) != len(doc.pages):
                raise ValueError("Duplicate page number")
        return self


class ReviewResult(ReviewFindings):
    explanationId: PositiveInt


class TradeContext(BaseModel):
    requestType: Literal["입금", "출금", "이체"]
    amount: NonEmptyText
    requestedAt: NonEmptyText
    recipientAccount: str | None = None


class AnalyzeRequest(OcrRequest):
    narrative: NonEmptyText
    trade: TradeContext

    @model_validator(mode="after")
    def unique_files(self):
        if len({file.fileId for file in self.files}) != len(self.files):
            raise ValueError("Duplicate fileId")
        return self


class AnalyzeResult(AnalysisFindings):
    explanationId: PositiveInt
    modelVersion: NonEmptyText
    promptVersion: NonEmptyText
