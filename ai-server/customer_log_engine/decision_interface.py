"""Optional offline side-by-side evidence. Never calls FDS, adjusts a score or takes action."""
import math
import re


def _probability(value):
    return type(value) in (int, float) and 0 <= value <= 1 and math.isfinite(value)


def inspect_with_ai(engine, payload, prediction, *, now=None):
    """Bind only to a validated original request. Never echo IDs or extra model fields."""
    report = engine.inspect(payload, now=now)
    if report["validation"]["status"] != "PASS":
        return {"engine": report, "ai": None, "binding": "INVALID_INPUT"}
    if not isinstance(prediction, dict) or prediction.get("requestNo") != payload["request"]["request_no"]:
        raise ValueError("prediction request mismatch")
    score = prediction.get("riskScore")
    threshold = prediction.get("threshold")
    version = prediction.get("modelVersion")
    if not (_probability(score) and _probability(threshold) and 0 < threshold < 1
            and prediction.get("modelName") == "lightgbm" and prediction.get("status") == "evaluated"
            and type(version) is str and re.fullmatch(r"[A-Za-z0-9._-]{1,80}", version)
            and prediction.get("isAnomaly") is (score >= threshold)):
        raise ValueError("inconsistent FDS prediction")
    keys = ("riskScore", "threshold", "modelVersion", "modelName", "isAnomaly", "status")
    return {"engine": report, "ai": {k: prediction[k] for k in keys}, "binding": "MATCHED"}
