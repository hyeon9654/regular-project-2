"""The single final comparison. Run once, after plan.json says frozen."""
from concurrent.futures import ProcessPoolExecutor
import json

import numpy as np
import pandas as pd

from .train import (ABLATION, Bench, INPUTS, PLAN, V2_THRESHOLD, average_precision, describe, difference, fit, load, save)
from ..policy_study.policies import load_policy
from ..policy_study.study import TX

DRAWS = 2000
ALERTS, RECALL = PLAN["alert_share"], PLAN["recall"]
NEUTRAL = "T10_PEER_NEUTRAL"
COLUMNS = {**INPUTS, **ABLATION}
MAIN = ["M0", "M1", "M2", "M3", "M4", "M5"]


def engine_score(frame):
    """M5: V2 and the engine side by side. Two causes add half a point to the V2 score, nothing is learned.

    TX05 on its own adds nothing, because the independent worlds did not support it.
    """
    causes = load_policy()["causes"]
    groups = {}
    for rule in TX:
        groups.setdefault(causes[rule], []).append(rule)
    count = sum((frame[r] == 1).any(axis=1).astype(int) for r in groups.values())
    return frame.v2.to_numpy() + .5 * (count >= 2).to_numpy()


def slices(frame):
    support, normal = frame.support.to_numpy(), (frame.y == 0).to_numpy()
    views = {"ALL": np.ones(len(frame), bool), "NO_PERSONAL_JUMP": (frame.scenario != "personal_jump").to_numpy(),
             "HISTORY_UNDER_10": support < 10, "HISTORY_10_29": (support >= 10) & (support < 30), "HISTORY_30_UP": support >= 30}
    return views | {"FAMILY_" + s: normal | (frame.scenario == s).to_numpy() for s in sorted(set(frame.scenario) - {"normal"})}


def compare(task):
    name, view, frame, scores = task
    bench = Bench(frame, DRAWS if view in ("ALL", "HISTORY_UNDER_10", "TRAINED_WITHOUT_LINK", "TRAINED_WITHOUT_PERSONAL_JUMP") else 500)
    results = {m: bench.at(s, ALERTS, RECALL) for m, s in scores.items()}
    rows = [{"set": name, "slice": view, "model": m, "ap": average_precision(frame.y, scores[m]), **describe(r)} for m, r in results.items()]
    wanted = [("M1", "M0"), ("M2", "M1"), ("M3", "M1"), ("M4", "M2"), ("M2", "M3"), ("M2", "M5"), ("M5", "M0")]
    wanted += [("M2", m) for m in scores if m.startswith("M2_NO")]
    pairs = [{"set": name, "slice": view, "a": a, "b": b, **difference(results[a], results[b])} for a, b in wanted
             if a in results and b in results]
    return rows, pairs


def mean_score(models, name, frame):
    """The mean of the seeds is the model. Each seed is reported on its own as well."""
    return np.mean([m.predict(frame[COLUMNS[name]]) for m in models[name]], axis=0)


