import os
import secrets
from pathlib import Path
from typing import Annotated
from uuid import UUID

from fastapi import APIRouter, Depends, Header, HTTPException

from explanation.review import ANALYSIS_PROMPT_VERSION, ReviewFailure, ReviewNotConfigured, review_consistency
from explanation.schemas import AnalyzeRequest, AnalyzeResult, OcrRequest, OcrResult, ReviewRequest, ReviewResult
from explanation.service import OcrFailure, UnsupportedEvidence, extract_documents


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
        result, _ = review_consistency(request.narrative, request.documents)
    except ReviewNotConfigured as exc:
        raise HTTPException(status_code=501, detail="REVIEW_MODEL_NOT_CONFIGURED") from exc
    except ReviewFailure as exc:
        raise HTTPException(status_code=502, detail="REVIEW_FAILED") from exc
    return ReviewResult(explanationId=request.explanationId, findings=result.findings)


@router.post("/analyze")
def analyze(request: AnalyzeRequest) -> AnalyzeResult:
    documents = ocr(request).documents
    if any(not any(page.text.strip() for page in doc.pages) for doc in documents):
        raise HTTPException(status_code=502, detail="EVIDENCE_TEXT_UNAVAILABLE")
    try:
        result, model = review_consistency(request.narrative, documents, request.trade)
    except ReviewNotConfigured as exc:
        raise HTTPException(status_code=501, detail="REVIEW_MODEL_NOT_CONFIGURED") from exc
    except ReviewFailure as exc:
        raise HTTPException(status_code=502, detail="REVIEW_FAILED") from exc
    return AnalyzeResult(explanationId=request.explanationId, modelVersion=model,
                         promptVersion=ANALYSIS_PROMPT_VERSION, **result.model_dump())
