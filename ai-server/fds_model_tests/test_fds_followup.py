import tempfile
import unittest
from pathlib import Path

import numpy as np
import pandas as pd

from fds_model.deep_data import EVENT_COLUMNS, FdsDataset, PERSONAL
from fds_model.training.followup_eval import operating_points, validate_predictions


class FollowupTest(unittest.TestCase):
    def test_batch_masks_same_time_and_train_only_scaling(self):
        with tempfile.TemporaryDirectory() as tmp:
            p = Path(tmp)
            events = pd.DataFrame([
                (10, 1, "transfer", np.nan, -1, 0, 0, "warmup"),
                (20, 2, "transfer", 1e-9, 0, 0, 1, "train"),
                (30, 2, "transfer", 1e-9, 0, 0, 1, "train"),
                (90, 3, "unknown", 1e-9, -1, 0, 3, "validation"),
                (70, 4, "unknown", np.nan, -1, 4, 4, "validation"),
            ], columns=EVENT_COLUMNS)
            identity = pd.DataFrame({"event_position": [1, 2, 3, 4], "request_id": ["01", "02", "03", "04"],
                                     "split": ["train", "train", "validation", "validation"]})
            queries = identity.drop(columns="request_id").assign(target=[0, 1, 1, 0])
            queries = queries.join(pd.DataFrame(0., index=queries.index, columns=PERSONAL))
            events.to_parquet(p / "sequence_events.parquet")
            queries.to_parquet(p / "sequence_queries.parquet")
            identity.to_csv(p / "identity.csv", index=False)
            d = FdsDataset(p, p / "identity.csv")
            result = d.batch(np.arange(4), 8)
            np.testing.assert_array_equal(result["observed_mask"].sum(axis=1), [1, 1, 3, 0])
            np.testing.assert_array_equal(result["current_type"], [2, 2, 1, 1])
            np.testing.assert_array_equal(result["request_id"], ["01", "02", "03", "04"])
            np.testing.assert_array_equal(result["current_continuous"][:, 7], [1, 1, 0, 0])
            self.assertAlmostEqual(d.amount_mean, np.log1p([20, 30]).mean())
            self.assertFalse(result["history_continuous"][~result["observed_mask"]].any())
            fitted = FdsDataset(p, p / "identity.csv", fit_before="1970-01-01 00:00:00.000000003")
            self.assertEqual(fitted.amount_mean, d.amount_mean)
            with self.assertRaises(ValueError):
                FdsDataset(p, p / "identity.csv", fit_before="1970-01-01 00:00:00.000000002")
            with self.assertRaises(ValueError):
                d.rows("test")
            events.loc[2, "history_stop"] = 2
            events.to_parquet(p / "sequence_events.parquet")
            with self.assertRaises(ValueError):
                FdsDataset(p, p / "identity.csv")

    def test_operating_points_respect_ties_and_manifest_ids(self):
        y = np.array([1, 0, 1, 0])
        score = np.array([.9, .7, .7, .1])
        self.assertEqual(operating_points(y, score, minimum_tp=2, fpr_cap=0), (.7, .9))
        ref = pd.DataFrame({"request_id": ["001", "002"], "target": [0, 1]})
        scores = pd.DataFrame({"request_id": ["002", "001"], "probability": [.9, .2]})
        merged = validate_predictions(ref, scores)
        np.testing.assert_array_equal(merged.probability, [.2, .9])
        with self.assertRaises(ValueError):
            validate_predictions(ref, scores.assign(request_id=["001", "001"]))
        with self.assertRaises(ValueError):
            validate_predictions(ref, scores.assign(probability=[.9, np.nan]))


if __name__ == "__main__":
    unittest.main()
