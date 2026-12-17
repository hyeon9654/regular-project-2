import unittest

import pandas as pd

from fds_model.training.fundamental_audit import bucket_values, conflict


class FundamentalAuditTest(unittest.TestCase):
    def test_exact_conflict_includes_missing_and_counts_minority(self):
        keys=pd.DataFrame({"amount":[10.,10.,10.,None,None,30.],"kind":["A","A","A","B","B","C"]})
        labels=pd.Series([0,0,1,1,0,1])
        result=conflict(keys,labels)
        self.assertEqual(result["mixed_signatures"],2)
        self.assertEqual(result["rows_in_mixed"],5)
        self.assertEqual(result["positives_in_mixed"],2)
        self.assertEqual(result["minority_rows"],2)

    def test_bucket_uses_distinct_missing_slot(self):
        data=pd.Series([-1,2,None,100])
        self.assertEqual(bucket_values(data,[0,3]).tolist(),[0,1,3,2])


if __name__=="__main__":
    unittest.main()
