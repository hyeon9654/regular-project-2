import os
import secrets
from pathlib import Path
from typing import Annotated
from uuid import UUID

from fastapi import APIRouter, Depends, Header, HTTPException
from pydantic import BaseModel, Field, PositiveInt, StringConstraints, model_validator

from explanation.schemas import NonEmptyText, OcrDocument, ReviewFindings
from explanation.service import (
    OcrFailure, ReviewFailure, ReviewNotConfigured, UnsupportedEvidence,
    extract_documents, review_consistency,
)


def require_token(
    token: Annotated[str, Header(alias="X-Explanation-Token")] = "",
) -> None:
    expected = os.environ.get("EXPLANATION_INBOUND_TOKEN", "")
    if not expected or not secrets.compare_digest(token.encode(), expected.encode()):
        raise HTTPException(status_code=401, detail="INVALID_EXPLANATION_TOKEN")


router = APIRouter(
    prefix="/internal/explanations",
    tags=["explanations"],
    dependencies=[Depends(require_token)],
)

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


def local_file(storage_key: str) -> Path:
    # TODO(S3): 같은 storageKey로 비공개 버킷에서 원본을 읽도록 바꾼다.
    default = Path(__file__).resolve().parents[2] / "external-server" / "data" / "explanation-files"
    directory = Path(os.environ.get("EXPLANATION_STORAGE_DIR") or default).resolve()
    filename = str(UUID(storage_key.removeprefix("explanation/")))
    file = directory / filename
    if file.is_symlink() or not file.is_file():
        raise HTTPException(status_code=404, detail="EVIDENCE_FILE_NOT_FOUND")
    return file


@router.post("/ocr", response_model=OcrResult)
def ocr(request: OcrRequest) -> OcrResult:
    files = [(file.fileId, local_file(file.storageKey)) for file in request.files]
    try:
        documents = extract_documents(files)
    except UnsupportedEvidence as exc:
        raise HTTPException(status_code=422, detail="INVALID_EVIDENCE_FILE") from exc
    except OcrFailure as exc:
        raise HTTPException(status_code=502, detail="OCR_FAILED") from exc
    return OcrResult(explanationId=request.explanationId, documents=documents)


@router.post("/review", response_model=ReviewResult, responses={501: {"description": "LLM 모델 미연결"}})
def review(request: ReviewRequest) -> ReviewResult:
    try:
        findings = review_consistency(request.narrative, request.documents)
    except ReviewNotConfigured as exc:
        raise HTTPException(status_code=501, detail="REVIEW_MODEL_NOT_CONFIGURED") from exc
    except ReviewFailure as exc:
        raise HTTPException(status_code=502, detail="REVIEW_FAILED") from exc
    return ReviewResult(explanationId=request.explanationId, findings=findings)
