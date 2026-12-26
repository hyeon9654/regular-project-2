"""Independent evidence report. No scoring policy or external I/O."""
from dataclasses import asdict
from datetime import datetime, timezone
from time import perf_counter_ns

from .combination import combine
from .config import DEFAULT, load_candidates, load_config
from .customer_profile import build_profile
from .log_filter import filter_logs
from .quality import assess
from .rules import RULES
from .rules.candidates import CANDIDATES
from .rules.common import Context
from .schemas import Finding, Status, Level
from .validators import Invalid, validate


def _result(rule, config, ctx):
    try:
        finding = rule.check(ctx, **config["params"])
    except Exception:
        # Exception text can include sensitive raw data.
        finding = Finding(Status.ERROR, "규칙 실행 실패", "RULE_EXCEPTION")
    hit = finding.status == Status.FAIL
    return {
        "rule_id": rule.rule_id, "name": rule.name, "category": rule.category,
        "status": finding.status.value, "risk_level": config["level"] if hit else Level.INFO.value,
        "signal": hit, "group": rule.group, "reason": finding.reason,
        "fields": list(rule.fields), "data_available": finding.status in (Status.PASS, Status.FAIL),
        "parameters": dict(config["params"]), "configured_level": config["level"],
        "failure_reason": finding.failure_reason, "evidence": finding.evidence,
    }


def _group(results):
    groups = {}
    priority = list(Level)
    for r in results:
        if not r["signal"]:
            continue
        g = groups.setdefault(r["group"], {"group": r["group"], "level": "INFO", "rules": []})
        g["rules"].append(r["rule_id"])
        if priority.index(r["risk_level"]) > priority.index(g["level"]):
            g["level"] = r["risk_level"]
    return list(groups.values())


class RuleEngine:
    def __init__(self, config_path=DEFAULT, candidate_path=None):
        """Candidates run only when their file is named. They are reported apart from signals."""
        self.config = load_config(config_path)
        self.candidates = {} if candidate_path is None else load_candidates(
            candidate_path, self.config["policy"])

    def inspect(self, payload, *, now=None, only=None):
        """now is a trusted clock injection for offline replay, not a payload field."""
        started = perf_counter_ns()
        chosen = [*RULES, *self.candidates] if only is None else list(dict.fromkeys(only))
        if not chosen or not set(chosen) <= RULES.keys() | self.candidates.keys():
            raise ValueError("unknown or empty rule selection")
        report = {"stage": self.config["stage"], "policy": dict(self.config["policy"]),
                  "validation": None, "profile": None,
                  "sources": {}, "rules": [], "signals": [], "disabled": [],
                  "combination": None, "quality": None,
                  "candidates": {"rules": [], "signals": []} if self.candidates else None}
        try:
            policy = self.config["policy"]
            clock = datetime.now(timezone.utc) if now is None else now
            parsed = validate(payload, clock, policy)
            data = filter_logs(parsed, policy["history_days"])
            profile = build_profile(data, policy)
        except Invalid as exc:
            report["validation"] = {"status": "FAIL", "issues": [asdict(exc.issue)]}
        except Exception:
            report["validation"] = {"status": "ERROR", "issues": [
                {"field": "input", "code": "PROCESSING_ERROR"}]}
        else:
            report["validation"] = {"status": "PASS", "issues": []}
            report["profile"] = profile
            for key, series in data.windows.items():
                report["sources"][key] = {
                    "complete": series.complete, "events": len(series.events),
                    "excluded": series.excluded, "age_s": (data.current.at - series.as_of).total_seconds(),
                }
            for key in data.snapshots:
                report["sources"][key] = {"available": True}
            context = Context(data, profile)
            for key in chosen:
                candidate = key not in RULES
                spec = self.candidates[key] if candidate else self.config["rules"][key]
                if not spec["enabled"]:
                    report["disabled"].append(key)
                    continue
                if candidate:
                    report["candidates"]["rules"].append(_result(CANDIDATES[key], spec, context))
                else:
                    report["rules"].append(_result(RULES[key], spec, context))
            report["signals"] = _group(report["rules"])
            report["combination"] = combine(report["signals"])
            report["quality"] = assess(parsed, profile, report["rules"], policy)
            if self.candidates:
                report["candidates"]["signals"] = _group(report["candidates"]["rules"])
        report["elapsed_ns"] = perf_counter_ns() - started
        return report
