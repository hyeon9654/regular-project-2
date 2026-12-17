import unittest

import numpy as np

from fds_model.training.evaluation import at_threshold, min_fpr_threshold


class ThresholdTest(unittest.TestCase):
    def test_equal_fp_prefers_exact_match_for_matched_recall(self):
        labels = np.array([1, 1, 0, 1, 0])
        scores = np.array([0.9, 0.8, 0.7, 0.6, 0.5])
        self.assertEqual(min_fpr_threshold(labels, scores, 1, match_tp=True), 0.9)
        self.assertEqual(min_fpr_threshold(labels, scores, 1), 0.8)

    def test_equal_scores_move_together(self):
        labels = np.array([1, 0, 1, 0])
        scores = np.array([0.9, 0.8, 0.8, 0.5])
        threshold = min_fpr_threshold(labels, scores, 2)
        metrics = at_threshold(labels, scores, threshold)
        self.assertEqual((threshold, metrics["tp"], metrics["fp"]), (0.8, 2, 1))


if __name__ == "__main__":
    unittest.main()
