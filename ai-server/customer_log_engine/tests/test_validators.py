import json
from .support import Checks, iso, snapshot


class TestValidation(Checks):
    def test_missing(self):
        del self.req["member_id"]
        self.invalid("MISSING")

    def test_null(self):
        self.req["amount"] = None
        self.invalid("NULL")

    def test_nonfinite(self):
        for amount in [float("inf"), float("-inf"), float("nan")]:
            with self.subTest(amount=amount):
                self.req["amount"] = amount
                self.invalid("NON_FINITE")

    def test_types(self):
        for value in [0.5, True, 2.0, [], {}]:
            self.req["amount"] = value
            self.invalid("INTEGER_REQUIRED")

    def test_amount_format(self):
        for value in ["", "1e3", "1.0", "+1", "９", " 1", "1,000", "4"*19]:
            self.req["amount"] = value
            self.invalid("WON_FORMAT")

    def test_amount_bounds(self):
        for value in [0, -1, 10**18]:
            self.req["amount"] = value
            self.invalid("OUT_OF_RANGE")
        for value in ["1", 1, 10**18-1, "9"*18]:
            self.req["amount"] = value
            self.assertEqual(self.inspect()["validation"]["status"], "PASS")

    def test_member_id(self):
        for value in ["71", True, 1.0]:
            self.req["member_id"] = value
            self.invalid("INTEGER_REQUIRED")
        for value in [0, -1, 2**63]:
            self.req["member_id"] = value
            self.invalid("OUT_OF_RANGE")

    def test_bad_times(self):
        for value in ["2026-01-13", "2026-01-13T03:00:00", "2026-02-30T00:00:00Z",
                      "2026-01-13T03:00:00+00:66", 0]:
            self.req["requested_at"] = value
            self.invalid("TIME_FORMAT")

    def test_future_request(self):
        self.req["requested_at"] = iso(-1)
        self.invalid("FUTURE_REQUEST")

    def test_future_event_and_late_arrival(self):
        self.rows[0]["available_at"] = iso(-1)
        self.invalid("FUTURE_LOG")
        self.rows[0]["created_at"] = iso(-2)
        self.invalid("FUTURE_LOG")

    def test_history_duplicate(self):
        self.rows.append(dict(self.rows[1]))
        self.invalid("DUPLICATE")

    def test_embedded_current(self):
        self.rows[0]["request_no"] = self.req["request_no"]
        self.invalid("CURRENT_REQUEST")

    def test_mixed_owner(self):
        self.rows[1]["member_id"] += 1
        self.invalid("OWNER_MISMATCH")

    def test_account_owner(self):
        self.req["account_owner_id"] = 92
        self.invalid("OWNER_MISMATCH")

    def test_secondary_sources_owner(self):
        self.data["credential"] = snapshot(failed_count=3, member_id=80)
        self.invalid("OWNER_MISMATCH")

    def test_bad_recipient(self):
        self.req["request_type"] = "출금"
        self.invalid("RECIPIENT_MISMATCH")
        self.req["request_type"] = "이체"
        self.req["recipient_key"] = "unmasked"
        self.invalid("OPAQUE_KEY")

    def test_untrusted_history(self):
        self.data["history"]["trusted"] = False
        self.invalid("UNTRUSTED_SOURCE")

    def test_stale_source(self):
        self.data["history"]["as_of"] = iso(121)
        self.invalid("STALE_SNAPSHOT")

    def test_bad_processed_time(self):
        self.rows[0]["processed_at"] = iso(86401)
        self.invalid("PROCESS_ORDER")

    def test_unfinished_history(self):
        self.rows[0]["status"] = "처리중"
        self.invalid("NOT_COMPLETED")

    def test_bad_coverage(self):
        self.data["history"]["since"] = iso(3600)
        self.invalid("INCONSISTENT_TIME")

    def test_unexpected_fields_and_redaction(self):
        for name in ["y", "is_anomaly", "password", "token", "otp", "to_account_no", "status"]:
            self.req[name] = "private-marker"
            self.invalid("UNEXPECTED_FIELD")
            self.assertNotIn("private-marker", json.dumps(self.inspect()))
            del self.req[name]

    def test_malformed_root(self):
        self.data = []
        self.invalid("TYPE")
