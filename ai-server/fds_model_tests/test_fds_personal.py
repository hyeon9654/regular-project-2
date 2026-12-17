import unittest

import numpy as np
import pandas as pd

from fds_model.features import DEPOSIT, TRANSFER
from fds_model.personal import generate, padded_positions


class PersonalFeatureTest(unittest.TestCase):
    def test_same_time_account_isolation_and_recent_profile(self):
        d = pd.DataFrame({
            "request_id": ["01", "02", "03", "04", "05", "06"],
            "account_id": ["A", "A", "A", "A", "B", "A"],
            "amount": [10, 20, 500, 80, 9999, 30],
            "request_type": [TRANSFER, TRANSFER, DEPOSIT, TRANSFER, TRANSFER, TRANSFER],
            "to_account_no": ["01", "01", None, "02", "02", "01"],
            "created_at": pd.to_datetime([
                "2026-01-01 23:00", "2026-01-02 00:00", "2026-01-02 00:30",
                "2026-01-02 00:30", "2026-01-02 00:00", "2026-01-02 01:00",
            ]),
        }).set_index("request_id")
        result, ordered, start, stop, recipient = generate(d.sample(frac=1, random_state=5))
        current = result.loc["04"]
        self.assertEqual(current.history_count, 2)
        self.assertEqual(current.account_amount_median, 15)
        self.assertEqual(current.account_amount_percentile, 1)
        self.assertEqual(current.recipient_unseen, 1)
        self.assertEqual(current.prior_amount_7d, 30)
        self.assertEqual(result.loc["05", "history_count"], 0)
        self.assertAlmostEqual(result.loc["05", "hour_probability"], 1 / 24)
        self.assertTrue(np.isnan(result.loc["05", "amount_robust_zscore"]))
        self.assertTrue(np.isnan(result.loc["06", "previous_type_same"]))
        i = ordered.index.get_loc("04")
        idx, mask = padded_positions(start[i], stop[i], 4)
        np.testing.assert_array_equal(idx[~mask], [-1, -1])
        self.assertEqual(ordered.index[idx[mask]].tolist(), ["01", "02"])
        self.assertEqual(ordered.index[recipient[ordered.index.get_loc("06")]], "02")


if __name__ == "__main__":
    unittest.main()
