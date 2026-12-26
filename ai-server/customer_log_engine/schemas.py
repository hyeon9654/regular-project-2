"""Internal records. Objects containing input data deliberately have no field repr."""
from dataclasses import dataclass
from datetime import datetime, timedelta, timezone
from enum import StrEnum
from collections.abc import Callable

KST = timezone(timedelta(hours=9))


class Status(StrEnum):
    PASS = "PASS"
    FAIL = "FAIL"
    UNKNOWN = "UNKNOWN"
    NOT_AVAILABLE = "NOT_AVAILABLE"
    ERROR = "ERROR"


class Level(StrEnum):
    INFO = "INFO"
    LOW = "LOW"
    MEDIUM = "MEDIUM"
    HIGH = "HIGH"
    CRITICAL = "CRITICAL"


@dataclass(frozen=True, slots=True, repr=False)
class Transaction:
    request_no: str
    member_id: int
    account_id: int
    request_type: str
    amount: int
    at: datetime
    recipient_key: str | None


@dataclass(frozen=True, slots=True, repr=False)
class Event:
    at: datetime
    available_at: datetime
    transaction: Transaction | None = None
    processed_at: datetime | None = None
    mismatch: bool | None = None
    ip_key: str | None = None


@dataclass(frozen=True, slots=True, repr=False)
class Window:
    since: datetime
    as_of: datetime
    complete: bool
    events: tuple[Event, ...]
    excluded: int = 0


@dataclass(frozen=True, slots=True, repr=False)
class Inputs:
    current: Transaction
    windows: dict[str, Window]
    snapshots: dict[str, dict]
    ip_key: str | None


@dataclass(frozen=True, slots=True)
class Issue:
    field: str
    code: str


@dataclass(frozen=True, slots=True)
class Finding:
    status: Status
    reason: str
    failure_reason: str | None = None
    evidence: dict | None = None


@dataclass(frozen=True, slots=True)
class Rule:
    rule_id: str
    name: str
    category: str
    group: str
    fields: tuple[str, ...]
    check: Callable[..., Finding]
