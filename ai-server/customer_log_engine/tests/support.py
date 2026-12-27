from unittest import TestCase
from ..examples.run_demo import NOW, example, iso
from .. import RuleEngine


class Checks(TestCase):
    def setUp(self):
        self.engine = RuleEngine()
        self.data = example()
        self.rows = self.data["history"]["events"]
        self.req = self.data["request"]

    def inspect(self, only=None):
        return self.engine.inspect(self.data, now=NOW, only=only)

    def status(self, key, expected):
        report = self.inspect([key])
        self.assertEqual(report["validation"]["status"], "PASS", report["validation"])
        result, = report["rules"]
        self.assertEqual(result["status"], expected)
        self.assertEqual(result["signal"], expected == "FAIL")
        return result

    def invalid(self, code):
        result = self.inspect()
        self.assertEqual(result["validation"]["status"], "FAIL")
        self.assertEqual(result["validation"]["issues"][0]["code"], code)
        self.assertEqual(result["rules"], [])
        self.assertEqual(result["signals"], [])
        self.assertIsNone(result["profile"])


def snapshot(**values):
    return {"trusted": True, "member_id": 71, "as_of": iso(), **values}
