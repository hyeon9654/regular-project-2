from .support import Checks, iso
from ..examples.run_demo import history


class Behavior(Checks):
    def test_usual_transfer(self):
        report = self.inspect()
        self.assertEqual(report["signals"], [])
        self.assertEqual(report["profile"]["support"], 30)
        self.assertEqual(report["profile"]["amount"]["median"], 13000)
        self.assertEqual(report["profile"]["current_pair"]["count"], 30)
        self.assertEqual(report["profile"]["hour_counts_kst"][12], 30)

    def test_large_personal(self):
        self.req["amount"] = 52000
        self.status("TX01", "FAIL")
        self.status("TX07", "FAIL")
        self.assertEqual(len(self.inspect()["signals"]), 1)
        self.req["amount"] -= 1
        self.status("TX01", "PASS")

    def test_unseen(self):
        self.req["recipient_key"] = "cp_" + "b"*16
        self.status("TX06", "FAIL")
        self.status("TX07", "UNKNOWN")

    def test_night_hour(self):
        self.req["requested_at"] = iso(11*3600)
        self.data["history"]["as_of"] = self.req["requested_at"]
        self.status("TX05", "FAIL")

    def test_regular_night_hour_across_midnight(self):
        # 23:00 local history, midnight request.
        for i, row in enumerate(self.rows):
            row.update(history(i, (i+1)*86400 + 13*3600))
        self.req["requested_at"] = iso(12*3600)
        self.data["history"]["as_of"] = self.req["requested_at"]
        self.status("TX05", "PASS")

    def test_multiple_signals(self):
        self.req.update(amount=1000000, recipient_key="cp_"+"a"*16)
        self.rows.extend(history(i+100, 60+i, 1000000, i+2) for i in range(4))
        signals = {s["group"]: s for s in self.inspect()["signals"]}
        self.assertEqual(set(signals), {"amount", "relationship", "velocity"})
        self.assertEqual(set(signals["velocity"]["rules"]), {"TX02", "TX03", "TX04", "TX08"})
        self.assertEqual(signals["velocity"]["level"], "HIGH")

    def test_drift(self):
        for row in self.rows[:7]:
            row["amount"] = 66000
        self.status("TX09", "FAIL")
        self.assertEqual(self.inspect()["profile"]["older"]["median"], 13000)

    def test_new_customer(self):
        self.rows.clear()
        self.assertEqual(self.inspect()["profile"]["state"], "NO_HISTORY")
        self.status("TX03", "UNKNOWN")
        self.status("TX06", "UNKNOWN")

    def test_no_history_feed(self):
        del self.data["history"]
        self.assertEqual(self.inspect()["profile"]["state"], "NOT_AVAILABLE")
        self.status("TX01", "NOT_AVAILABLE")

    def test_sparse_can_observe_burst(self):
        self.rows[:] = [history(i, 12*i+10, 13000) for i in range(3)]
        self.status("TX01", "UNKNOWN")
        self.status("TX02", "UNKNOWN")
        self.status("TX03", "FAIL")
        self.status("TX04", "FAIL")

    def test_incomplete_snapshot(self):
        self.data["history"]["complete"] = False
        self.status("TX05", "UNKNOWN")
        self.status("TX08", "UNKNOWN")

    def test_nontransfer_structure(self):
        del self.req["recipient_key"]
        for kind in ["입금", "출금"]:
            self.req["request_type"] = kind
            for key in ["TX04", "TX06", "TX07", "TX08"]:
                self.status(key, "NOT_AVAILABLE")
            self.status("TX01", "UNKNOWN")

    def test_equal_timestamp_excluded(self):
        for i, value in enumerate([0, 15]):
            e = history(500+i, 30)
            e.update(created_at=iso(value), processed_at=iso(), available_at=iso())
            self.rows.append(e)
        report = self.inspect()
        self.assertEqual(report["sources"]["history"]["excluded"], 2)
        self.assertEqual(report["profile"]["support"], 30)

    def test_time_window(self):
        self.data["history"]["since"] = iso(150*86400)
        self.rows.extend([history(800, 90*86400), history(801, 90*86400+1)])
        self.rows[0]["available_at"] = iso()
        self.assertEqual(self.inspect()["profile"]["support"], 31)
        before = self.inspect()
        self.rows.reverse()
        self.assertEqual(self.inspect()["rules"], before["rules"])
        self.assertEqual(self.inspect()["profile"], before["profile"])
