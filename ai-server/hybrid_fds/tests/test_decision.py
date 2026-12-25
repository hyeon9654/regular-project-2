"""Absolute amount steps and combined groups. The V2 result is never changed."""
import json
from unittest import TestCase

from hybrid_fds.decision_engine import decide, policy

from .support import evaluate, shadow_payload, v2_result

PREDICTION = {"riskScore": 0.1, "threshold": 0.6974496078110601, "isAnomaly": False}


class AbsoluteAmountTest(TestCase):
    def test_each_step(self):
        for amount, level in ((99_999_999, None), (100_000_000, "MEDIUM"), (999_999_999, "MEDIUM"),
                              (1_000_000_000, "HIGH"), (4_999_999_999, "HIGH"), (5_000_000_000, "CRITICAL")):
            result = decide(policy(), PREDICTION, amount, None, "NOT_AVAILABLE")
            self.assertEqual(result["absoluteAmountLevel"], level, amount)

    def test_large_amounts_differ_without_history(self):
        payload = shadow_payload()
        payload["history"]["events"] = []
        seen = []
        for amount in (6_000_000, 6_000_000_000):
            payload["request"]["amount"] = amount
            check = evaluate(payload)["check"]
            seen.append((check["level"], check["absoluteAmountLevel"], check["evidenceStatus"]))
        self.assertEqual(seen, [(None, None, "UNKNOWN"), ("WARNING", "CRITICAL", "UNKNOWN")])

    def test_amount_rules_count_as_one_group(self):
        payload = shadow_payload()
        payload["request"]["amount"] = 6_000_000_000
        outcome = evaluate(payload)
        group, = outcome["check"]["groups"]
        self.assertEqual((group["rules"], group["level"]), (["TX01", "TX07", "TX10"], "CRITICAL"))
        self.assertEqual((outcome["check"]["reason"], outcome["v2"]["riskLevel"]), ("RULE_REVIEW", "NORMAL"))


class StoredEvidenceTest(TestCase):
    def test_strength_is_relative(self):
        payload = shadow_payload()
        payload["request"]["amount"] = 104_000
        outcome = evaluate(payload)
        self.assertEqual(outcome["evidence"]["toThreshold"], {"TX01": 2.0, "TX07": 2.67})
        self.assertNotIn("104000", json.dumps(outcome))
        self.assertEqual(outcome["evidence"]["checkedRules"], 9)

    def test_repeated_key_is_refused(self):
        from hybrid_fds.runtime import ShadowRuntime
        raw = json.dumps(shadow_payload())
        outcome = ShadowRuntime().evaluate("x", raw[:-1] + ',"version":1}', json.dumps(v2_result()))
        self.assertEqual((outcome["state"], outcome["reason"]), ("INVALID", "PAYLOAD_FORMAT"))
