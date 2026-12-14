from pathlib import Path
from typing import TYPE_CHECKING

if TYPE_CHECKING:
    from explanation.controller import Finding, OcrDocument


def extract_documents(files: list[tuple[int, Path]]) -> "list[OcrDocument]":
    # TODO(OCR): 파일 종류에 맞춰 텍스트를 추출하고 파일 ID와 페이지 번호를 함께 반환한다.
    raise NotImplementedError


def review_consistency(narrative: str, documents: "list[OcrDocument]") -> "list[Finding]":
    # TODO(LLM): 고객 사유와 OCR 결과를 대조하고 각 판정의 원문 근거를 반환한다.
    raise NotImplementedError
