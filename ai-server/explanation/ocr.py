import os
from base64 import b64encode
from io import BytesIO
from pathlib import Path

import httpx
import pypdfium2 as pdfium


# 1. Google Vision OCR 공통 처리
def read_text(content: bytes) -> str:
    api_key = os.getenv("GOOGLE_VISION_API_KEY", "").strip()
    if not api_key:
        raise RuntimeError("GOOGLE_VISION_API_KEY is not configured.")

    try:
        response = httpx.post(
            "https://vision.googleapis.com/v1/images:annotate",
            headers={"X-Goog-Api-Key": api_key},
            json={
                "requests": [{
                    "image": {"content": b64encode(content).decode("ascii")},
                    "features": [{"type": "DOCUMENT_TEXT_DETECTION"}],
                }],
            },
            timeout=30,
        )
        response.raise_for_status()
        results = response.json().get("responses")
    except (httpx.HTTPError, ValueError) as exc:
        raise RuntimeError("OCR failed.") from exc

    if not results or results[0].get("error"):
        raise RuntimeError("OCR failed.")

    return results[0].get("fullTextAnnotation", {}).get("text", "")


# 2. 이미지 파일 OCR
def extract_image_text(file_path: Path) -> str:

    if not file_path.is_file():
        raise FileNotFoundError("증빙서류 파일이 없습니다.")

    return read_text(file_path.read_bytes())


# 3. PDF 파일 OCR
def extract_pdf_text(file_path: Path) -> list[dict]:

    if not file_path.is_file():
        raise FileNotFoundError("증빙서류 파일이 없습니다.")

    results = []

    # PDF 파일 열기
    pdf = pdfium.PdfDocument(str(file_path))

    try:
        # 페이지별 반복 처리
        for index in range(len(pdf)):

            page = pdf[index]

            try:
                # PDF 페이지를 이미지로 변환
                bitmap = page.render(scale=2)

                try:
                    image = bitmap.to_pil()

                    # 이미지를 PNG 바이트로 변환
                    with BytesIO() as buffer:
                        image.save(buffer, format="PNG")
                        content = buffer.getvalue()

                finally:
                    bitmap.close()

                # Google Vision OCR 실행
                text = read_text(content)

                # 페이지 번호와 추출 결과 저장
                results.append({
                    "page": index + 1,
                    "text": text,
                })

            finally:
                page.close()

    finally:
        pdf.close()

    return results

# 4. 파일 형식 자동 판별
def detect_file_type(file_path: Path) -> str:

    if not file_path.is_file():
        raise FileNotFoundError("증빙서류 파일이 없습니다.")

    # 파일 헤더 8바이트 읽기
    with file_path.open("rb") as file:
        header = file.read(8)

    # PDF
    if header.startswith(b"%PDF-"):
        return "pdf"

    # PNG
    if header.startswith(b"\x89PNG\r\n\x1a\n"):
        return "png"

    # JPEG
    if header.startswith(b"\xff\xd8\xff"):
        return "jpeg"

    raise ValueError("지원하지 않는 파일 형식입니다.")


# 5. 파일 종류에 따라 OCR 자동 실행
def extract_file_text(file_path: Path) -> list[dict]:

    file_type = detect_file_type(file_path)

    if file_type == "pdf":
        return extract_pdf_text(file_path)

    # 이미지 파일은 1페이지로 처리
    return [
        {
            "page": 1,
            "text": extract_image_text(file_path),
        }
    ]