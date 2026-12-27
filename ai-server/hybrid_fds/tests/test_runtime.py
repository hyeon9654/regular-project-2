import hashlib
import json
from pathlib import Path
from unittest import TestCase
from unittest.mock import Mock

from fds.model import MODEL_DIR, load_model
from fds.schemas import PredictionRequest
from fds.service import DEMO_HIGH_RISK_THRESHOLD, predict_transfer
from hybrid_fds.context_adapter import ContractError, v2_prediction, v2_reference
from hybrid_fds.runtime import ShadowRuntime

from .support import DAY, JOB, evaluate, history, iso, shadow_payload, v2_result


class V2ContractTest(TestCase):
    def test_saved_model_and_policy_are_unchanged(self):
        saved = (MODEL_DIR / "models" / "tuned_6.txt").read_bytes()
        self.assertEqual(hashlib.sha256(saved).hexdigest(),
                         "36610afbf69029bb8cf126d0df3fe70add65dd7625182893f719745ca7490cd1")
        self.assertEqual(v2_reference().threshold, load_model().threshold)
        self.assertEqual(v2_reference().threshold, 0.6974496078110601)
        self.assertEqual(DEMO_HIGH_RISK_THRESHOLD, 0.80)

    def test_real_prediction_is_accepted(self):
        current = dict(request_id=2, account_id=8, request_type="출금", amount=13000, to_account_no=None,
                       created_at="2026-12-01T12:00:00", processed_at=None, status="처리중")
        result = predict_transfer(PredictionRequest(requestNo="demo-A", current=current, history=[])).model_dump()
        self.assertEqual(evaluate(shadow_payload(), result)["state"], "COMPLETED")

    def test_all_levels_translate(self):
        for score, level, anomaly in ((0.1, "NORMAL", False), (0.7, "LOW", True), (0.9, "HIGH", True)):
            translated, kept = v2_prediction(json.dumps(v2_result(score, level)), "demo-A", v2_reference())
            self.assertEqual((translated["isAnomaly"], kept), (anomaly, level))

    def test_other_request_or_cut_off_is_refused(self):
        cases = [(v2_result(request_no="other"), "V2_REQUEST_MISMATCH"),
                 (v2_result(0.695, "LOW"), "V2_INCONSISTENT"),
                 ({**v2_result(), "riskLevel": "HIGH"}, "V2_INCONSISTENT"),
                 ({**v2_result(), "riskScore": True}, "V2_INCONSISTENT"),
                 ({"requestNo": "demo-A"}, "V2_FORMAT")]
        for result, code in cases:
            with self.subTest(code=code), self.assertRaises(ContractError) as caught:
                v2_prediction(json.dumps(result), "demo-A", v2_reference())
            self.assertEqual(caught.exception.code, code)


