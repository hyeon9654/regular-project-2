"""Fictitious jobs only. Reuses the engine's deterministic example."""
import json

from customer_log_engine.examples.run_demo import NOW, example, history, iso
from hybrid_fds.runtime import ShadowRuntime

JOB = "5f0c3f0e-6b1f-3b7e-9d55-0a4f5f6f7a81"
DAY = 86_400


def shadow_payload(job_id=JOB, since_days=400):
    return {"version": 1, "jobId": job_id, "customerSince": iso(since_days * DAY), **example()}


def v2_result(score=0.1, level="NORMAL", request_no="demo-A"):
    return {"requestNo": request_no, "status": "evaluated", "riskScore": score,
            "isSuspicious": level != "NORMAL", "riskLevel": level}


def evaluate(payload, result=None, runtime=None, now=NOW, job_id=JOB):
    return (runtime or ShadowRuntime()).evaluate(
        job_id, json.dumps(payload), json.dumps(result or v2_result()), now=now)
