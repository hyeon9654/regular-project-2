"""Compare rules and policies on measured data: python -m customer_log_engine.policy_study.study <folder> <output>

The folder holds <name>.parquet files written by measure.py. The output holds aggregates only.
"""
import argparse
from concurrent.futures import ProcessPoolExecutor
from itertools import combinations
import json
from pathlib import Path

import numpy as np
import pandas as pd

from ..config import CANDIDATE, load_candidates, load_config
from ..rules import RULES
from ..rules.candidates import CANDIDATES
from .policies import classify, load_policy

CONFIG = load_config()
LEVELS = {**{k: v["level"] for k, v in CONFIG["rules"].items()},
          **{k: v["level"] for k, v in load_candidates(CANDIDATE, CONFIG["policy"]).items()}}
TX = [k for k in RULES if k.startswith("TX")]
CD = [k for k in CANDIDATES if k not in ("CD07", "CD08")]  # one account per customer: not measurable
V2_THRESHOLD = 0.6974496078110601
ABSOLUTE = 100_000_000
REPEATS = 1000


class Data:
    def __init__(self, name, frame, policy, repeats=REPEATS):
        self.name, self.frame, self.policy = name, frame, policy
        self.y = frame.y.to_numpy(int)
        self.has_v2 = frame.v2.notna().all()
        self.v2 = (frame.v2 >= V2_THRESHOLD).to_numpy()
        self.hit = {k: (frame[k] == 1).to_numpy() for k in frame if k[:2] in ("TX", "CD")}
        self.hit["TX10"] = (frame.amount >= ABSOLUTE).to_numpy()
        _, self.account = np.unique(frame.account, return_inverse=True)
        n = self.account.max() + 1
        self.weights = np.random.default_rng(20261225).multinomial(n, np.full(n, 1 / n), repeats)

    def any(self, rules):
        return np.logical_or.reduce([self.hit[r] for r in rules]) if rules else np.zeros(len(self.y), bool)

    def causes(self, rules):
        """Number of independent causes. Rules that share a cause count once."""
        groups = {}
        for r in rules:
            groups.setdefault(self.policy["causes"][r], []).append(r)
        return sum(self.any(g).astype(int) for g in groups.values())

    def totals(self, mask):
        return self.weights @ np.bincount(self.account, mask, self.weights.shape[1])

    def metrics(self, flag, where=None):
        where = np.ones(len(self.y), bool) if where is None else where
        p, n = where & (self.y == 1), where & (self.y == 0)
        tp, fp, positives, negatives = (int(x.sum()) for x in (flag & p, flag & n, p, n))
        ratio = lambda a, b: a / b if b else None
        row = {"n": int(where.sum()), "positives": positives, "tp": tp, "fp": fp, "fn": positives - tp,
               "recall": ratio(tp, positives), "precision": ratio(tp, tp + fp), "fpr": ratio(fp, negatives),
               "f1": ratio(2 * tp, 2 * tp + fp + positives - tp),
               "lift": ratio(tp * where.sum(), (tp + fp) * positives) if tp + fp and positives else None}
        t, f, a, b = (self.totals(x) for x in (flag & p, flag & n, p, n))
        for key, top, bottom in (("recall", t, a), ("precision", t, t + f), ("fpr", f, b)):
            values = top[bottom > 0] / bottom[bottom > 0]
            row[key + "_95"] = [float(x) for x in np.quantile(values, (0.025, 0.975))] if len(values) else None
        if self.has_v2:
            new = flag & ~self.v2
            row.update(added_tp=int((new & p).sum()), added_fp=int((new & n).sum()))
            row["added_precision"] = ratio(row["added_tp"], row["added_tp"] + row["added_fp"])
        return row

    def lowered_v2(self, flag):
        """Control: the same model with a lower cut-off. Tied scores enter as an expected share."""
        order = self.frame.assign(y=self.y).groupby("v2").y.agg(["sum", "size"]).sort_index(ascending=False)
        tp, size = np.r_[0, order["sum"].cumsum()], np.r_[0, order["size"].cumsum()]
        count, found = int(flag.sum()), int((flag & (self.y == 1)).sum())
        same_count = float(np.interp(count, size, tp))
        # Fewest alerts that reach each count. Later cut-offs with the same count only add false alarms.
        reached, first = np.unique(tp, return_index=True)
        needed = float(np.interp(found, reached, size[first])) if found else 0.0
        return {"same_alerts_tp": round(same_count, 1), "same_recall_fp": round(needed - found, 1),
                "gain_95": self.gain(flag)}

    def gain(self, flag):
        """Interval of (found by the policy) - (found by the lowered model with as many alerts)."""
        _, block = np.unique(-self.frame.v2.to_numpy(), return_inverse=True)
        values = []
        for weights in self.weights:
            w = weights[self.account]
            size, tp = (np.r_[0, np.cumsum(np.bincount(block, x))] for x in (w, w * self.y))
            values.append((w * flag * self.y).sum() - np.interp((w * flag).sum(), size, tp))
        return [float(x) for x in np.quantile(values, (0.025, 0.975))]


