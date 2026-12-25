from unittest import TestCase

import numpy as np
import pandas as pd

from ..personal_study.features import BEHAVIOUR, RULE_INPUTS
from ..personal_study.final import engine_score
from ..personal_study.train import ABLATION, BASE, Bench, INPUTS, PLAN, SAVED, difference
from ..policy_study.study import TX
from ..policy_study.worlds import SETTINGS


class Plan(TestCase):
    def test_no_customer_is_used_for_two_purposes(self):
        groups = [PLAN[k]["seeds"] for k in ("train", "dev", "calibration", "final")]
        groups += [SETTINGS["rule_evaluation"]["seeds"], [SETTINGS["practice_seed"]]]
        used = sum(groups, [])
        self.assertEqual(len(used), len(set(used)))
        self.assertEqual(PLAN["train"]["seeds"], PLAN["later"]["seeds"])
        self.assertLessEqual(PLAN["train"]["days"][1], PLAN["later"]["days"][0])

    def test_inputs_hold_no_label_or_scenario(self):
        for columns in {**INPUTS, **ABLATION}.values():
            self.assertEqual(len(columns), len(set(columns)))
            self.assertFalse(set(columns) & {"y", "target", "scenario", "unusual_time", "clock", "customer", "account", "day", "seed", "v2"})
        self.assertEqual(INPUTS["M4"], BASE + BEHAVIOUR + RULE_INPUTS)
        self.assertEqual({c.removeprefix("v2_") for c in BASE} | {"request_type"}, set(SAVED["features"]))


class Comparison(TestCase):
    def test_counts_at_equal_alerts_and_equal_recall(self):
        frame = pd.DataFrame({"y": [1, 0, 1, 0, 0, 1, 0, 0, 0, 0], "customer": list("aabbccddee")})
        bench, perfect, poor = Bench(frame, 50), np.array([9, 1, 8, 1, 1, 7, 1, 1, 1, 1.]), np.arange(10.)
        found = bench.at(perfect, .3, 1.0)
        self.assertEqual((found[0, 0], found[0, 1]), (3, 0))
        # Scores 9, 8 and 7 are normal requests. All ten are needed for the last anomaly.
        other = bench.at(poor, .3, 1.0)
        self.assertEqual((other[0, 0], other[0, 1]), (0, 7))
        self.assertEqual((difference(found, other)["more_tp"], difference(found, other)["more_fp"]), (3, -7))

    def test_equal_scores_share_their_alerts(self):
        frame = pd.DataFrame({"y": [1, 0, 0, 0], "customer": list("abcd")})
        self.assertEqual(Bench(frame, 0).at(np.zeros(4), .5, 1.0)[0, 0], .5)

    def test_one_rule_alone_does_not_change_the_v2_order(self):
        frame = pd.DataFrame(0, index=range(3), columns=TX).assign(v2=[.1, .2, .3])
        frame.loc[0, "TX05"] = 1
        frame.loc[1, ["TX01", "TX06"]] = 1
        np.testing.assert_allclose(engine_score(frame), [.1, .7, .3])
