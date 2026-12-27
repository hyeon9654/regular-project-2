"""Profile values, explanations, data quality and combined signals added to the report."""
from collections import Counter
from contextlib import redirect_stderr, redirect_stdout
import io
import json
from pathlib import Path
from random import Random
from tempfile import TemporaryDirectory

from .support import Checks, NOW, iso, snapshot
from .test_access import access, check_log
from ..__main__ import main
from ..combination import combine
from ..customer_profile import describe, position, quantile
from ..examples.run_demo import example, feed, history
from ..examples.scenarios import SCENARIOS, run
from ..explain import GROUPS, PATTERNS, STATES, WARNINGS, explain, to_text
from ..rules import RULES
from ..rules.candidates import CANDIDATES
from ..strict_json import loads


def everything(data):
    """Supply every source the contract knows, so every implemented rule has something to check."""
    data["request"]["ip_key"] = "ip_" + "c" * 16
    data["identity_checks"] = feed([check_log(i, i * 100) for i in (1, 2, 3)])
    data["accesses"] = feed([access(1, 20, "b"), access(2, 500, "a")])
    data["credential"] = snapshot(failed_count=3)
    data["registration"] = snapshot(created_at=iso(300))
    data["jwt"] = snapshot(issued_at=iso(60), expires_at=iso(-600), verified=True)


class Profile(Checks):
    def test_quantiles_and_position(self):
        self.assertEqual([quantile([1, 2, 3, 4, 5], q) for q in (0, 0.25, 0.9, 1)], [1, 2, 4.6, 5])
        self.assertEqual(describe([7])["p90"], 7)
        self.assertIsNone(describe([]))
        self.assertIsNone(position(1, []))
        self.assertIsNone(position(9, [5, 5, 5])["robust_z"])
        self.assertEqual(position(4, [1, 2, 3, 4])["share_at_or_below"], 1)

    def test_daily_totals_only_look_back(self):
        self.rows[:] = [history(1, 86400, 100), history(2, 86401, 30), history(3, 2 * 86400, 5), history(4, 10, 7)]
        self.req["amount"] = 1000
        flow = self.inspect()["profile"]["outflow"]
        self.assertEqual(flow, {"last_24h_with_current": 1107, "prior_daily_max": 35, "prior_active_days": 1})

    def test_deposit_is_not_an_outflow(self):
        self.req["request_type"] = "입금"
        del self.req["recipient_key"]
        self.assertIsNone(self.inspect()["profile"]["outflow"])

    def test_cadence_and_accounts(self):
        self.rows[0]["account_id"] = 9
        profile = self.inspect()["profile"]
        self.assertEqual(profile["cadence"], {"since_last_s": 86400, "median_gap_s": 86400})
        self.assertEqual(profile["accounts"], {"used": 2, "current_count": 29})