def final(folder, output):
    if PLAN["status"] != "frozen":
        raise SystemExit("freeze plan.json first")
    train, dev, calibration = (load(folder, k) for k in ("train", "dev", "calibration"))
    seeds, first = PLAN["model_seeds"], PLAN["model_seeds"][:1]
    without = lambda f: f[f.scenario != "personal_jump"]
    models = {name: [fit(train, dev, columns, s) for s in (seeds if name in INPUTS else first)] for name, columns in COLUMNS.items()}
    # Learned where nothing links the label to a new recipient, then judged in the same kind of world.
    t, d = (load(folder, k, NEUTRAL) for k in ("train", "dev"))
    unlinked = {name: [fit(t, d, columns, s) for s in (seeds if name in INPUTS else first)] for name, columns in COLUMNS.items()}
    # The same comparison when nothing in training or evaluation was built from the personal amount.
    held = {name: [fit(without(train), without(dev), INPUTS[name], first[0])] for name in ("M1", "M2", "M3")}
    sets = {"FINAL_" + c: load(folder, "final", c) for c in PLAN["final"]["conditions"]} | {"LATER_SAME_CUSTOMERS": load(folder, "later")}
    tasks = []
    for name, frame in sets.items():
        plain = {"M0": frame.v2.to_numpy(), "M5": engine_score(frame)}
        found = plain | {m: mean_score(models, m, frame) for m in COLUMNS}
        for view, mask in slices(frame).items():
            names = [*MAIN, *ABLATION] if view == "ALL" else MAIN + (["M2_NO_confidence"] if view.startswith("HISTORY") else [])
            tasks.append((name, view, frame.loc[mask, ["y", "customer"]], {m: found[m][mask] for m in names}))
        if name == "FINAL_" + NEUTRAL:
            tasks.append((name, "TRAINED_WITHOUT_LINK", frame[["y", "customer"]], plain | {m: mean_score(unlinked, m, frame) for m in COLUMNS}))
            few = (frame.support < 10).to_numpy()
            tasks.append((name, "TRAINED_WITHOUT_LINK_UNDER_10", frame.loc[few, ["y", "customer"]],
                          {m: s[few] for m, s in tasks[-1][3].items() if m in MAIN or m == "M2_NO_confidence"}))
        elif name.startswith("FINAL"):
            part = without(frame)
            tasks.append((name, "TRAINED_WITHOUT_PERSONAL_JUMP", part[["y", "customer"]], {m: mean_score(held, m, part) for m in held}))
    with ProcessPoolExecutor(12) as pool:
        results = list(pool.map(compare, sorted(tasks, key=lambda x: -len(x[2]) * len(x[3]))))
    rows, pairs = ([row for r in results for row in r[i]] for i in (0, 1))
    frame = sets["FINAL_T10"]
    bench = Bench(frame, 0)
    for m in INPUTS:
        for seed, model in zip(seeds, models[m]):
            score = model.predict(frame[INPUTS[m]])
            rows.append({"set": "FINAL_T10", "slice": f"MODEL_SEED_{seed}", "model": m, "ap": average_precision(frame.y, score),
                         **describe(bench.at(score, ALERTS, RECALL))})
    fixed = []
    for m in ("M0", *INPUTS):
        # What a cut-off chosen on the calibration customers would have done.
        score = (lambda f: f.v2.to_numpy()) if m == "M0" else (lambda f: mean_score(models, m, f))
        cut = V2_THRESHOLD if m == "M0" else float(np.quantile(score(calibration), 1 - ALERTS))
        for name, part in sets.items():
            flag, y = score(part) >= cut, part.y.to_numpy() == 1
            tp, fp = int((flag & y).sum()), int((flag & ~y).sum())
            fixed.append({"set": name, "model": m, "cut": cut, "tp": tp, "fp": fp, "fn": int(y.sum()) - tp, "recall": tp / y.sum(),
                          "precision": tp / max(1, tp + fp), "fpr": fp / (~y).sum(), "lift": tp / max(1, tp + fp) / y.mean()})
    order = lambda t, keys: t.sort_values(keys, kind="stable")
    save(order(pd.DataFrame(rows), ["set", "slice", "model"]), output, "personal_models")
    save(order(pd.DataFrame(pairs), ["set", "slice", "a", "b"]), output, "personal_pairs")
    save(fixed, output, "personal_fixed_cutoff")
    gain = [{"trained_on": label, "model": m, "feature": f, "gain_share": g / sum(v)} for label, source in (("T10", models), (NEUTRAL, unlinked))
            for m in INPUTS for v in [np.mean([x.feature_importance("gain") for x in source[m]], axis=0)] for f, g in zip(INPUTS[m], v)]
    save(order(pd.DataFrame(gain), ["trained_on", "model", "gain_share"]), output, "personal_importance")
    counts = {k: {"transfers": len(f), "anomalies": int(f.y.sum()), "customers": int(f.customer.nunique())}
              for k, f in {"train": train, "dev": dev, "calibration": calibration, "train_" + NEUTRAL: t, "dev_" + NEUTRAL: d, **sets}.items()}
    (output / "personal_data.json").write_text(json.dumps(counts, indent=1) + "\n", encoding="utf-8")
