from datetime import datetime
from types import SimpleNamespace

import pytest
from fastapi.testclient import TestClient

from fds.detection import build_feature_row
from fds.schemas import PredictionRequest
from job_worker import predict
from start import app


def transaction(id, created, **values):
    return {
        "request_id": id, "account_id": 1, "request_type": "이체",
        "amount": 150_000, "to_account_no": "recipient-1",
        "created_at": created, "processed_at": None, "status": "처리중",
        **values,
    }


def test_http_and_worker_score_the_same_raw_transactions():
    payload = {
        "requestNo": "TEST-001",
        "current": transaction(4, "2026-12-16T10:00:00"),
        "history": [
            transaction(1, "2026-12-16T09:51:00", status="완료",
                        amount=100_000, processed_at="2026-12-16T09:52:00"),
            transaction(2, "2026-12-16T09:55:00", status="완료",
                        amount=200_000, processed_at="2026-12-16T10:01:00"),
            transaction(3, "2026-12-16T09:58:00", status="거절",
                        processed_at="2026-12-16T10:00:00"),
        ],
    }
    row = build_feature_row(PredictionRequest.model_validate(payload)).iloc[0]
    assert row.avg_amount_3m == 100_000
    assert row.same_recipient_count_7d == 1
    assert row.rejected_count_1h == 0
    assert row.transaction_count_10m == 3
    assert row.time_since_last_transaction == 120
    result = predict(payload)
    assert result["status"] == "evaluated"
    assert 0 <= result["riskScore"] <= 1
    with TestClient(app) as client:
        response = client.post("/predict", json=payload)
        assert response.status_code == 200
        assert response.json() == result


def test_score_with_no_history_and_reject_unrelated_history():
    current = transaction(1, datetime(2026, 12, 16, 10).isoformat())
    payload = {"requestNo": "TEST-002", "current": current, "history": []}
    assert predict(payload)["status"] == "evaluated"
    payload["history"] = [transaction(2, "2026-12-15T10:00:00", account_id=2)]
    with TestClient(app) as client:
        assert client.post("/predict", json=payload).status_code == 422


@pytest.mark.parametrize(("score", "level"), [
    (0.0, "NORMAL"),
    (0.6974496078110600, "NORMAL"),
    (0.6974496078110601, "LOW"),
    (0.7999999999999999, "LOW"),
    (0.80, "HIGH"),
    (1.0, "HIGH"),
])
def test_prediction_risk_level_boundaries(monkeypatch, score, level):
    monkeypatch.setattr("fds.service.load_model", lambda: SimpleNamespace(
        threshold=0.6974496078110601, score=lambda frame: score,
    ))
    result = predict({
        "requestNo": "TEST-LEVEL",
        "current": transaction(1, "2026-12-16T10:00:00"),
        "history": [],
    })
    assert result["riskLevel"] == level
    assert result["riskScore"] == score
    assert result["isSuspicious"] is (level != "NORMAL")