class Evidence(Checks):
    def test_numbers_agree_with_every_signal(self):
        seen = set()
        for _, change, *_ in SCENARIOS:
            data = example()
            change(data)
            if data["request"]["requested_at"] == iso():
                everything(data)
            report = self.engine.inspect(data, now=NOW)
            self.assertEqual(report["validation"]["status"], "PASS")
            for r in report["rules"]:
                e = r["evidence"]
                self.assertEqual(e is not None, r["data_available"], r["rule_id"])
                if e:
                    hit = e["observed"] >= e["threshold"] if e["sense"] == "AT_LEAST" else e["observed"] <= e["threshold"]
                    self.assertEqual(hit, r["signal"], r["rule_id"])
                    seen.add(r["rule_id"])
        self.assertEqual(RULES.keys() - seen, {"AUTH03", "AUTH04", "SES03", "DEV02", "DEV03"})

    def test_scenarios(self):
        for name, expected, actual in run():
            with self.subTest(name):
                self.assertEqual(actual, expected)

    def test_combination_counts_groups_not_rules(self):
        signals = [{"group": "velocity", "level": "HIGH", "rules": ["TX02", "TX03", "TX08"]},
                   {"group": "relationship", "level": "LOW", "rules": ["TX06"]}]
        self.assertEqual(combine(signals), {"groups": 2, "material_groups": 1, "highest_level": "HIGH", "patterns": []})
        self.assertEqual(combine([])["highest_level"], None)
        self.req.update(amount=100000, recipient_key="cp_" + "b" * 16)
        everything(self.data)
        self.assertEqual(self.inspect()["combination"]["patterns"], ["NEW_PEER_AND_AMOUNT", "ACCESS_AND_PAYMENT"])

    def test_quality_separates_reasons(self):
        self.rows.append({**self.rows[0], "request_no": "copy"})
        same = history(500, 0)
        same.update(processed_at=iso(), available_at=iso())
        self.rows.append(same)
        quality = self.inspect()["quality"]
        self.assertEqual([(w["code"], w["count"]) for w in quality["warnings"]],
                         [("SAME_INSTANT_EXCLUDED", 1), ("POSSIBLE_DUPLICATE", 1)])
        self.assertEqual(quality["unresolved"]["SOURCE_ABSENT"], ["AUTH01"])
        self.assertEqual(quality["requested"], quality["checked"] + sum(map(len, quality["unresolved"].values())))

    def test_unseen_minutes_are_reported(self):
        self.data["history"].update(as_of=iso(100), since=iso(10 * 86400), complete=False)
        self.rows[:] = self.rows[:5]
        codes = [w["code"] for w in self.inspect()["quality"]["warnings"]]
        self.assertEqual(codes, ["INCOMPLETE", "UNOBSERVED_TAIL", "SHORT_OBSERVATION"])

    def test_explanations(self):
        self.assertIn("신호 없음", explain(self.inspect())["summary"])
        self.rows.clear()
        self.assertIn("정상이라는 뜻이 아님", explain(self.inspect())["summary"])
        self.req["amount"] = None
        text = to_text(self.inspect())
        self.assertIn("검사하지 않음", text)
        self.assertIn("확률", text)

    def test_every_code_has_text(self):
        groups = {r.group for r in [*RULES.values(), *CANDIDATES.values()]}
        self.assertEqual(groups, set(GROUPS))
        for _, change, *_ in SCENARIOS:
            data = example()
            change(data)
            if data["request"]["requested_at"] == iso():
                everything(data)
            report = self.engine.inspect(data, now=NOW)
            text = to_text(report)
            self.assertNotIn("cp_", text)
            self.assertNotIn("demo-A", text)
        self.assertEqual(len(PATTERNS), 4)
        self.assertEqual(len(STATES), 5)
        self.assertEqual(len(WARNINGS), 5)


class Robustness(Checks):
    def test_random_damage_is_rejected_not_raised(self):
        rng = Random(7)
        junk = [None, True, -1, 0, 2**70, 1.5, float("nan"), "", "x", "\ud800", [], {}, [[]], {"a": 1}, iso(-9), iso(5)]
        seen = Counter()
        for _ in range(3000):
            data = example()
            everything(data)
            data["history"]["events"] = data["history"]["events"][:4]
            node = data
            while True:
                key = rng.choice(list(node) if type(node) is dict else range(len(node)))
                if type(node[key]) in (dict, list) and node[key] and rng.random() < 0.85:
                    node = node[key]
                    continue
                if type(node) is dict and rng.random() < 0.2:
                    del node[key]
                else:
                    node[key] = rng.choice(junk)
                break
            report = self.engine.inspect(data, now=NOW)
            seen[report["validation"]["status"]] += 1
            self.assertNotIn("ERROR", [r["status"] for r in report["rules"]])
        self.assertEqual(seen["ERROR"], 0)
        self.assertGreater(seen["FAIL"], 1000)

    def test_ambiguous_json_is_refused(self):
        for raw in ('{"a":1,"a":2}', '{"a":NaN}', '[Infinity]', "{"):
            with self.assertRaises(ValueError):
                loads(raw)

    def test_command_line(self):
        with TemporaryDirectory(dir=Path(__file__).parent) as folder:
            path = Path(folder) / "input.json"
            path.write_text(json.dumps(self.data), encoding="utf8")

            def call(*args):
                out = io.TextIOWrapper(io.BytesIO(), encoding="utf8")
                with redirect_stdout(out):
                    code = main([str(path), "--now", iso(), *args])
                out.flush()
                return code, out.buffer.getvalue().decode("utf8")
            code, text = call()
            self.assertEqual((code, json.loads(text)["candidates"]), (0, None))
            code, text = call("--candidates")
            self.assertEqual(len(json.loads(text)["candidates"]["rules"]), len(CANDIDATES))
            self.assertIn("신호 없음", call("--text")[1])
            self.req["amount"] = -1
            path.write_text(json.dumps(self.data), encoding="utf8")
            self.assertEqual(call()[0], 2)
            path.write_text('{"private-marker":1,"private-marker":2}', encoding="utf8")
            errors = io.StringIO()
            with redirect_stderr(errors), self.assertRaises(SystemExit):
                main([str(path)])
            self.assertNotIn("private-marker", errors.getvalue())
