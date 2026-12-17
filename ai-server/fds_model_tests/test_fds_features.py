import unittest

import numpy as np
import pandas as pd

from fds_model.features import COMPLETED, DEPOSIT, TRANSFER, compute_features
from fds_model.legacy import rebuild_legacy
from fds_model.training.audit import reference_features


class PointInTimeFeaturesTest(unittest.TestCase):
    def setUp(self):
        rows = [
            ("001", TRANSFER, 10, "0001", "2026-01-01 23:55:00", "2026-01-01 23:55:01", COMPLETED),
            ("001", TRANSFER, 30, "0002", "2026-01-02 00:00:00", "2026-01-02 00:05:00", COMPLETED),
            ("001", TRANSFER, 70, "0001", "2026-01-02 00:05:00", "2026-01-02 00:05:01", COMPLETED),
            ("001", TRANSFER, 90, "0002", "2026-01-02 00:05:00", "2026-01-02 00:05:01", COMPLETED),
            ("001", TRANSFER, 20, "0001", "2026-01-02 00:06:00", None, "rejected"),
            ("002", TRANSFER, 99, "0001", "2026-01-02 00:04:00", "2026-01-02 00:04:00", COMPLETED),
            ("001", DEPOSIT, 98, None, "2026-01-02 00:07:00", "2026-01-02 00:07:00", COMPLETED),
            ("001", TRANSFER, 100, "0009", "2026-04-01 23:55:00", None, "rejected"),
            ("001", TRANSFER, 100, "0009", "2026-04-02 01:00:00", None, "rejected"),
        ]
        self.rows = pd.DataFrame(rows, columns=["account_id", "request_type", "amount", "to_account_no",
                                                "created_at", "processed_at", "status"])
        for column in ("created_at", "processed_at"):
            self.rows[column] = pd.to_datetime(self.rows[column])
        self.values = compute_features(self.rows.sample(frac=1, random_state=44))

    def test_ties_delayed_completions_and_boundaries(self):
        a, b, c = (self.values.loc[i] for i in (2, 3, 4))
        self.assertEqual(a.time_since_last_transaction, 300)
        self.assertEqual(b.time_since_last_transaction, 300)
        self.assertEqual(a.transaction_count_10m, 2)
        self.assertEqual(a.transaction_amount_1h, 40)
        self.assertEqual(a.amount_max_3m, 10)
        self.assertEqual(a.amount_std_3m, 0)
        self.assertTrue(np.isnan(a.amount_zscore_3m))
        self.assertEqual(a.recipient_frequency_ratio, 1)
        self.assertEqual(b.recipient_frequency_ratio, 0)
        self.assertAlmostEqual(a.transaction_hour_deviation, 7.5 / 60)
        self.assertAlmostEqual(c.recipient_frequency_ratio, 0.5)
        self.assertAlmostEqual(c.amount_std_3m, np.sqrt(1000))
        self.assertEqual(self.values.loc[7, "amount_max_3m"], 90)
        self.assertTrue(np.isnan(self.values.loc[8, "amount_max_3m"]))

    def test_legacy_history_excludes_current_tied_and_pending_events(self):
        values = rebuild_legacy(self.rows.sample(frac=1, random_state=44))
        self.assertEqual(values.loc[2, "recent_count_1h"], 2)
        self.assertEqual(values.loc[3, "recent_count_1h"], 2)
        self.assertEqual(values.loc[2, "completed_count_3m"], 1)
        self.assertEqual(values.loc[2, "avg_amount_3m"], 10)
        self.assertEqual(values.loc[4, "completed_count_3m"], 4)
        self.assertEqual(values.loc[4, "same_recipient_amount_7d"], 80)
        self.assertEqual(values.loc[4, "unique_recipients_12h"], 2)
        self.assertTrue(np.isnan(values.loc[6, "last_deposit_amount"]))
        self.assertEqual(values.loc[7, "last_deposit_amount"], 98)

    def test_reference_and_no_history(self):
        for row_id, current in self.rows.iterrows():
            history = self.rows[self.rows.account_id.eq(current.account_id)]
            np.testing.assert_allclose(self.values.loc[row_id], reference_features(history, current), atol=1e-10)
        self.assertEqual(self.values.loc[5, "transaction_count_24h"], 0)
        self.assertTrue(np.isnan(self.values.loc[6, "recipient_frequency_ratio"]))
        self.assertTrue(np.isnan(self.values.loc[6, "amount_std_3m"]))


if __name__ == "__main__":
    unittest.main()

