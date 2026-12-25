"""Load only explicitly experimental policies. Fail closed on typos and invalid limits."""
from inspect import signature
import json
import math
from pathlib import Path

from .rules import RULES
from .rules.candidates import CANDIDATES
from .schemas import Level
from .strict_json import unique

DEFAULT = Path(__file__).with_name("experimental.json")
CANDIDATE = Path(__file__).with_name("candidate_rules.json")


def _check(ok):
    if not ok:
        raise ValueError("invalid experimental rule configuration")


def _read(path):
    return json.loads(Path(path).read_text(encoding="utf-8-sig"), object_pairs_hook=unique)


def _rules(entries, registry, history_days):
    _check(type(entries) is dict and entries.keys() == registry.keys())
    for key, entry in entries.items():
        _check(type(entry) is dict and set(entry) == {"enabled", "level", "params"})
        _check(type(entry["enabled"]) is bool and entry["level"] in list(Level))
        params = entry["params"]
        _check(type(params) is dict and set(params) == set(signature(registry[key].check).parameters) - {"ctx"})
        for name, value in params.items():
            _check(type(value) in (int, float) and 0 < value <= 1_000_000_000 and math.isfinite(value))
            if name in ("max_share", "min_share"):
                _check(value <= 1)
            elif name in ("ratio", "mad_multiple"):
                _check(value > 1)
            else:
                _check(type(value) is int)
                if name == "window_s":
                    _check(value <= history_days * 86400)


def load_candidates(path, policy):
    """A separate file and stage, so a candidate can not enter the reviewed rules by a typo."""
    config = _read(path)
    _check(type(config) is dict and set(config) == {"stage", "rules"} and config["stage"] == "candidate")
    _rules(config["rules"], CANDIDATES, policy["history_days"])
    return config["rules"]


def load_config(path=DEFAULT):
    config = _read(path)
    _check(type(config) is dict and set(config) == {"stage", "policy", "rules"})
    _check(config["stage"] == "experimental")
    p = config["policy"]
    _check(type(p) is dict and set(p) == {"history_days", "profile_days", "min_history", "recent_days",
                                        "max_snapshot_age_s", "max_events"})
    _check(all(type(v) is int and 0 < v <= 1_000_000 for v in p.values()))
    _check(p["recent_days"] < p["profile_days"] <= p["history_days"] <= 3650)
    _rules(config["rules"], RULES, p["history_days"])
    return config
