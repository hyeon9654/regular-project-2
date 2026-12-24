from dataclasses import dataclass
from datetime import timedelta
from ..schemas import Finding, Inputs, Status


def outcome(trigger, reason):
    return Finding(Status.FAIL if trigger else Status.PASS, reason)


def missing(reason):
    return Finding(Status.NOT_AVAILABLE, "미수집 또는 적용 불가", reason)


def unknown(reason):
    return Finding(Status.UNKNOWN, "판정 보류", reason)


@dataclass(frozen=True, repr=False)
class Context:
    data: Inputs
    profile: dict

    @property
    def current(self):
        return self.data.current

    def coverage(self, source, seconds):
        stream = self.data.windows.get(source)
        if stream is None:
            return missing("SOURCE_ABSENT")
        if not stream.complete:
            return unknown("INCOMPLETE_WINDOW")
        if stream.since > self.current.at - timedelta(seconds=seconds):
            return unknown("SHORT_WINDOW")
        if stream.as_of <= self.current.at - timedelta(seconds=seconds):
            return unknown("STALE_WINDOW")
        if not stream.events:
            return unknown("NO_HISTORY")
        return None

    def established(self):
        state = self.profile["state"]
        if state == "NOT_AVAILABLE":
            return missing("SOURCE_ABSENT")
        if state != "ESTABLISHED":
            return unknown(state)
        return None

    def recent(self, source, seconds):
        cutoff = self.current.at - timedelta(seconds=seconds)
        return [e for e in self.data.windows[source].events if e.at >= cutoff]
