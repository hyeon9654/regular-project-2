from io import BytesIO
from pathlib import Path

import pypdfium2 as pdfium
from google.cloud import vision


# 1. Google Vision OCR 공통 처리
def read_text(content: bytes) -> str:

    # Google Vision 클라이언트 생성
    client = vision.ImageAnnotatorClient()

    # 요청 이미지 생성
    image = vision.Image(content=content)

    # 문서 OCR 실행
    response = client.document_text_detection(
        image=image,
        timeout=30,
    )

    # OCR 오류 확인
    if response.error.message:
        raise RuntimeError("OCR 처리에 실패했습니다.")

    # 추출된 전체 텍스트 반환
    return response.full_text_annotation.text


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