"""Strict input boundary. No request values or untrusted field names in errors."""
from datetime import datetime, timezone
import math
import re

from .schemas import Event, Inputs, Issue, Transaction, Window

MAX_ID = 2**63 - 1
MAX_WON = 10**18 - 1
WINDOWS = ("history", "identity_checks", "accesses")
SNAPSHOTS = ("credential", "registration", "jwt")
CORE = {"request_no", "member_id", "account_id", "request_type", "amount"}
ISO = re.compile(r"\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d(?:\.\d{1,6})?(?:Z|[+-](?:[01]\d|2[0-3]):[0-5]\d)", re.ASCII)


class Invalid(ValueError):
    def __init__(self, path, code):
        self.issue = Issue(path, code)
        super().__init__(code)


def require(ok, path, code):
    if not ok:
        raise Invalid(path, code)


def fields(obj, path, required, optional=()):
    require(type(obj) is dict, path, "TYPE")
    for k in sorted(required):
        require(k in obj, f"{path}.{k}", "MISSING")
    require(not (obj.keys() - set(required) - set(optional)), path, "UNEXPECTED_FIELD")
    for k, v in obj.items():
        require(v is not None, f"{path}.{k}", "NULL")
        if type(v) is float:
            require(math.isfinite(v), f"{path}.{k}", "NON_FINITE")


def number(x, path, minimum=1, maximum=MAX_ID):
    require(type(x) is int, path, "INTEGER_REQUIRED")
    require(minimum <= x <= maximum, path, "OUT_OF_RANGE")
    return x


def instant(x, path):
    require(type(x) is str and ISO.fullmatch(x), path, "TIME_FORMAT")
    try:
        return datetime.fromisoformat(x).astimezone(timezone.utc)
    except (ValueError, OverflowError):
        raise Invalid(path, "TIME_FORMAT") from None


def opaque(x, prefix, path):
    require(type(x) is str and re.fullmatch(prefix + r"_[a-f0-9]{16,64}", x), path, "OPAQUE_KEY")
    return x


def owner(row, customer, path):
    member = number(row["member_id"], path + ".member_id")
    require(member == customer, path, "OWNER_MISMATCH")


def transaction(row, path, at):
    key = row["request_no"]
    require(type(key) is str and 0 < len(key) <= 30 and key == key.strip() and key.isprintable(),
            path + ".request_no", "REQUEST_FORMAT")
    member = number(row["member_id"], path + ".member_id")
    account = number(row["account_id"], path + ".account_id")
    kind = row["request_type"]
    require(kind in ("입금", "출금", "이체"), path, "REQUEST_TYPE")
    require((kind == "이체") == ("recipient_key" in row), path, "RECIPIENT_MISMATCH")
    recipient = opaque(row["recipient_key"], "cp", path) if kind == "이체" else None
    amount = row["amount"]
    if type(amount) is str:
        require(re.fullmatch("[0-9]{1,18}", amount), path + ".amount", "WON_FORMAT")
        amount = int(amount)
    return Transaction(key, member, account, kind, number(amount, path + ".amount", 1, MAX_WON), at, recipient)


def snapshot_time(obj, name, current, age):
    owner(obj, current.member_id, name)
    require(obj["trusted"] is True, name, "UNTRUSTED_SOURCE")
    stamp = instant(obj["as_of"], name + ".as_of")
    gap = (current.at - stamp).total_seconds()
    require(gap >= 0, name, "FUTURE_SNAPSHOT")
    require(gap <= age, name, "STALE_SNAPSHOT")
    return stamp


