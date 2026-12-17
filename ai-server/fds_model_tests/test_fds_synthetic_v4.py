import unittest

import pandas as pd
from pandas.testing import assert_frame_equal

from fds_model.synthetic_v4 import HELD_OUT, development, perturb


class SyntheticV4Test(unittest.TestCase):
    def test_same_seed_factorial_pair_preserves_opposite_class(self):
        source, _ = development(3, "fixture", accounts=15, prevalence=.18)
        source["split"] = source.split.replace("validation", "train")
        ctrl, _ = perturb(source, 42, "paired")
        a, _ = perturb(source, 42, "paired", normal=True)
        b, _ = perturb(source, 42, "paired", anomaly=True)
        c, meta = perturb(source, 42, "paired", normal=True, anomaly=True)
        assert_frame_equal(c, perturb(source, 42, "paired", normal=True, anomaly=True)[0])
        assert_frame_equal(a.loc[a.target.eq(1)], ctrl.loc[ctrl.target.eq(1)])
        assert_frame_equal(b.loc[b.target.eq(0)], ctrl.loc[ctrl.target.eq(0)])
        assert_frame_equal(c.loc[c.target.eq(1)], b.loc[b.target.eq(1)])
        assert_frame_equal(c.loc[c.target.eq(0)], a.loc[a.target.eq(0)])
        self.assertEqual(source.target.sum(), c.target.sum())
        self.assertTrue(set(source.index).isdisjoint(c.index))
        self.assertFalse(meta.scenario_id.eq(HELD_OUT).any())
        self.assertNotIn("scenario_id", c)
        self.assertTrue(c.groupby("account_id").created_at.apply(lambda s: s.is_monotonic_increasing).all())

    def test_development_controls_positive_count(self):
        a, am = development(202, "dev-a", accounts=48, prevalence=.1)
        b, _ = development(411, "dev-b", accounts=48, prevalence=.2)
        self.assertTrue(set(a.index).isdisjoint(b.index))
        self.assertEqual(a.target.sum(), round(a.split.eq("validation").sum() * .1))
        self.assertEqual(b.target.sum(), round(b.split.eq("validation").sum() * .2))
        self.assertTrue(am.scenario_id.eq(HELD_OUT).any())
        self.assertTrue(pd.api.types.is_integer_dtype(a.amount))


if __name__ == "__main__":
    unittest.main()
