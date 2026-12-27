from .support import Checks
from ..examples.run_demo import NOW, example
from ..research_evaluation import compare


class Compare(Checks):
    def population(self):
        self.req.update(amount=13000)
        quiet = self.inspect()
        self.req.update(amount=10**6)
        amount = self.inspect()
        spec = [(1, True, quiet), (1, False, amount), (0, False, quiet), (0, True, amount), (0, False, quiet)]
        return [dict(id=i, customer=i, y=y, v2=v2, report=r, segments=["S"] if i < 2 else [])
                for i, (y, v2, r) in enumerate(spec)]

    def test_counts_match_hand_calculation(self):
        result = compare(self.population())
        whole = result["segments"]["ALL"]
        self.assertEqual([whole["V2"][k] for k in ("tp", "fp", "fn", "tn")], [1, 1, 1, 2])
        self.assertEqual([whole["ENGINE_MATERIAL"][k] for k in ("tp", "fp", "fn", "tn")], [1, 1, 1, 2])
        self.assertEqual([whole["ENGINE_MULTIPLE"][k] for k in ("tp", "fp", "fn", "tn")], [0, 0, 2, 3])
        self.assertIsNone(whole["ENGINE_MULTIPLE"]["precision"])
        self.assertEqual(result["segments"]["S"]["V2"]["recall"], 0.5)
        self.assertEqual(result["rules"]["TX01"]["fp"], 1)
        self.assertEqual(result["patterns"]["NEW_PEER_AND_AMOUNT"]["fn"], 2)
        self.assertEqual(result["rules"]["AUTH01"]["undetermined"], 5)

    def test_intervals_are_reproducible_and_paired(self):
        first, second = (compare(self.population(), repeats=50, seed=3)["interval_95"] for _ in range(2))
        self.assertEqual(first, second)
        self.assertIn("recall_minus_baseline", first["ENGINE_ANY"])
        self.assertNotIn("recall_minus_baseline", first["V2"])

    def test_unusable_population_is_refused(self):
        for change in (dict(id=1), dict(y=None), dict(v2=None), dict(report=self.failed())):
            rows = self.population()
            rows[0].update(change)
            with self.assertRaises(ValueError):
                compare(rows)
        with self.assertRaises(ValueError):
            compare([r for r in self.population() if r["y"]])

    def failed(self):
        data = example()
        data["request"]["amount"] = -1
        return self.engine.inspect(data, now=NOW)