class RuntimeTest(TestCase):
    def setUp(self):
        self.data = shadow_payload()
        self.rows = self.data["history"]["events"]

    def invalid(self, code, **kwargs):
        outcome = evaluate(self.data, **kwargs)
        self.assertEqual((outcome["state"], outcome["reason"]), ("INVALID", code))
        self.assertNotIn("check", outcome)
        self.assertNotIn("customerFinding", outcome)

    def test_normal_customer(self):
        outcome = evaluate(self.data)
        self.assertEqual((outcome["state"], outcome["data"], outcome["customerFinding"]),
                         ("COMPLETED", "SUFFICIENT", "NO_SIGNAL"))

    def test_signal_does_not_change_v2(self):
        self.data["request"]["amount"] = 160000
        outcome = evaluate(self.data)
        self.assertEqual(outcome["customerFinding"], "SIGNAL")
        self.assertIn("TX01", outcome["check"]["personalRules"])
        self.assertEqual(outcome["v2"]["riskLevel"], "NORMAL")

    def test_missing_data_is_never_normal(self):
        self.rows.clear()
        outcome = evaluate(self.data)
        self.assertEqual((outcome["data"], outcome["customerFinding"]), ("INSUFFICIENT", "UNDETERMINED"))
        self.assertIsNone(outcome["check"]["level"])
        del self.data["history"]
        outcome = evaluate(self.data)
        self.assertEqual((outcome["data"], outcome["customerFinding"]), ("NOT_AVAILABLE", "UNDETERMINED"))
        self.assertIsNone(outcome["check"]["level"])

    def test_unconfirmed_sources_stay_unavailable(self):
        status = evaluate(self.data)["check"]["ruleStatus"]
        for rule in ("AUTH01", "AUTH02", "AUTH03", "AUTH04", "SES01", "SES02", "SES03",
                     "DEV01", "DEV02", "DEV03", "NET01"):
            self.assertEqual(status[rule], "NOT_AVAILABLE", rule)
        self.data["registration"] = {"member_id": 71}
        self.invalid("UNSUPPORTED_SOURCE")

    def test_new_customer_with_many_transfers_is_not_established(self):
        self.rows[:] = [history(i, i * 3600) for i in range(1, 13)]
        self.assertEqual(evaluate(self.data)["data"], "SUFFICIENT")  # what a fixed window would claim
        self.data["customerSince"] = iso(2 * DAY)
        outcome = evaluate(self.data)
        self.assertEqual((outcome["data"], outcome["check"]["profile"]), ("INSUFFICIENT", "SPARSE"))

    def test_observation_start_is_required_and_plausible(self):
        self.data["customerSince"] = iso(-1)
        self.invalid("OBSERVATION_START")
        self.data["customerSince"] = "2026-01-01"
        self.invalid("TIME_FORMAT")
        del self.data["customerSince"]
        self.invalid("PAYLOAD_FORMAT")

    def test_future_log_rejects_the_whole_input(self):
        self.rows.append(history(500, -60, amount=999_999_999))
        self.invalid("FUTURE_LOG")

    def test_same_instant_log_is_excluded(self):
        before = evaluate(self.data)
        same = history(500, 0, amount=999_999_999)
        same.update(processed_at=iso(), available_at=iso())
        self.rows.append(same)
        after = evaluate(self.data)
        before.pop("elapsedUs"), after.pop("elapsedUs")
        self.assertEqual(before, after)

    def test_job_id_mismatch(self):
        self.invalid("JOB_ID_MISMATCH", job_id="another")

    def test_foreign_owner_and_clock_skew(self):
        self.invalid("FUTURE_REQUEST", now=__import__("datetime").datetime.fromisoformat(iso(5)))
        self.data["request"]["account_owner_id"] = 72
        self.invalid("OWNER_MISMATCH")

    def test_malformed_payloads_do_not_raise(self):
        runtime = ShadowRuntime()
        for raw in ("", "[]", "{", "null", '{"version":1}', json.dumps({**self.data, "version": 2}),
                    json.dumps({**self.data, "request": []}), json.dumps({**self.data, "history": 3})):
            self.assertEqual(runtime.evaluate(JOB, raw, json.dumps(v2_result()))["state"], "INVALID")

    def test_records_contain_no_customer_values(self):
        self.data["request"].update(request_no="SECRET-REQ-77", member_id=7177, account_owner_id=7177,
                                    account_id=8842, amount=160001)
        for row in self.rows:
            row.update(member_id=7177, account_id=8842)
        self.data["history"]["member_id"] = 7177
        outcomes = [evaluate(self.data, v2_result(request_no="SECRET-REQ-77"))]
        self.assertEqual(outcomes[0]["state"], "COMPLETED")
        engine = Mock()
        engine.inspect.side_effect = RuntimeError("SECRET-REQ-77 7177")
        outcomes.append(evaluate(self.data, v2_result(request_no="SECRET-REQ-77"), ShadowRuntime(engine)))
        self.assertEqual((outcomes[1]["state"], outcomes[1]["reason"]), ("ERROR", "RuntimeError"))
        self.data["request"]["account_owner_id"] = 1
        outcomes.append(evaluate(self.data, v2_result(request_no="SECRET-REQ-77")))
        for outcome in outcomes:
            text = json.dumps({k: v for k, v in outcome.items() if k != "elapsedUs"})
            for secret in ("SECRET", "7177", "8842", "160001", "cp_", JOB):
                self.assertNotIn(secret, text)


class IsolationTest(TestCase):
    def test_team_code_does_not_know_the_shadow(self):
        root = Path(__file__).resolve().parents[2]
        for name in ("job_worker.py", "start.py", "controller.py", *(f"fds/{p.name}" for p in (root / "fds").glob("*.py"))):
            text = (root / name).read_text(encoding="utf-8")
            self.assertNotIn("hybrid_fds", text, name)
            self.assertNotIn("customer_log_engine", text, name)
