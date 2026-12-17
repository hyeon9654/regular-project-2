from pathlib import Path

from explanation.schemas import OcrDocument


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
