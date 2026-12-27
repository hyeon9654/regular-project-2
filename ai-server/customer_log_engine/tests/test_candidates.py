"""Candidates stay outside the reviewed result. Each limit is checked on both sides."""
import json
from pathlib import Path
from tempfile import TemporaryDirectory

from .support import Checks, NOW, iso
from .. import RuleEngine
from ..config import CANDIDATE
from ..examples.run_demo import history
from ..rules import RULES
from ..rules.candidates import CANDIDATES


class Candidates(Checks):
    def setUp(self):
        super().setUp()
        self.engine = RuleEngine(candidate_path=CANDIDATE)

    def candidate(self, key, expected):
        report = self.inspect([key])
        self.assertEqual(report["validation"]["status"], "PASS", report["validation"])
        self.assertEqual(report["rules"], [])
        result, = report["candidates"]["rules"]
        self.assertEqual(result["status"], expected, key)
        return result

    def test_off_by_default_and_never_in_signals(self):
        self.req.update(amount=10**7, recipient_key="cp_" + "b" * 16)
        plain, mixed = RuleEngine().inspect(self.data, now=NOW), self.inspect()
        self.assertIsNone(plain["candidates"])
        self.assertTrue(mixed["candidates"]["signals"])
        for key in ("rules", "signals", "combination", "quality", "profile"):
            self.assertEqual(plain[key], mixed[key])
        with self.assertRaises(ValueError):
            RuleEngine().inspect(self.data, now=NOW, only=["CD01"])
        self.assertFalse(RULES.keys() & CANDIDATES.keys())

    def test_config_is_strict(self):
        for edit in (lambda c: c.update(stage="experimental"), lambda c: c["rules"].pop("CD01"),
                     lambda c: c["rules"]["CD06"]["params"].update(min_share=1.1),
                     lambda c: c["rules"]["CD01"]["params"].update(ratio=1)):
            config = json.loads(CANDIDATE.read_text(encoding="utf8"))
            edit(config)
            with TemporaryDirectory(dir=Path(__file__).parent) as folder:
                path = Path(folder) / "candidate.json"
                path.write_text(json.dumps(config), encoding="utf8")
                with self.assertRaises(ValueError):
                    RuleEngine(candidate_path=path)

    def test_maximum(self):
        self.req["amount"] = 21000  # 14,000 x 1.5
        self.candidate("CD01", "FAIL")
        self.req["amount"] -= 1
        self.candidate("CD01", "PASS")

    def test_daily_total(self):
        self.req["amount"] = 42000 - self.rows[0]["amount"]  # 14,000 x 3 with yesterday's last block
        self.candidate("CD02", "FAIL")
        self.req["amount"] -= 1
        self.candidate("CD02", "PASS")

    def test_same_peer(self):
        self.rows.append(history(100, 3600))
        self.candidate("CD03", "PASS")
        self.rows.append(history(101, 60))
        self.candidate("CD03", "FAIL")

    def test_dormant(self):
        self.rows[:] = [history(i, (13 + i) * 86400) for i in range(1, 31)]
        self.candidate("CD04", "FAIL")
        self.rows.append(history(99, 14 * 86400 - 1))
        self.candidate("CD04", "PASS")

    def test_new_peer_amount(self):
        self.req["amount"] = 28000  # 90th percentile 14,000 x 2
        self.candidate("CD05", "PASS")
        self.req["recipient_key"] = "cp_" + "b" * 16
        self.candidate("CD05", "FAIL")
        self.req["amount"] -= 1
        self.candidate("CD05", "PASS")

    def test_pass_through(self):
        self.candidate("CD06", "PASS")
        deposit = history(100, 600, 10000)
        deposit["request_type"] = "입금"
        del deposit["recipient_key"]
        self.rows.append(deposit)
        self.req["amount"] = 8000
        self.candidate("CD06", "FAIL")
        self.req["amount"] = 7999
        self.candidate("CD06", "PASS")

    def test_accounts(self):
        self.rows.append({**history(100, 1800), "account_id": 9})
        self.candidate("CD07", "PASS")
        self.rows.append({**history(101, 60), "account_id": 10})
        self.candidate("CD07", "FAIL")
        self.candidate("CD08", "PASS")
        self.req["account_id"] = 11
        self.candidate("CD08", "FAIL")

    def test_missing_data_is_not_a_pass(self):
        self.rows.clear()
        for key in CANDIDATES:
            self.candidate(key, "UNKNOWN")
        del self.data["history"]
        for key in CANDIDATES:
            self.candidate(key, "NOT_AVAILABLE")

    def test_evidence_agrees(self):
        self.req.update(amount=10**7, account_id=11, recipient_key="cp_" + "b" * 16)
        for r in self.inspect()["candidates"]["rules"]:
            e = r["evidence"]
            if e:
                hit = e["observed"] >= e["threshold"] if e["sense"] == "AT_LEAST" else e["observed"] <= e["threshold"]
                self.assertEqual(hit, r["signal"], r["rule_id"])
            else:
                self.assertFalse(r["signal"])
