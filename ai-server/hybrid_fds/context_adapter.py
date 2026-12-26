"""Bind a shadow job to its V2 result and translate both into the engine contract."""
import json
import math
from dataclasses import dataclass
from pathlib import Path

from customer_log_engine.strict_json import loads
from customer_log_engine.validators import Invalid, instant

MODEL_CONFIG = Path(__file__).resolve().parents[1] / "models" / "FINK_FDS_V2" / "config" / "model_config.json"
VERSION = 1
# Only sources with a confirmed origin. Every other rule stays NOT_AVAILABLE instead of being guessed.
SOURCES = {"history", "jwt"}
REQUIRED = {"version", "jobId", "customerSince", "request"}


class ContractError(ValueError):
    """Carries a fixed code only. Messages must never contain customer values."""

    def __init__(self, code):
        self.code = code
        super().__init__(code)


@dataclass(frozen=True)
class V2Reference:
    version: str
    threshold: float


def v2_reference(path=MODEL_CONFIG):
    """Read the saved cut-off that fds.model uses, without loading the model itself."""
    config = json.loads(path.read_text(encoding="utf-8"))
    name = config["recommended_model"]
    return V2Reference(name, config["models"][name]["detection_threshold_90pct"])


def parse_payload(raw, job_id):
    """Return the engine input. The observation never starts before the customer did."""
    try:
        payload = loads(raw)
    except (TypeError, ValueError):
        raise ContractError("PAYLOAD_FORMAT") from None
    if type(payload) is not dict or not REQUIRED <= payload.keys():
        raise ContractError("PAYLOAD_FORMAT")
    if type(payload["version"]) is not int or payload["version"] != VERSION:
        raise ContractError("PAYLOAD_VERSION")
    if payload["jobId"] != job_id:
        raise ContractError("JOB_ID_MISMATCH")
    if payload.keys() - REQUIRED - SOURCES:
        raise ContractError("UNSUPPORTED_SOURCE")
    request, history = payload["request"], payload.get("history")
    if type(request) is not dict or ("history" in payload and type(history) is not dict):
        raise ContractError("PAYLOAD_FORMAT")
    try:
        opened = instant(payload["customerSince"], "customerSince")
        if opened > instant(request.get("requested_at"), "request.requested_at"):
            raise ContractError("OBSERVATION_START")
        if history is not None and opened > instant(history.get("since"), "history.since"):
            # A fixed 90 day window would make a two day old customer look established.
            payload["history"] = {**history, "since": payload["customerSince"]}
    except Invalid:
        raise ContractError("TIME_FORMAT") from None
    return {key: payload[key] for key in ("request", *sorted(SOURCES)) if key in payload}


def v2_prediction(raw, request_no, reference):
    """Translate main's PredictionResult. Refuse a result of another request or another cut-off."""
    try:
        result = loads(raw)
        score, suspicious, level = result["riskScore"], result["isSuspicious"], result["riskLevel"]
        name, status = result["requestNo"], result["status"]
    except (TypeError, ValueError, KeyError):
        raise ContractError("V2_FORMAT") from None
    if type(name) is not str or name != request_no:
        raise ContractError("V2_REQUEST_MISMATCH")
    if (type(score) not in (int, float) or not math.isfinite(score) or not 0 <= score <= 1
            or type(suspicious) is not bool or level not in ("NORMAL", "LOW", "HIGH")
            or status != "evaluated" or suspicious != (score >= reference.threshold)
            or suspicious == (level == "NORMAL")):
        raise ContractError("V2_INCONSISTENT")
    return {"requestNo": name, "status": status, "riskScore": score, "isAnomaly": suspicious,
            "threshold": reference.threshold, "modelName": "lightgbm",
            "modelVersion": reference.version}, level
