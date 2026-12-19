import json
from unittest.mock import Mock

import pytest

from explanation import controller, worker
from explanation.schemas import AnalyzeResult


def test_worker_reads_the_sorted_set_and_stores_analysis(monkeypatch):
    evidence = "explanation/12345678-1234-1234-1234-123456789abc"
    payload = json.dumps({"explanationId": 3, "narrative": "테스트",
                          "trade": {"requestType": "이체", "amount": "10", "requestedAt": "2026-12-18T12:00:00"},
                          "files": [{"fileId": 2, "storageKey": evidence}]})
    expected = AnalyzeResult(explanationId=3, modelVersion="model", promptVersion="v1", documentSummary="요약",
                             findings=[{"item": "증빙", "verdict": "확인불가", "reason": "확인 필요", "evidence": []}])
    analyze = Mock(return_value=expected)
    monkeypatch.setattr(controller, "analyze", analyze)
    redis = Mock()
    redis.eval.side_effect = [["3", payload], 1]

    assert worker.process_one(redis)
    assert analyze.call_args.args[0].files[0].storageKey == evidence
    claim, finish = [call.args for call in redis.eval.call_args_list]
    assert claim[2] == "ai:jobs:explanation:schedule"
    assert finish[2:5] == ("ai:jobs:explanation:schedule", "ai:jobs:explanation:job:3", "3")
    assert finish[5] == claim[4]
    assert finish[6] == "SUCCEEDED"
    assert json.loads(finish[7]) == expected.model_dump()


def test_invalid_payload_does_not_call_analysis(monkeypatch):
    analyze = Mock()
    monkeypatch.setattr(controller, "analyze", analyze)
    redis = Mock()
    redis.eval.side_effect = [["3", "{}"], 1]

    assert worker.process_one(redis)
    analyze.assert_not_called()
    assert redis.eval.call_args.args[6:8] == ("FAILED", "")


def test_sorted_set_job_finishes_and_removes_the_payload(monkeypatch):
    fakeredis = pytest.importorskip("fakeredis")
    redis = fakeredis.FakeRedis(decode_responses=True)
    assert redis.eval("return 1", 0) == 1
    evidence = "explanation/12345678-1234-1234-1234-123456789abc"
    payload = json.dumps({"explanationId": 3, "narrative": "테스트",
                          "trade": {"requestType": "이체", "amount": "10", "requestedAt": "2026-12-18T12:00:00"},
                          "files": [{"fileId": 2, "storageKey": evidence}]})
    expected = AnalyzeResult(explanationId=3, modelVersion="model", promptVersion="v1", documentSummary="요약",
                             findings=[{"item": "증빙", "verdict": "확인불가", "reason": "확인 필요", "evidence": []}])
    monkeypatch.setattr(controller, "analyze", Mock(return_value=expected))
    job = worker.JOB_PREFIX + "3"
    redis.hset(job, mapping={"status": "QUEUED", "payload": payload})
    redis.zadd(worker.SCHEDULE, {"3": 0})

    assert worker.process_one(redis)
    assert redis.hget(job, "status") == "SUCCEEDED"
    assert json.loads(redis.hget(job, "result")) == expected.model_dump()
    assert redis.hget(job, "payload") is None
    assert redis.zscore(worker.SCHEDULE, "3") is None
    assert 0 < redis.ttl(job) <= worker.RETENTION
