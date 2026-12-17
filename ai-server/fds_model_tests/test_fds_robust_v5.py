import unittest

import numpy as np
import pandas as pd

from fds_model.features import DEPOSIT, TRANSFER
from fds_model.robust_v5 import fit_priors, novel_events, smooth


class Phase2RobustTest(unittest.TestCase):
    def test_separate_novel_generator(self):
        first, meta=novel_events(accounts=100)
        second,_=novel_events(accounts=100)
        pd.testing.assert_frame_equal(first,second)
        self.assertTrue(first.index.is_unique)
        self.assertFalse(first.loc[first.split.eq("warmup"),"target"].any())
        self.assertEqual(meta.loc[first.target.eq(1),"scenario"].nunique(),3)
        self.assertEqual((first.processed_at<first.created_at).sum(),0)

    def test_smoothing_cold_start_and_typed_prior(self):
        training=pd.DataFrame({"request_type":[DEPOSIT,TRANSFER],"amount":[100,400],
                               "created_at":pd.to_datetime(["2026-01-01 08:00","2026-01-01 09:00"])})
        requests=training.assign(count_3m=[0,8],avg_amount_3m=[np.nan,200],history_count=[0,8],
                                 hour_frequency=[0,4])
        prior=fit_priors(training,typed=True)
        result=smooth(requests,prior)
        self.assertEqual(result.smoothed_amount_ratio.iloc[0],1)
        self.assertAlmostEqual(result.smoothed_amount_ratio.iloc[1],400/300)
        self.assertEqual(result.profile_confidence.tolist(),[0,.5])
        self.assertTrue(np.isfinite(result.smoothed_hour_rarity).all())


if __name__=="__main__":
    unittest.main()
