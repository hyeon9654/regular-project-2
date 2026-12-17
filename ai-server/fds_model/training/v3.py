"""FINK V3 research runner. No independent test scoring or application writes."""
import argparse
import hashlib
from importlib.metadata import version
import json
import os
from pathlib import Path
import platform
import shutil
from time import perf_counter

import lightgbm as lgb
import numpy as np
import pandas as pd

from fds_model.features import FEATURES as V2_FEATURES
from fds_model.personal import COLUMNS, GROUPS, generate, padded_positions
from fds_model.training.audit import audit_label_exposure, audit_pending_outcomes
from fds_model.training.inputs import load_inputs, verify_v1
from fds_model.training.v3_models import Runs, rule_score, temporal_postprocess, tune


def checksum(path):
    return hashlib.file_digest(path.open("rb"), "sha256").hexdigest()


def write(path, value):
    path.write_text(json.dumps(value, ensure_ascii=False, indent=2), encoding="utf-8")


def split_at_time(rows, fraction):
    return rows.created_at.iloc[int(len(rows) * fraction)]


def prepare(args, root, raw, reference):
    path = root / "data/personal_features.parquet"
    if path.exists() and (root / "results/feature_integrity.json").exists():
        return pd.read_parquet(path)
    tick = perf_counter()
    personal, ordered, starts, stops, counterparty = generate(raw)
    amount_all, *_ = generate(raw, same_type=False)
    all_names = {name: "all_" + name for name in GROUPS["amount"][2:]}
    personal = personal.join(amount_all[list(all_names)].rename(columns=all_names))
    cut = raw.loc[raw.split.eq("validation"), "created_at"].median()
    accounts = raw.account_id.drop_duplicates().sample(64, random_state=42)
    prior = raw.loc[raw.account_id.isin(accounts) & raw.created_at.le(cut)].copy()
    prior["status"], prior["processed_at"], prior["target"] = "masked", pd.NaT, -1
    smaller, *_ = generate(prior)
    np.testing.assert_allclose(personal.loc[prior.index, COLUMNS], smaller, atol=1e-9, rtol=1e-10)
    temporal = ordered.created_at.array.asi8
    indices = np.arange(len(ordered))
    assert (starts <= stops).all() and (stops <= indices).all()
    assert (temporal[stops[stops > starts] - 1] < temporal[stops > starts]).all()
    assert (counterparty[counterparty >= 0] < stops[counterparty >= 0]).all()
    positions, mask = padded_positions(3, 5, 4)
    np.testing.assert_array_equal(positions, [-1, -1, 3, 4])
    np.testing.assert_array_equal(mask, [False, False, True, True])
    sequence = pd.DataFrame({"amount": ordered.amount.to_numpy(),
                             "event_time_ns": temporal,
                             "request_type": ordered.request_type.to_numpy(),
                             "gap_seconds": personal.loc[ordered.index, "gap_ratio"].to_numpy(),
                             "same_recipient_prior_position": counterparty,
                             "account_start": starts, "history_stop": stops,
                             "split": ordered.split.to_numpy()})
    # A last same-timestamp event never enters the current slice.
    sequence["gap_seconds"] = np.nan
    has_history = stops > starts
    sequence.loc[has_history, "gap_seconds"] = (temporal[has_history] - temporal[stops[has_history] - 1]) / 1e9
    sequence.to_parquet(root / "data/sequence_events.parquet", index=False)
    target_rows = ordered.split.ne("warmup").to_numpy()
    queries = pd.DataFrame({"event_position": indices[target_rows],
                            "split": ordered.split.to_numpy()[target_rows],
                            "target": ordered.target.to_numpy()[target_rows]})
    queries = queries.join(personal.loc[ordered.index[target_rows]].reset_index(drop=True))
    queries.to_parquet(root / "data/sequence_queries.parquet", index=False)
    write(root / "config/sequence.json", {"length_candidates": [8, 16, 32, 64],
          "history_slice": "[max(account_start,history_stop-length),history_stop)",
          "padding_position": -1, "mask_true": "observed event", "test_exported": False})
    frame = reference.join(personal).join(raw[["created_at"]])
    frame.to_parquet(path, compression="zstd")
    write(root / "results/feature_integrity.json", {
        "aligned_id_split_count": 359600, "reference_rows": len(reference),
        "temporal_prefix_rows": len(prior), "feature_elapsed_seconds": perf_counter() - tick,
        "independent_test_scores": 0, "sequence_rows": len(sequence),
        "availability": audit_pending_outcomes(raw),
    })
    return frame


