import json
from unittest.mock import patch

import httpx
import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient

from explanation.controller import router


PATH = "/internal/explanations/review"
ANALYZE_PATH = "/internal/explanations/analyze"
REQUEST = {
    "explanationId": 101,
    "narrative": "임대료 10만원을 보냈습니다.",
    "documents": [{"fileId": 10, "pages": [{"page": 2, "text": "이체금액 100,000원"}]}],
}
CITE = {"fileId": 10, "page": 2, "quote": "100,000원"}
FINDING = {"item": "금액", "verdict": "일치", "reason": "10만원과 동일", "evidence": [CITE]}
TRADE = {"requestType": "이체", "amount": "100000", "requestedAt": "2026-12-17T10:00:00",
         "recipientAccount": "test-recipient"}
ANALYSIS_REQUEST = {
    "explanationId": 101, "narrative": REQUEST["narrative"], "trade": TRADE,
    "files": [{"fileId": 10, "storageKey": "explanation/11111111-1111-1111-1111-111111111111"}],
}


@pytest.fixture
def client(monkeypatch):
    monkeypatch.setenv("EXPLANATION_INBOUND_TOKEN", "test")
    monkeypatch.setenv("EXPLANATION_LLM_URL", "http://localhost/v1/chat/completions")
    monkeypatch.setenv("EXPLANATION_LLM_MODEL", "local")
    monkeypatch.setenv("EXPLANATION_LLM_API_KEY", "model-key")
    app = FastAPI()
    app.include_router(router)
    with TestClient(app, headers={"X-Explanation-Token": "test"}) as session:
        yield session


def reply(findings, finish="stop"):
    content = json.dumps({"findings": findings})
    return httpx.Response(200, request=httpx.Request("POST", "http://localhost"),
                          json={"choices": [{"finish_reason": finish, "message": {"content": content}}]})


def test_review(client):
    findings = [FINDING, {"item": "목적", "verdict": "확인불가", "reason": "기재 없음", "evidence": []}]
    with patch("explanation.review.httpx.post", return_value=reply(findings)) as post:
        result = client.post(PATH, json=REQUEST)
    assert result.json() == {"explanationId": 101, "findings": findings}
    kwargs = post.call_args.kwargs
    assert kwargs["headers"] == {"Authorization": "Bearer model-key"}
    assert json.loads(kwargs["json"]["messages"][1]["content"]) == {
        "narrative": REQUEST["narrative"], "documents": REQUEST["documents"],
    }


@pytest.mark.parametrize(("configured", "expected_timeout"), [(None, 180), ("220", 220), ("999", 180)])
def test_review_llm_timeout(client, monkeypatch, configured, expected_timeout):
    if configured is None:
        monkeypatch.delenv("EXPLANATION_LLM_TIMEOUT_SECONDS", raising=False)
    else:
        monkeypatch.setenv("EXPLANATION_LLM_TIMEOUT_SECONDS", configured)
    with patch("explanation.review.httpx.post", return_value=reply([FINDING])) as post:
        assert client.post(PATH, json=REQUEST).status_code == 200
    timeout = post.call_args.kwargs["timeout"]
    assert timeout.read == expected_timeout
    assert timeout.connect == 10


def test_quote_preserves_original_ocr_whitespace(client):
    request = json.loads(json.dumps(REQUEST))
    original = "금액\n100,000원"
    request["documents"][0]["pages"][0]["text"] = original
    finding = FINDING | {"evidence": [CITE | {"quote": "금액 100,000원"}]}
    with patch("explanation.review.httpx.post", return_value=reply([finding])):
        result = client.post(PATH, json=request)
    assert result.status_code == 200
    assert result.json()["findings"][0]["evidence"][0]["quote"] == original


def test_analysis_returns_summary_and_model_metadata(client, monkeypatch):
    from explanation.schemas import OcrResult

    monkeypatch.setattr("explanation.controller.ocr", lambda request: OcrResult(
        explanationId=request.explanationId, documents=REQUEST["documents"],
    ))
    result = {"findings": [FINDING], "documentSummary": "이체금액 10만원"}
    response = httpx.Response(200, request=httpx.Request("POST", "http://localhost"),
                              json={"choices": [{"finish_reason": "stop", "message": {"content": json.dumps(result)}}]})
    with patch("explanation.review.httpx.post", return_value=response) as post:
        reply = client.post(ANALYZE_PATH, json=ANALYSIS_REQUEST)
    assert reply.status_code == 200
    assert reply.json() == result | {
        "explanationId": 101, "modelVersion": "local", "promptVersion": "explanation-trade-v1",
    }
    assert json.loads(post.call_args.kwargs["json"]["messages"][1]["content"])["trade"] == TRADE


def test_analysis_rejects_incomplete_ocr(client, monkeypatch):
    from explanation.schemas import OcrResult

    monkeypatch.setattr("explanation.controller.ocr", lambda request: OcrResult(
        explanationId=request.explanationId, documents=[*REQUEST["documents"],
            {"fileId": 11, "pages": [{"page": 1, "text": " "}]}],
    ))
    with patch("explanation.review.httpx.post") as post:
        reply = client.post(ANALYZE_PATH, json=ANALYSIS_REQUEST | {"files": [*ANALYSIS_REQUEST["files"],
            {"fileId": 11, "storageKey": "explanation/22222222-2222-2222-2222-222222222222"}]})
    assert reply.status_code == 502
    post.assert_not_called()


@pytest.mark.parametrize("changes", [
    {"verdict": "승인"}, {"reason": " "}, {"evidence": []},
    {"evidence": [dict(CITE, fileId=11)]}, {"evidence": [dict(CITE, page=1)]},
    {"evidence": [dict(CITE, quote="200,000원")]}, {"evidence": [dict(CITE, quote="")]},
])
def test_invalid_finding(client, changes):
    with patch("explanation.review.httpx.post", return_value=reply([FINDING | changes])):
        result = client.post(PATH, json=REQUEST)
    assert result.status_code == 502
    assert result.json() == {"detail": "REVIEW_FAILED"}


@pytest.mark.parametrize("response", [reply([]), reply([FINDING], "length"), httpx.ReadTimeout("timeout")])
def test_model_failure(client, response):
    with patch("explanation.review.httpx.post", side_effect=[response]):
        assert client.post(PATH, json=REQUEST).status_code == 502


def test_no_model_call(client, monkeypatch):
    monkeypatch.delenv("EXPLANATION_LLM_URL")
    with patch("explanation.review.httpx.post") as post:
        assert client.post(PATH, json=REQUEST, headers={"X-Explanation-Token": "bad"}).status_code == 401
        assert client.post(PATH, json=REQUEST).status_code == 501
        post.assert_not_called()


@pytest.mark.parametrize("duplicate", ["file", "page"])
def test_ambiguous_source(client, duplicate):
    data = json.loads(json.dumps(REQUEST))
    doc = data["documents"][0]
    if duplicate == "file":
        data["documents"].append(doc)
    else:
        doc["pages"].append({"page": 2, "text": "다른 내용"})
    with patch("explanation.review.httpx.post") as post:
        assert client.post(PATH, json=data).status_code == 422
        post.assert_not_called()
