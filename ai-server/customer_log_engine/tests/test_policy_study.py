from datetime import timedelta
from unittest import TestCase

import numpy as np
import pandas as pd

from .support import Checks
from ..config import CANDIDATE
from ..examples.run_demo import NOW
from ..policy_study.measure import GRID, label, measure, payload
from ..policy_study.policies import classify, fired_rules, load_policy
from ..policy_study.study import CD, TX, Data, ablation_rows, policies, tx06_policies
from ..rule_engine import RuleEngine
from ..rules import RULES

POLICY = load_policy()


class Classify(Checks):
    def test_one_cause_counts_once(self):
        self.assertEqual(classify({"TX01", "TX07", "TX09", "TX10"}, False, POLICY),
                         {"tier": "REFERENCE", "causes": ["amount"], "newPeer": None})
        self.assertEqual(classify({"TX02", "TX03", "TX04", "TX08"}, False, POLICY)["causes"], ["velocity"])

    def test_tiers(self):
        for fired, v2, tier, peer in ((set(), False, "NONE", None), ({"TX06"}, False, "REFERENCE", "REFERENCE"),
                                      ({"TX05"}, False, "REVIEW", None),
                                      ({"TX06", "TX01"}, False, "CRITICAL_CANDIDATE", "RAISED"),
                                      (set(), True, "V2_ALERT", None)):
            result = classify(fired, v2, POLICY)
            self.assertEqual((result["tier"], result["newPeer"]), (tier, peer))

    def test_candidates_need_a_name(self):
        self.req.update(amount=10**6, recipient_key="cp_" + "b" * 16)
        report = RuleEngine(candidate_path=CANDIDATE).inspect(self.data, now=NOW)
        self.assertEqual(fired_rules(report), {"TX01", "TX06"})
        self.assertEqual(fired_rules(report, {"CD01"}), {"TX01", "TX06", "CD01"})

    def test_policy_covers_every_payment_rule(self):
        self.assertTrue({k for k in RULES if k.startswith("TX")} | set(CD) <= POLICY["causes"].keys())


class Measure(TestCase):
    def test_same_result_as_the_engine_and_no_look_ahead(self):
        rng = np.random.default_rng(5)
        times = NOW - timedelta(days=60) + np.sort(rng.integers(0, 59 * 86400, 80)) * timedelta(seconds=1)
        kinds = rng.choice(["이체", "출금", "입금"], 80)
        frame = pd.DataFrame({"account": 1, "kind": kinds, "amount": rng.integers(1000, 10**6, 80),
                              "peer": np.where(kinds == "이체", rng.integers(0, 5, 80), -1), "at": times})
        frame["done"] = frame["at"] + timedelta(hours=3)
        items = list(frame.itertuples())
        engine = RuleEngine(candidate_path=CANDIDATE)
        for i in range(0, 80, 7):
            data = payload(items, i, items[0].at - timedelta(seconds=1))
            self.assertTrue(all(e["available_at"] < data["request"]["requested_at"] for e in data["history"]["events"]))
            row, report = measure(data, items[i].at), engine.inspect(data, now=items[i].at)
            for r in [r for r in report["rules"] if r["rule_id"].startswith("TX")] + report["candidates"]["rules"]:
                self.assertEqual(row[r["rule_id"]], {"FAIL": 1, "PASS": 0}.get(r["status"], -1), r["rule_id"])


class Study(TestCase):
    def data(self):
        frame = pd.DataFrame({"account": [1, 1, 2, 3, 4, 5], "kind": "이체", "amount": 1000, "y": [1, 1, 0, 0, 1, 0],
                              "scenario": "s", "v2": [0.9, 0.2, 0.8, 0.1, 0.3, 0.05], "state": "ESTABLISHED", "usual": 1.0})
        for name in [*TX, *CD, *(label(k, p) for k, g in GRID.items() for p in g)]:
            frame[name] = 0
        frame.loc[[1, 3], ["TX01", "TX06"]] = 1
        frame.loc[4, "TX06"] = 1
        frame.loc[5, ["TX01", "TX07"]] = 1
        return Data("t", frame, POLICY)

    def test_policy_counts(self):
        d = self.data()
        chosen = policies(d)
        self.assertEqual(chosen["P0"].tolist(), [True, False, True, False, False, False])
        self.assertEqual(chosen["P2"].tolist(), [True, True, True, True, False, False])
        m = d.metrics(chosen["P2"])
        self.assertEqual([m[k] for k in ("tp", "fp", "fn", "added_tp", "added_fp")], [2, 2, 1, 1, 1])
        self.assertEqual(chosen["P1"].tolist(), chosen["P0"].tolist())

    def test_new_peer_alone_moves_from_warning_to_reference(self):
        views = tx06_policies(self.data())
        self.assertEqual((views["A"] & ~views["B"]).tolist(), views["C_REFERENCE"].tolist())
        self.assertEqual(views["C_REFERENCE"].tolist(), [False] * 4 + [True, False])

    def test_lowered_model_control(self):
        d = self.data()
        control = d.lowered_v2(policies(d)["P2"])  # four alerts, two found
        low, high = control.pop("gain_95")
        self.assertEqual(control, {"same_alerts_tp": 3.0, "same_recall_fp": 1.0})
        self.assertLessEqual(low, high)

    def test_ablation_direction(self):
        rows = {(r["view"], r["change"], r["rule"]): r for r in ablation_rows(self.data())}
        self.assertEqual((rows["P2", "REMOVE", "TX06"]["delta_tp"], rows["P2", "REMOVE", "TX06"]["delta_fp"]), (-1, -1))
        self.assertEqual(rows["P2", "REMOVE", "TX07"]["delta_fp"], 0)
