import unittest

import pandas as pd
from pandas.testing import assert_frame_equal

from fds_model.mixing_v5 import account_selection, align_variant, mix
from fds_model.synthetic_v4 import development, perturb


class MixingV5Test(unittest.TestCase):
    def setUp(self):
        original,_=development(23,"fixture",accounts=40,prevalence=.12)
        original["split"]=original.split.replace("validation","train")
        self.original=original

    def test_whole_account_mixing_preserves_quotas(self):
        raw=self.original
        alternative,_=perturb(raw,42,"A-42",normal=True)
        variant=align_variant(raw,alternative,"A-42-42")
        selected=account_selection(raw,20,42)
        self.assertEqual(selected,account_selection(raw,20,42))
        result,flags=mix(raw,variant,selected)
        self.assertEqual(result.target.sum(),raw.target.sum())
        self.assertEqual(len(result),len(raw))
        assert_frame_equal(result.loc[~flags],raw.loc[~flags],check_dtype=False)
        assert_frame_equal(result.loc[flags],variant.loc[flags],check_dtype=False)
        self.assertTrue(flags.groupby(raw.account_id).nunique().eq(1).all())

    def test_rejects_label_drift(self):
        raw=self.original
        alternative,_=perturb(raw,42,"B-42",anomaly=True)
        at=alternative.index[alternative.target.eq(1)][0]
        alternative.loc[at,"target"]=0
        with self.assertRaises(AssertionError):
            align_variant(raw,alternative,"B-42-42")


if __name__=="__main__":
    unittest.main()
