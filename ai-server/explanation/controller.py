import os
import secrets
from pathlib import Path
from typing import Annotated, Literal
from uuid import UUID

from fastapi import APIRouter, Depends, Header, HTTPException
from pydantic import BaseModel, Field, PositiveInt, StringConstraints

from explanation.service import extract_documents, review_consistency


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
Narrative = Annotated[str, StringConstraints(strip_whitespace=True, min_length=1)]


class EvidenceFile(BaseModel):
    fileId: PositiveInt
    storageKey: FileKey


class OcrRequest(BaseModel):
    explanationId: PositiveInt
    files: Annotated[list[EvidenceFile], Field(min_length=1, max_length=5)]


class OcrPage(BaseModel):
    page: PositiveInt
    text: str


class OcrDocument(BaseModel):
    fileId: PositiveInt
    pages: Annotated[list[OcrPage], Field(min_length=1)]


class OcrResult(BaseModel):
    explanationId: PositiveInt
    documents: Annotated[list[OcrDocument], Field(min_length=1, max_length=5)]


class ReviewRequest(OcrResult):
    narrative: Narrative


class CitedText(BaseModel):
    fileId: PositiveInt
    page: PositiveInt
    quote: str


class Finding(BaseModel):
    item: str
    verdict: Literal["일치", "불일치", "확인불가"]
    reason: str
    evidence: list[CitedText]


class ReviewResult(BaseModel):
    explanationId: PositiveInt
    findings: list[Finding]


def local_file(storage_key: str) -> Path:
    # TODO(S3): 같은 storageKey로 비공개 버킷에서 원본을 읽도록 바꾼다.
    default = Path(__file__).resolve().parents[2] / "external-server" / "data" / "explanation-files"
    directory = Path(os.environ.get("EXPLANATION_STORAGE_DIR") or default).resolve()
    filename = str(UUID(storage_key.removeprefix("explanation/")))
    file = directory / filename
    if file.is_symlink() or not file.is_file():
        raise HTTPException(status_code=404, detail="EVIDENCE_FILE_NOT_FOUND")
    return file


@router.post("/ocr", response_model=OcrResult, responses={501: {"description": "OCR 모델 미연결"}})
def ocr(request: OcrRequest) -> OcrResult:
    files = [(file.fileId, local_file(file.storageKey)) for file in request.files]
    try:
        documents = extract_documents(files)
    except NotImplementedError as exc:
        raise HTTPException(status_code=501, detail="OCR_MODEL_NOT_CONFIGURED") from exc
    return OcrResult(explanationId=request.explanationId, documents=documents)


@router.post("/review", response_model=ReviewResult, responses={501: {"description": "LLM 모델 미연결"}})
def review(request: ReviewRequest) -> ReviewResult:
    try:
        findings = review_consistency(request.narrative, request.documents)
    except NotImplementedError as exc:
        raise HTTPException(status_code=501, detail="REVIEW_MODEL_NOT_CONFIGURED") from exc
    return ReviewResult(explanationId=request.explanationId, findings=findings)
