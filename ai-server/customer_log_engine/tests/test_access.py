from .support import Checks, snapshot, iso
from ..examples.run_demo import feed


def check_log(i, sec, code="FACE_NOT_SAME"):
    result = {"member_id": 71, "log_id": i, "created_at": iso(sec),
              "available_at": iso(sec-1), "action": "얼굴 확인", "success": code is None}
    if code is not None:
        result["error_code"] = code
    return result


def access(i, sec, key):
    return {"member_id": 71, "log_id": i, "created_at": iso(sec),
            "available_at": iso(sec-1), "ip_key": "ip_" + key * 16}


class Access(Checks):
    def test_repeated_identity_failure(self):
        self.data["identity_checks"] = feed([check_log(i, i*100) for i in (1, 2, 3)])
        self.status("AUTH01", "FAIL")
        self.status("AUTH03", "NOT_AVAILABLE")

    def test_system_errors_not_authentication_failure(self):
        self.data["identity_checks"] = feed([check_log(1, 20), check_log(2, 70),
                                           check_log(3, 80, "INTERNAL_ERROR"), check_log(4, 90, None)])
        self.status("AUTH01", "PASS")

    def test_only_technical_errors_are_inconclusive(self):
        self.data["identity_checks"] = feed([check_log(1, 20, "INTERNAL_ERROR")])
        self.status("AUTH01", "UNKNOWN")

    def test_mismatched_audit_action(self):
        self.data["identity_checks"] = feed([check_log(1, 30, "NOT_SAME_PERSON")])
        self.invalid("AUDIT_CONSISTENCY")

    def test_multiple_pin_failures(self):
        self.data["credential"] = snapshot(failed_count=3)
        self.status("AUTH02", "FAIL")
        self.data["credential"]["failed_count"] = 0
        self.status("AUTH02", "PASS")
        self.status("AUTH03", "NOT_AVAILABLE")

    def test_no_claims(self):
        self.status("SES01", "NOT_AVAILABLE")
        self.status("SES02", "NOT_AVAILABLE")

    def test_recent_verified_issue(self):
        self.data["jwt"] = snapshot(issued_at=iso(60), expires_at=iso(-600), verified=True)
        self.status("SES01", "FAIL")
        self.status("SES02", "PASS")
        self.status("SES03", "NOT_AVAILABLE")

    def test_expired_observation(self):
        self.data["jwt"] = snapshot(issued_at=iso(900), expires_at=iso(), verified=True)
        self.status("SES02", "FAIL")
        self.status("SES01", "UNKNOWN")

    def test_unverified(self):
        self.data["jwt"] = snapshot(issued_at=iso(5), expires_at=iso(-5), verified=False)
        self.invalid("UNVERIFIED_CLAIMS")

    def test_invalid_time_order(self):
        self.data["jwt"] = snapshot(issued_at=iso(10), expires_at=iso(20), verified=True)
        self.invalid("BAD_TTL")
        self.data["jwt"]["issued_at"] = iso()
        self.invalid("NOT_PRIOR")

    def test_registration_never_implies_new_device_login(self):
        self.data["registration"] = snapshot(created_at=iso(300))
        self.status("DEV01", "FAIL")
        self.status("DEV02", "NOT_AVAILABLE")
        self.status("DEV03", "NOT_AVAILABLE")
        self.status("AUTH04", "NOT_AVAILABLE")

    def test_ip_change(self):
        self.req["ip_key"] = "ip_"+"c"*16
        self.data["accesses"] = feed([access(1, 20, "b"), access(2, 500, "a")])
        self.status("NET01", "FAIL")
        self.req["ip_key"] = "ip_"+"b"*16
        self.status("NET01", "PASS")

    def test_ambiguous_ip_order(self):
        self.req["ip_key"] = "ip_"+"c"*16
        self.data["accesses"] = feed([access(1, 20, "b"), access(2, 20, "a")])
        self.status("NET01", "UNKNOWN")

    def test_absent_ip(self):
        self.data["accesses"] = feed([])
        self.status("NET01", "NOT_AVAILABLE")
        self.req["ip_key"] = "ip_"+"c"*16
        self.status("NET01", "UNKNOWN")

    def test_absent_audit_records(self):
        self.data["identity_checks"] = feed([])
        self.status("AUTH01", "UNKNOWN")

    def test_duplicate_access(self):
        self.data["accesses"] = feed([access(1, 20, "b"), access(1, 60, "a")])
        self.invalid("DUPLICATE")