def rule_rows(d):
    base = d.any(TX) | d.v2
    for r in [*TX, "TX10", *CD]:
        others = d.any([x for x in [*TX, "TX10", *CD] if x != r])
        flag = d.hit[r]
        row = {"rule": r, "cause": d.policy["causes"][r], **d.metrics(flag),
               "undetermined": int((d.frame[r] == -1).sum()) if r != "TX10" else 0,
               "only_this_rule_tp": int((flag & ~others & (d.y == 1)).sum()),
               "only_this_rule_fp": int((flag & ~others & (d.y == 0)).sum()),
               "overlap_with_others": float((flag & others).sum() / flag.sum()) if flag.any() else None}
        if r in CD:
            row.update({"after_tx_v2_" + k: v for k, v in d.metrics(flag & ~base).items() if k in ("tp", "fp", "lift")})
        yield row


def sweep_rows(d):
    base = d.any(TX) | d.v2
    for name in d.hit:
        if "|" in name:
            rule, params = name.split("|")
            left = d.metrics(d.hit[name] & ~base)
            passed = left["tp"] >= 5 and (left["lift"] or 0) >= 2
            yield {"rule": rule, "params": params, **d.metrics(d.hit[name]), "after_tx_v2_tp": left["tp"],
                   "after_tx_v2_fp": left["fp"], "after_tx_v2_lift": left["lift"], "passes": passed}


def policies(d):
    """name -> flagged requests. P0-P3 need the V2 score."""
    rules = [*TX, "TX10"]
    material = [r for r in rules if r == "TX10" or LEVELS[r] in ("MEDIUM", "HIGH", "CRITICAL")]
    level_groups = [[r for r in material if g == ("amount" if r == "TX10" else RULES[r].group)]
                    for g in ("amount", "velocity", "relationship", "clock")]
    current = (d.frame.state == "ESTABLISHED").to_numpy() & (sum(d.any(g).astype(int) for g in level_groups) >= 2)
    compound = d.causes(rules) >= d.policy["min_causes"]
    result = {"P1": current, "P2": compound, "P2_THREE_CAUSES": d.causes(rules) >= 3,
              "P2_WITH_CD": d.causes(rules + CD) >= d.policy["min_causes"],
              "P3_CHECK_ALL": compound | d.any(material), "P3_CHECK_TX05": compound | d.any(d.policy["review_rules"]),
              "POST_HOC_TX05_ONLY": d.any(["TX05"])}
    return {"P0": d.v2, **{k: v | d.v2 for k, v in result.items()}} if d.has_v2 else result


def tx06_policies(d):
    others = d.any([r for r in [*TX, "TX10"] if r != "TX06"])
    return {"A": d.hit["TX06"] | others, "B": others, "C": others,
            "C_RAISED": d.hit["TX06"] & others, "C_REFERENCE": d.hit["TX06"] & ~others}


def amount_policies(d):
    relative = d.any(["TX01", "TX07"])
    behaviour = d.any(["TX02", "TX03", "TX04", "TX05", "TX06", "TX08"])
    amount = d.frame.amount.to_numpy()
    result = {"RELATIVE": relative, "RELATIVE_AND_BEHAVIOUR": relative & behaviour}
    for won in (1_000_000_000, 100_000_000, 10_000_000, 5_000_000, 3_025_000):
        high = amount >= won
        result |= {f"ABS_{won}": high, f"ABS_{won}_OR_RELATIVE": high | relative,
                   f"ABS_{won}_AND_RELATIVE": high & relative, f"ABS_{won}_AND_BEHAVIOUR": high & behaviour}
    return result


def ablation_rows(d):
    rules = [*TX, "TX10"]
    views = {"ANY": lambda r: d.any(r), "P2": lambda r: d.causes(r) >= d.policy["min_causes"]}
    for view, build in views.items():
        full = build(rules) | d.v2
        for change, r, flag in [*(("REMOVE", r, build([x for x in rules if x != r])) for r in rules),
                                *(("ADD", r, build([*rules, r])) for r in CD), ("ADD", "ALL_CD", build(rules + CD))]:
            flag = flag | d.v2
            delta = {k: int((flag & (d.y == v)).sum() - (full & (d.y == v)).sum()) for k, v in (("tp", 1), ("fp", 0))}
            yield {"view": view, "change": change, "rule": r, "delta_tp": delta["tp"], "delta_fp": delta["fp"],
                   "precision_of_change": delta["tp"] / sum(delta.values()) if sum(delta.values()) else None}