def window(obj, name, current, policy):
    fields(obj, name, {"member_id", "since", "as_of", "complete", "trusted", "events"})
    end = snapshot_time(obj, name, current, policy["max_snapshot_age_s"])
    start = instant(obj["since"], name + ".since")
    require(start < end, name, "BAD_INTERVAL")
    require(type(obj["complete"]) is bool and type(obj["events"]) is list, name, "TYPE")
    require(len(obj["events"]) <= policy["max_events"], name, "TOO_MANY")
    base = {"member_id", "created_at", "available_at"}
    seen, events = set(), []
    for i, row in enumerate(obj["events"]):
        path = f"{name}.events[{i}]"
        if name == "history":
            fields(row, path, base | CORE | {"processed_at", "status"}, {"recipient_key"})
            require(row["status"] == "완료", path, "NOT_COMPLETED")
        elif name == "identity_checks":
            fields(row, path, base | {"log_id", "action", "success"}, {"error_code"})
        else:
            fields(row, path, base | {"log_id", "ip_key"})
        owner(row, current.member_id, path)
        when = instant(row["created_at"], path + ".created_at")
        visible = instant(row["available_at"], path + ".available_at")
        require(when <= current.at and visible <= current.at, path, "FUTURE_LOG")
        require(start <= when <= visible <= end, path, "INCONSISTENT_TIME")
        if name == "history":
            tx = transaction(row, path, when)
            key = tx.request_no
            require(key != current.request_no, path, "CURRENT_REQUEST")
            processed = instant(row["processed_at"], path + ".processed_at")
            require(when <= processed <= visible, path, "PROCESS_ORDER")
            event = Event(when, visible, tx, processed)
        else:
            key = number(row["log_id"], path + ".log_id")
            if name == "identity_checks":
                codes = {"얼굴 확인": "FACE_NOT_SAME", "신분증 확인": "NOT_SAME_PERSON"}
                action, success = row["action"], row["success"]
                require(type(action) is str and action in codes and type(success) is bool, path, "AUDIT_EVENT")
                require(success == ("error_code" not in row), path, "AUDIT_CONSISTENCY")
                if not success:
                    code = row["error_code"]
                    require(type(code) is str and re.fullmatch("[A-Z0-9_]{1,50}", code), path, "ERROR_CODE")
                    require(code not in codes.values() or code == codes[action], path, "AUDIT_CONSISTENCY")
                # Rate limits and system errors do not establish identity success or mismatch.
                mismatch = False if success else (True if code == codes[action] else None)
                event = Event(when, visible, mismatch=mismatch)
            else:
                event = Event(when, visible, ip_key=opaque(row["ip_key"], "ip", path))
        require(key not in seen, path, "DUPLICATE")
        seen.add(key)
        events.append(event)
    return Window(start, end, obj["complete"], tuple(events))


def snapshot(obj, name, current, policy):
    required = {"member_id", "as_of", "trusted"}
    extra = {"credential": {"failed_count"}, "registration": {"created_at"},
             "jwt": {"issued_at", "expires_at", "verified"}}[name]
    fields(obj, name, required | extra)
    end = snapshot_time(obj, name, current, policy["max_snapshot_age_s"])
    if name == "credential":
        return {"failed_count": number(obj["failed_count"], name, 0, 2**31 - 1)}
    key = "created_at" if name == "registration" else "issued_at"
    stamp = instant(obj[key], name + "." + key)
    require(stamp <= end and stamp < current.at, name, "NOT_PRIOR")
    if name == "registration":
        return {key: stamp}
    require(obj["verified"] is True, name, "UNVERIFIED_CLAIMS")
    expiry = instant(obj["expires_at"], name + ".expires_at")
    require(expiry > stamp, name, "BAD_TTL")
    return {key: stamp, "expires_at": expiry}


def validate(payload, now, policy):
    """Reject the whole observation on the first violation. Omit unavailable feeds."""
    fields(payload, "input", {"request"}, WINDOWS + SNAPSHOTS)
    row = payload["request"]
    fields(row, "request", CORE | {"requested_at", "account_owner_id"}, {"recipient_key", "ip_key"})
    t = instant(row["requested_at"], "request.requested_at")
    require(isinstance(now, datetime) and now.utcoffset() is not None, "clock", "TIME_FORMAT")
    require(t <= now, "request.requested_at", "FUTURE_REQUEST")
    require(1900 <= t.year <= 9998, "request.requested_at", "TIME_RANGE")
    current = transaction(row, "request", t)
    owner(row, number(row["account_owner_id"], "request.account_owner_id"), "request")
    ip = opaque(row["ip_key"], "ip", "request") if "ip_key" in row else None
    windows = {k: window(payload[k], k, current, policy) for k in WINDOWS if k in payload}
    snapshots = {k: snapshot(payload[k], k, current, policy) for k in SNAPSHOTS if k in payload}
    return Inputs(current, windows, snapshots, ip)
