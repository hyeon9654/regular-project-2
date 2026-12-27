from copy import deepcopy
from dataclasses import replace
import json
from pathlib import Path
from tempfile import TemporaryDirectory
from unittest.mock import patch

from .support import Checks, NOW
from ..config import DEFAULT
from ..decision_interface import inspect_with_ai
from ..evaluation import evaluate
from ..rule_engine import RuleEngine
from ..rules import RULES


class EngineTest(Checks):
    def test_error_isolated_and_redacted(self):
        def broken(*args, **kwargs):
            raise RuntimeError("sensitive-marker")
        with patch.dict(RULES, {"TX01": replace(RULES["TX01"], check=broken)}):
            report = self.inspect(["TX01", "TX05"])
        self.assertEqual([x["status"] for x in report["rules"]], ["ERROR", "PASS"])
        self.assertNotIn("sensitive-marker", json.dumps(report))
        self.assertEqual(report["signals"], [])

    def test_internal_error_is_not_a_pass(self):
        with patch("customer_log_engine.rule_engine.build_profile", side_effect=RuntimeError):
            result = self.inspect()
        self.assertEqual(result["validation"]["status"], "ERROR")
        self.assertFalse(result["rules"])

    def test_raw_keys_omitted(self):
        self.req["ip_key"] = "ip_"+"a"*16
        old = deepcopy(self.data)
        report = self.inspect()
        raw = json.dumps(report, allow_nan=False)
        for k in ["recipient_key", "request_no", "ip_key"]:
            self.assertNotIn(self.req[k], raw)
        self.assertEqual(old, self.data)

    def test_independent_selection(self):
        self.assertEqual(len(self.inspect(["TX05", "TX05"])["rules"]), 1)
        with self.assertRaises(ValueError):
            self.inspect(["UNKNOWN_ID"])

    def configured(self, edit):
        config = json.loads(DEFAULT.read_text(encoding="utf8"))
        edit(config)
        with TemporaryDirectory(dir=Path(__file__).parent) as workspace:
            dest = Path(workspace) / "experiment.json"
            dest.write_text(json.dumps(config), encoding="utf8")
            return RuleEngine(dest)

    def test_toggle_and_risk_level(self):
        def edit(config):
            config["rules"]["TX01"]["enabled"] = False
            config["rules"]["TX07"]["level"] = "CRITICAL"
            config["rules"]["TX07"]["params"]["ratio"] = 2
        self.engine = self.configured(edit)
        self.req["amount"] = 26000
        report = self.inspect()
        self.assertEqual(report["disabled"], ["TX01"])
        self.assertEqual(report["signals"][0]["level"], "CRITICAL")

    def test_reject_policy_typos(self):
        for edit in [lambda c: c.update(stage="production"),
                     lambda c: c["rules"]["TX01"]["params"].update(ratio=float("nan")),
                     lambda c: c["rules"]["TX01"].update(enabled="false"),
                     lambda c: c["policy"].update(recent_days=100),
                     lambda c: c["rules"].pop("AUTH01")]:
            with self.assertRaises(ValueError):
                self.configured(edit)


def prediction():
    return dict(requestNo="demo-A", riskScore=0.231234567890123, threshold=0.4, isAnomaly=False,
                modelName="lightgbm", modelVersion="fixture", status="evaluated")


class Interface(Checks):
    def test_ai_and_signals_independent(self):
        ai = prediction()
        self.req["amount"] = 10**6
        combined = inspect_with_ai(self.engine, self.data, ai, now=NOW)
        self.assertEqual(combined["ai"]["riskScore"], ai["riskScore"])
        self.assertFalse(combined["ai"]["isAnomaly"])
        self.assertTrue(combined["engine"]["signals"])
        self.assertNotIn("requestNo", combined["ai"])

    def test_invalid_transaction_unbound(self):
        del self.req["amount"]
        report = inspect_with_ai(self.engine, self.data, prediction(), now=NOW)
        self.assertIsNone(report["ai"])
        self.assertEqual(report["binding"], "INVALID_INPUT")

    def test_inconsistent_or_mismatched_ai(self):
        for attrs in [dict(requestNo="other"), dict(riskScore=float("nan")),
                      dict(isAnomaly=True), dict(threshold=1.5), dict(modelName="other")]:
            with self.assertRaises(ValueError):
                inspect_with_ai(self.engine, self.data, {**prediction(), **attrs}, now=NOW)

    def pairs(self):
        return [dict(id=str(i), y=y, ml=ml, candidate=test, engine=self.inspect())
                for i,(y,ml,test) in enumerate([(1,.9,.8),(1,.6,.7),(0,.8,.5),(0,.1,.2)])]

    def test_offline_metric_math(self):
        stats = evaluate(self.pairs())
        self.assertTrue(stats["same_recall"])
        self.assertEqual(stats["ml"]["fp"], 1)
        self.assertEqual(stats["candidate"]["fn"], 0)
        self.assertEqual(stats["per_rule"]["TX01"]["normal_hits"], 0)
        self.assertEqual(stats["per_profile"]["ESTABLISHED"]["n"], 4)

    def test_ties_with_unequal_recall(self):
        pairs = self.pairs()
        pairs[1]["candidate"] = pairs[0]["candidate"]
        stats = evaluate(pairs, 0.5)
        self.assertFalse(stats["same_recall"])
        self.assertIsNone(stats["fp_reduction"])

    def test_ambiguous_or_incomplete_pairs(self):
        for changes in [dict(y=None), dict(id="1"), dict(candidate=float("inf"))]:
            pairs = self.pairs()
            pairs[0].update(changes)
            with self.assertRaises(ValueError):
                evaluate(pairs)
