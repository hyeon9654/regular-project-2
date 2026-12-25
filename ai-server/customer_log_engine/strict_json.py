"""JSON without silent repairs. A repeated key or NaN would hide which value was checked."""
import json


def unique(pairs):
    result = dict(pairs)
    if len(pairs) != len(result):
        raise ValueError("duplicate key")
    return result


def _constant(_):
    raise ValueError("non-finite number")


def loads(raw):
    return json.loads(raw, object_pairs_hook=unique, parse_constant=_constant)
