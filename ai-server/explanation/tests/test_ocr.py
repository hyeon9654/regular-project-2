from uuid import uuid4
from unittest.mock import patch

import pypdfium2 as pdfium
import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient
from PIL import Image

from explanation.controller import router


@pytest.fixture
def client(tmp_path, monkeypatch):
    monkeypatch.setenv("EXPLANATION_STORAGE_DIR", str(tmp_path))
    monkeypatch.setenv("EXPLANATION_INBOUND_TOKEN", "local-test")
    app = FastAPI()
    app.include_router(router)
    with TestClient(app, headers={"X-Explanation-Token": "local-test"}) as session:
        yield session


def request_for(*paths):
    return {
        "explanationId": 101,
        "files": [
            {"fileId": index, "storageKey": f"explanation/{path.name}"}
            for index, path in enumerate(paths, start=10)
        ],
    }


def test_mixed_files(client, tmp_path):
    image, pdf = (tmp_path / str(uuid4()) for _ in range(2))
    Image.new("RGB", (32, 32), "white").save(image, format="PNG")
    with pdfium.PdfDocument.new() as doc:
        for _ in range(2):
            doc.new_page(72, 72).close()
        doc.save(pdf)

    with patch("explanation.ocr.read_text", side_effect=["이미지", "첫 장", "둘째 장"]):
        result = client.post("/internal/explanations/ocr", json=request_for(image, pdf))
    assert result.status_code == 200
    assert result.json() == {
        "explanationId": 101,
        "documents": [
            {"fileId": 10, "pages": [{"page": 1, "text": "이미지"}]},
            {"fileId": 11, "pages": [{"page": 1, "text": "첫 장"}, {"page": 2, "text": "둘째 장"}]},
        ],
    }


@pytest.mark.parametrize("content", [b"unknown", b"%PDF-invalid"])
def test_invalid_file(client, tmp_path, content):
    path = tmp_path / str(uuid4())
    path.write_bytes(content)
    result = client.post("/internal/explanations/ocr", json=request_for(path))
    assert result.status_code == 422


def test_vision_failure(client, tmp_path):
    path = tmp_path / str(uuid4())
    Image.new("RGB", (32, 32)).save(path, format="JPEG")
    with patch("explanation.ocr.read_text", side_effect=RuntimeError("OCR")):
        result = client.post("/internal/explanations/ocr", json=request_for(path))
    assert result.status_code == 502
