"""What the 2,000 row limit changes for a very active customer. Fictitious transactions only."""
from unittest import TestCase

from customer_log_engine.examples.run_demo import history

from .support import evaluate, shadow_payload

DAY = 86_400
LIMIT = 2_000


def active_customer(per_day, amount=13_000):
    """90 days with the same number of small transfers every day, oldest first."""
    gap = DAY // per_day
    rows = [history(i, i * gap, 12_000 + i % 3 * 1_000) for i in range(1, 90 * per_day)]
    payload = shadow_payload()
    payload["request"]["amount"] = amount
    payload["history"]["events"] = rows[::-1]
    return payload


def cut(payload, complete):
    events = payload["history"]["events"][-LIMIT:]
    return {**payload, "history": {**payload["history"], "events": events, "complete": complete}}


class HistoryLimitTest(TestCase):
    def test_cut_history_is_never_a_complete_profile(self):
        full = active_customer(40)
        self.assertGreater(len(full["history"]["events"]), LIMIT)
        whole, limited = evaluate(full), evaluate(cut(full, complete=False))
        self.assertEqual((whole["data"], whole["customerFinding"]), ("SUFFICIENT", "NO_SIGNAL"))
        self.assertEqual((limited["data"], limited["customerFinding"]), ("INSUFFICIENT", "UNDETERMINED"))
        self.assertEqual(limited["check"]["profile"], "INCOMPLETE")

    def test_large_amount_is_missed_but_not_called_normal(self):
        full = active_customer(40, amount=900_000)
        whole, limited = evaluate(full), evaluate(cut(full, complete=False))
        self.assertEqual(whole["customerFinding"], "SIGNAL")
        self.assertEqual(limited["customerFinding"], "UNDETERMINED")

    def test_even_repeats_within_minutes_are_held_back(self):
        """The engine trusts no rule on a cut history, although the newest rows are all there."""
        full = active_customer(40, amount=160_000)
        full["history"]["events"] += [history(9_000 + i, 70 - i * 15, 160_000, 3 + i) for i in range(4)]
        whole, limited = evaluate(full), evaluate(cut(full, complete=False))
        self.assertEqual(whole["customerFinding"], "SIGNAL")
        self.assertEqual({v for k, v in limited["check"]["ruleStatus"].items() if k.startswith("TX") and k != "TX10"},
                         {"UNKNOWN"})
        self.assertEqual(limited["customerFinding"], "UNDETERMINED")

    def test_the_limit_is_reached_at_about_22_transactions_a_day(self):
        self.assertLess(len(active_customer(22)["history"]["events"]), LIMIT)
        self.assertGreater(len(active_customer(23)["history"]["events"]), LIMIT)
