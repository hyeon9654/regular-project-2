"""Evaluate one shadow job. Pure computation without Redis, a database or the V2 model."""
from time import perf_counter_ns

from customer_log_engine import RuleEngine
from customer_log_engine.decision_interface import inspect_with_ai

from .context_adapter import ContractError, parse_payload, v2_prediction, v2_reference
from .decision_engine import decide, policy


def record(state, reason=None, **values):
    """Every stored record has this shape. States other than COMPLETED carry no finding."""
    return {"schema": 1, "mode": "shadow", "state": state, "reason": reason, **values}


def coverage(report):
    """Keep "not enough data" apart from "checked and nothing unusual"."""
    state = report["profile"]["state"]
    if state == "NOT_AVAILABLE":
        data = "NOT_AVAILABLE"
    else:
        data = "SUFFICIENT" if state == "ESTABLISHED" else "INSUFFICIENT"
    if report["signals"]:
        finding = "SIGNAL"
    elif data == "SUFFICIENT" and all(rule["status"] != "ERROR" for rule in report["rules"]):
        finding = "NO_SIGNAL"
    else:
        finding = "UNDETERMINED"
    return data, finding


def evidence(report):
    """Relative strength only. Amounts and other customer values stay out of the stored record."""
    ratios = {}
    for rule in report["rules"]:
        found = rule["evidence"]
        if rule["signal"] and found and found["sense"] == "AT_LEAST":
            ratios[rule["rule_id"]] = round(found["observed"] / found["threshold"], 2)
    return {"toThreshold": ratios, "patterns": report["combination"]["patterns"],
            # Excluding a log of the same instant is normal handling and must not change the record.
            "warnings": sorted({w["code"] for w in report["quality"]["warnings"]} - {"SAME_INSTANT_EXCLUDED"}),
            "checkedRules": report["quality"]["checked"]}


class ShadowRuntime:
    def __init__(self, engine=None, reference=None):
        self.engine = engine or RuleEngine()
        self.reference = reference or v2_reference()
        self.policy = policy()

    def evaluate(self, job_id, raw_payload, raw_result, *, now=None):
        started = perf_counter_ns()
        try:
            outcome = self._evaluate(job_id, raw_payload, raw_result, now)
        except ContractError as error:
            outcome = record("INVALID", error.code)
        except Exception as error:
            # The exception text can contain customer values. Keep the type only.
            outcome = record("ERROR", type(error).__name__)
        outcome["elapsedUs"] = (perf_counter_ns() - started) // 1000
        return outcome

    def _evaluate(self, job_id, raw_payload, raw_result, now):
        payload = parse_payload(raw_payload, job_id)
        prediction, level = v2_prediction(raw_result, payload["request"].get("request_no"), self.reference)
        report = inspect_with_ai(self.engine, payload, prediction, now=now)["engine"]
        validation = report["validation"]
        if validation["status"] != "PASS":
            # The engine rejects the whole input, for example when one log is in the future.
            return record("INVALID" if validation["status"] == "FAIL" else "ERROR",
                          validation["issues"][0]["code"])
        data, finding = coverage(report)
        amount = int(payload["request"]["amount"])
        return record("COMPLETED", data=data, customerFinding=finding,
                      v2={"riskLevel": level, "modelVersion": prediction["modelVersion"]},
                      evidence=evidence(report),
                      check=decide(self.policy, prediction, amount, report, "NOT_AVAILABLE"))
