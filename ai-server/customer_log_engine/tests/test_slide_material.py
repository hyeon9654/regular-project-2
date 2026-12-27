"""The numbers quoted on slides must equal the stored results."""
import unittest

from customer_log_engine.examples.slide_cases import rows


class SlideCases(unittest.TestCase):
    def test_cases_shown_on_the_slide(self):
        found = [result for _, result in rows()]
        self.assertEqual(found[0], "신호 없음")
        self.assertEqual(found[1], "TX01·TX07 신호, 그룹 1개 (amount)")
        self.assertIn("그룹 3개 (amount, velocity, relationship)", found[2])
        self.assertIn("SPARSE", found[3])
        self.assertIn("FUTURE_LOG", found[4])


if __name__ == "__main__":
    unittest.main()
