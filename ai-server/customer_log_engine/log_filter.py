"""Cut off every series at the original request, never at worker execution time."""
from dataclasses import replace
from datetime import timedelta

from .schemas import Inputs, Window


def filter_logs(inputs: Inputs, days: int) -> Inputs:
    t0 = inputs.current.at
    lower = t0 - timedelta(days=days)
    windows = {}
    for name, source in inputs.windows.items():
        kept = [
            e for e in source.events
            if lower <= e.at < t0 and e.available_at <= t0
            and (e.processed_at is None or e.processed_at < t0)
        ]
        kept.sort(key=lambda e: e.at)
        windows[name] = Window(max(lower, source.since), source.as_of, source.complete,
                               tuple(kept), len(source.events) - len(kept))
    return replace(inputs, windows=windows)
