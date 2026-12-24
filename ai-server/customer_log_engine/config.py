"""Load only explicitly experimental policies. Fail closed on typos and invalid limits."""
from inspect import signature
import json
import math
from pathlib import Path

from .rules import RULES
from .schemas import Level

DEFAULT = Path(__file__).with_name("experimental.json")


def _unique(pairs):
    result = dict(pairs)
    if len(pairs) != len(result):
        raise ValueError("duplicate config key")
    return result


def _check(ok):
    if not ok:
        raise ValueError("invalid experimental rule configuration")


def load_config(path=DEFAULT):
    config = json.loads(Path(path).read_text(encoding="utf-8-sig"), object_pairs_hook=_unique)
    _check(type(config) is dict and set(config) == {"stage", "policy", "rules"})
    _check(config["stage"] == "experimental")
    p = config["policy"]
    _check(type(p) is dict and set(p) == {"history_days", "profile_days", "min_history", "recent_days",
                                        "max_snapshot_age_s", "max_events"})
    _check(all(type(v) is int and 0 < v <= 1_000_000 for v in p.values()))
    _check(p["recent_days"] < p["profile_days"] <= p["history_days"] <= 3650)
    _check(type(config["rules"]) is dict and config["rules"].keys() == RULES.keys())
    for key, entry in config["rules"].items():
        _check(type(entry) is dict and set(entry) == {"enabled", "level", "params"})
        _check(type(entry["enabled"]) is bool and entry["level"] in list(Level))
        params = entry["params"]
        _check(type(params) is dict and set(params) == set(signature(RULES[key].check).parameters) - {"ctx"})
        for name, value in params.items():
            _check(type(value) in (int, float) and 0 < value <= 1_000_000_000 and math.isfinite(value))
            if name == "max_share":
                _check(value <= 1)
            elif name in ("ratio", "mad_multiple"):
                _check(value > 1)
            else:
                _check(type(value) is int)
                if name == "window_s":
                    _check(value <= p["history_days"] * 86400)
    return config