def run(args):
    company = args.workspace
    root = company / args.run_name
    if root.exists() and not args.resume:
        raise FileExistsError(f"Use --resume to continue {root}")
    for directory in ("data", "models", "graphs", "results", "reports", "config", "experiments"):
        (root / directory).mkdir(parents=True, exist_ok=True)
    backup = company / "backup/V1"
    v2 = company / "FINK_FDS_V2"
    source_manifest = {
        "shared_input_sha256": checksum(args.csv),
        "v1_checkpoint_sha256": checksum(backup / "models/final_lightgbm_model.txt"),
        "v2_config_sha256": checksum(v2 / "config/model_config.json"),
        "v2_train_sha256": checksum(v2 / "data/expanded_train.parquet"),
        "v2_validation_sha256": checksum(v2 / "data/expanded_validation.parquet"),
        "code_sha256": {p.name: checksum(p) for p in
                        [Path(__file__), Path(__file__).with_name("v3_models.py"),
                         Path(__file__).parent.parent / "personal.py"]},
        "threads": args.threads, "trial_budget_per_model": args.trials,
    }
    manifest = root / "config/manifest.json"
    if manifest.exists():
        if json.loads(manifest.read_text(encoding="utf-8")) != source_manifest:
            raise ValueError("Input, feature code or run settings changed. Start a new run version.")
    else:
        write(manifest, source_manifest)
    packages = ["numpy", "pandas", "pyarrow", "joblib", "lightgbm", "xgboost", "catboost",
                "optuna", "scikit-learn", "matplotlib"]
    (root / "requirements.txt").write_text("".join(f"{p}=={version(p)}\n" for p in packages), encoding="utf-8")
    write(root / "config/environment.json", {"platform": platform.platform(), "python": platform.python_version(),
          "cpu_logical": os.cpu_count(), "training_device": "CPU", "threads": args.threads,
          "disk_free_bytes": shutil.disk_usage(root).free})
    raw, prepared = load_inputs(args.csv, backup)
    cfg, model, v1, verification = verify_v1(backup, prepared, args.threads)
    write(root / "results/v1_restore.json", verification)
    cfg2 = json.loads((v2 / "config/model_config.json").read_text(encoding="utf-8"))
    ref = pd.concat([pd.read_parquet(v2 / "data" / f"expanded_{name}.parquet")
                     for name in ("train", "validation")]).reindex(prepared.index)
    assert ref.index.is_unique and ref.split.equals(prepared.split) and ref.target.equals(prepared.target)
    data = prepare(args, root, raw, ref)
    train = data.loc[data.split.eq("train")].sort_values("created_at", kind="stable").copy()
    valid = data.loc[data.split.eq("validation")].copy()
    original = prepared.loc[prepared.split.eq("validation"), cfg["features"]]
    v2_id = cfg2["recommended_model"]
    v2_spec = cfg2["models"][v2_id]
    v2_model = lgb.Booster(model_file=str(v2 / v2_spec["path"]))
    v2_input = valid[v2_spec["features"]]
    all_cols = cfg["features"] + ["time_since_last_transaction", "transaction_count_24h"]
    cat = list(cfg["request_type_categories"])
    labels = valid.target.to_numpy()
    # Fixed V2 baselines consume their original categorical schema. New learners use Train-defined category codes.
    train["request_type"] = pd.Categorical(train.request_type, categories=cat).codes
    valid["request_type"] = pd.Categorical(valid.request_type, categories=cat).codes
    if train.request_type.lt(0).any() or valid.request_type.lt(0).any():
        raise ValueError("Unrecognized transaction category")
    splits = [split_at_time(train, frac) for frac in (.68, .83, .92)]
    core = train.loc[train.created_at.lt(splits[0])]
    tune_hold = train.loc[train.created_at.ge(splits[0]) & train.created_at.lt(splits[1])]
    stack = train.loc[train.created_at.ge(splits[1]) & train.created_at.lt(splits[2])]
    cal = train.loc[train.created_at.ge(splits[2])]
    write(root / "config/temporal_splits.json", {"cutoffs": [str(x) for x in splits],
          "rows": {"base_fit": len(core), "optuna": len(tune_hold), "stack": len(stack), "calibration": len(cal)},
          "categories": cat})
    runs = Runs(root, train, valid, labels, args.threads)
    runs.add("EXP-00_V1", lambda x: model.predict(x, num_threads=args.threads), original,
             {"family": "restored", "model_bytes": (backup / "models/final_lightgbm_model.txt").stat().st_size},
             cfg["features"])
    np.testing.assert_allclose(runs.scores["EXP-00_V1"], v1, rtol=0, atol=1e-10)
    runs.add("V2", lambda x: v2_model.predict(x, num_threads=args.threads), v2_input,
             {"family": "restored", "model_bytes": (v2 / v2_spec["path"]).stat().st_size}, v2_spec["features"])
    fixed = {key: val for key, val in cfg["model_parameters"].items()
             if key not in {"random_state", "n_jobs", "verbosity"}}
    fixed["scale_pos_weight"] = 1.3
    runs.fit("EXP-00_safe_base", "lightgbm", fixed, all_cols)
    amount = GROUPS["amount"]
    amount_all = amount[:2] + ["all_" + col for col in amount[2:]]
    timeclock, personalized = GROUPS["clock"], GROUPS["personal_time"]
    variants = {
        "EXP-01_amount": amount, "EXP-01_amount_all": amount_all,
        "EXP-02_global": [], "EXP-02_cyclic": timeclock,
        "EXP-02_frequency": personalized[:1], "EXP-02_rarity": personalized[1:],
        "EXP-02_combined": timeclock + personalized,
        "EXP-03_flow": GROUPS["flow"], "EXP-04_recipient": GROUPS["recipient"],
    }
    no_time = [col for col in all_cols if col != "night_flag"]
    runs.fit("EXP-02_no_clock", "lightgbm", fixed, no_time)
    for name, extras in variants.items():
        base = no_time if name.startswith("EXP-02") and name not in {"EXP-02_global", "EXP-02_combined"} else all_cols
        runs.fit(name, "lightgbm", fixed, base + extras)

    from sklearn.metrics import average_precision_score
    # Freeze feature selection on the internal Train holdout, before public Validation comparisons.
    from fds_model.training.v3_models import train_model
    candidate_groups = ["EXP-01_amount", "EXP-01_amount_all", "EXP-02_combined", "EXP-03_flow", "EXP-04_recipient"]
    def inner_ap(cols):
        fit = train_model("lightgbm", fixed, core[cols], core.target, 42, args.threads)
        return average_precision_score(tune_hold.target, fit.predict_proba(tune_hold[cols])[:,1])

    base_ap = inner_ap(all_cols)
    inner = {name: inner_ap(all_cols + variants[name]) for name in candidate_groups}
    amount_name = max(candidate_groups[:2], key=lambda name: inner[name])
    chosen = [name for name in [amount_name, *candidate_groups[2:]] if inner[name] > base_ap]
    integrated = all_cols + list(dict.fromkeys(col for name in chosen for col in variants[name]))
    runs.fit("EXP-05_integrated", "lightgbm", fixed, integrated)
    gain = runs.fits["EXP-05_integrated"].booster_.feature_importance("gain")
    retained = [col for col, importance in zip(integrated, gain) if col in all_cols or importance > 0]
    runs.fit("EXP-06_selected", "lightgbm", fixed, retained)
    retained_ap = inner_ap(retained)
    integrated_ap = inner_ap(integrated)
    cols = max([(all_cols, base_ap), (integrated, integrated_ap), (retained, retained_ap)],
               key=lambda item: (item[1], -len(item[0])))[0]
    write(root / "results/feature_selection.json", {"baseline_inner_ap": base_ap, "group_inner_ap": inner,
          "integrated_inner_ap": integrated_ap, "retained_inner_ap": retained_ap,
          "selected_groups": chosen, "tuning_columns": cols})
    # Removal runs measure integrated interactions independently of the initial additions.
    for name in chosen:
        reduced = [col for col in integrated if col not in variants[name]]
        runs.fit(f"EXP-06_without_{name[7:]}", "lightgbm", fixed, reduced)
    studies, models = [], []
    for family, identifier in (("lightgbm", "EXP-07"), ("xgboost", "EXP-08"), ("catboost", "EXP-09")):
        params, study = tune(family, core, tune_hold, cols, args.trials, root / "experiments", args.threads)
        studies.append(study)
        models.append((family, params, cols))
        runs.fit(f"{identifier}_{family}", family, params, cols)
        pd.concat(studies, ignore_index=True).to_csv(root / "results/optuna_results.csv", index=False)
    params = models[0][1]
    for name, options, weight in [
        ("none", {"scale_pos_weight": 1.}, None),
        ("balanced", {"scale_pos_weight": 1., "class_weight": "balanced"}, None),
        ("sample_weight", {"scale_pos_weight": 1.}, np.where(train.target.eq(1), 2., 1.)),
    ]:
        runs.fit(f"EXP-07_weight_{name}", "lightgbm", {**params, **options}, cols, weight=weight)
    runs.fit("EXP-07_undersample", "lightgbm", {**params, "scale_pos_weight": 1.}, cols,
             rows=train.loc[train.index.isin(train.loc[train.target.eq(0)].sample(frac=.65, random_state=42).index)
                            | train.target.eq(1)])
    for seed in (17, 77, 2026):
        runs.fit(f"EXP-07_seed_{seed}", "lightgbm", params, cols, seed=seed)
    for fraction in (.25, .50, .75):
        rows = train.loc[train.created_at.lt(split_at_time(train, fraction))]
        runs.fit(f"EXP-07_learning_{int(fraction*100)}", "lightgbm", params, cols, rows=rows)

    def rule(frame):
        return rule_score(frame.assign(request_type=np.asarray(cat)[frame.request_type]), cfg["rule_weights"])

    partitions = temporal_postprocess(runs, models, core, stack, cal, rule)
    from fds_model.training.v3_report import finish
    finish(args, root, runs, data, raw, prepared, cfg, partitions)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--workspace", type=Path, required=True)
    parser.add_argument("--csv", type=Path, required=True)
    parser.add_argument("--run-name", default="FINK_FDS_V3")
    parser.add_argument("--threads", type=int, default=2)
    parser.add_argument("--trials", type=int, default=5)
    parser.add_argument("--resume", action="store_true")
    args = parser.parse_args()
    if not args.run_name or any(c not in "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789_-" for c in args.run_name):
        parser.error("Invalid run name")
    if args.trials < 1 or args.threads < 1:
        parser.error("Trial and thread counts must be positive")
    run(args)


if __name__ == "__main__":
    main()
