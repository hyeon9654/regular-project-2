from pathlib import Path
from typing import TYPE_CHECKING

from explanation.schemas import OcrDocument

if TYPE_CHECKING:
    from explanation.controller import Finding


class UnsupportedEvidence(Exception):
    pass


class OcrFailure(Exception):
    pass


def extract_documents(files: list[tuple[int, Path]]) -> list[OcrDocument]:
    # 다른 AI 기능은 OCR 패키지가 없는 환경에서도 시작할 수 있도록 호출 시 로드한다.
    from google.api_core.exceptions import GoogleAPIError
    from google.auth.exceptions import GoogleAuthError
    from pypdfium2 import PdfiumError

    from explanation.ocr import extract_file_text

    documents = []
    for file_id, path in files:
        try:
            pages = extract_file_text(path)
        except (ValueError, PdfiumError) as exc:
            raise UnsupportedEvidence from exc
        except (GoogleAPIError, GoogleAuthError, RuntimeError) as exc:
            raise OcrFailure from exc
        documents.append(OcrDocument(fileId=file_id, pages=pages))
    return documents


def review_consistency(narrative: str, documents: "list[OcrDocument]") -> "list[Finding]":
    # TODO(LLM): 고객 사유와 OCR 결과를 대조하고 각 판정의 원문 근거를 반환한다.
    raise NotImplementedError