def segments(d):
    low, high = d.policy["usual_amount_won"]
    usual, amount = d.frame.usual.to_numpy(float), d.frame.amount.to_numpy()
    result = {"PROFILE_" + s: (d.frame.state == s).to_numpy() for s in ("ESTABLISHED", "SPARSE", "NO_HISTORY")}
    result |= {"KIND_" + k: (d.frame.kind == k).to_numpy() for k in ("이체", "출금", "입금")}
    result |= {"USUAL_LOW": usual <= low, "USUAL_MIDDLE": (usual > low) & (usual < high), "USUAL_HIGH": usual >= high,
               "AMOUNT_OVER_3025000": amount > 3_025_000}
    return {k: v for k, v in result.items() if v.any()}


def tidy(rows, name):
    out = []
    for row in rows:
        row = {"dataset": name, **row}
        for key in [k for k in row if k.endswith("_95")]:
            row[key + "_low"], row[key + "_high"] = row.pop(key) or (None, None)
        out.append(row)
    return out


def analyse(d):
    tables = {"rules": list(rule_rows(d)), "sweep": list(sweep_rows(d)), "ablation": list(ablation_rows(d))}
    chosen = policies(d)
    tables["critical"] = [{"policy": k, **d.metrics(f), **(d.lowered_v2(f) if d.has_v2 else {})} for k, f in chosen.items()]
    tables["tx06"] = [{"policy": k, "with_v2": v, **d.metrics(f | d.v2 if v else f)}
                      for k, f in tx06_policies(d).items() for v in ((False, True) if d.has_v2 else (False,))]
    tables["amount"] = [{"policy": k, "segment": s, **d.metrics(f, w)} for k, f in amount_policies(d).items()
                        for s, w in {"ALL": None, **{s: w for s, w in segments(d).items() if s.startswith("USUAL")}}.items()]
    tables["segments"] = [{"policy": k, "segment": s, **d.metrics(f, w)} for k, f in chosen.items()
                          for s, w in segments(d).items()]
    tables["segments"] += [{"policy": r, "segment": s, **d.metrics(d.hit[r], w)} for r in CD for s, w in segments(d).items()]
    tables["scenarios"] = [{"policy": k, "scenario": s, "positives": int(m.sum()), "tp": int((f & m).sum())}
                           for k, f in chosen.items() for s in sorted(set(d.frame.scenario[d.y == 1]))
                           for m in [(d.frame.scenario == s).to_numpy() & (d.y == 1)]]
    tables["overlap"] = [{"rule_a": a, "rule_b": b, "both": int((d.hit[a] & d.hit[b]).sum()),
                          "jaccard": float((d.hit[a] & d.hit[b]).sum() / (d.hit[a] | d.hit[b]).sum())}
                         for a, b in combinations([*TX, *CD], 2) if (d.hit[a] & d.hit[b]).any()]
    check_single_implementation(d)
    return {k: tidy(v, d.name) for k, v in tables.items()}


def check_single_implementation(d):
    """classify() is what a reader would reuse. It must agree with the table on every request."""
    names = [*TX, "TX10"]
    hits = np.column_stack([d.hit[r] for r in names])
    expected = policies(d)["P2"] & ~d.v2
    for i in range(len(d.y)):
        fired = {names[j] for j in np.flatnonzero(hits[i])}
        if (classify(fired, bool(d.v2[i]), d.policy)["tier"] == "CRITICAL_CANDIDATE") != expected[i]:
            raise AssertionError("policy implementations differ")


def run(path):
    d = Data(path.stem, pd.read_parquet(path), load_policy())
    summary = {"requests": len(d.y), "positives": int(d.y.sum()), "accounts": int(d.account.max() + 1),
               "states": d.frame.state.value_counts().to_dict(), "max_amount": int(d.frame.amount.max()),
               "at_least_100m_won": int(d.hit["TX10"].sum()), "v2_applied": bool(d.has_v2)}
    return d.name, summary, analyse(d)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("folder", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--only", nargs="*")
    args = parser.parse_args()
    tables, summary = {}, {}
    paths = [p for p in sorted(args.folder.glob("*.parquet")) if not args.only or p.stem in args.only]
    with ProcessPoolExecutor(min(4, len(paths))) as pool:
        for dataset, facts, parts in pool.map(run, paths):
            summary[dataset] = facts
            for name, rows in parts.items():
                tables.setdefault(name, []).extend(rows)
    args.output.mkdir(parents=True, exist_ok=True)
    for name, rows in tables.items():
        pd.DataFrame(rows).to_csv(args.output / f"{name}.csv", index=False, encoding="utf-8-sig", float_format="%.6g",
                                  lineterminator="\n")
    (args.output / "datasets.json").write_text(json.dumps(summary, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
