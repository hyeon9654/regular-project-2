"""Run the complete Train/Validation-only FINK FDS research workflow."""
import argparse
from importlib.metadata import version
import json
from math import ceil
from pathlib import Path
from statistics import NormalDist
import sys
from time import perf_counter

import lightgbm as lgb
import numpy as np
import pandas as pd

from fds_model.features import FEATURES, GROUPS, compute_features
from fds_model.legacy import rebuild_legacy
from fds_model.training.audit import audit_features, audit_label_exposure, audit_legacy, audit_pending_outcomes
from fds_model.training.evaluation import at_threshold, figures, measure, min_fpr_threshold, ranking
from fds_model.training.inputs import load_inputs, require, restore_backup, verify_v1
from fds_model.training.reporting import write_report


PACKAGES = ["numpy", "pandas", "lightgbm", "scikit-learn", "joblib", "pyarrow", "matplotlib"]


def write_json(path, value):
    path.write_text(json.dumps(value, indent=2, ensure_ascii=False, allow_nan=False) + "\n", encoding="utf-8")


def fit(parameters, train, labels, names, threads):
    model = lgb.LGBMClassifier(**{**parameters, "n_jobs": threads})
    model.fit(train[names], labels, categorical_feature=["request_type"])
    return model.booster_


def run(args, output, backup):
    folders = {kind: output / kind for kind in ("data", "models", "config", "results", "graphs")}
    for folder in folders.values():
        folder.mkdir()
    restore_backup(args.backup_zip, backup)
    raw, prepared = load_inputs(args.csv, backup)
    config, v1, original_scores, verification = verify_v1(backup, prepared, args.threads)
    names = config["features"]
    train_mask = prepared.split.eq("train")
    valid_mask = prepared.split.eq("validation")
    y = prepared.loc[valid_mask, "target"].to_numpy()
    old_threshold = config["detection_threshold"]
    old = {**ranking(y, original_scores), **at_threshold(y, original_scores, old_threshold)}
    require([old[key] for key in ("tp", "fp", "fn", "tn")] == [409, 1437, 41, 43113],
            "V1 confusion matrix differs from the supplied baseline")
    write_json(folders["results"] / "v1_restore.json", {"prediction_verification": verification, "metrics": old})
    print("V1 restored and verified.", flush=True)

    start = perf_counter()
    candidates = compute_features(raw)
    safe = rebuild_legacy(raw)
    feature_seconds = perf_counter() - start
    integrity = audit_features(raw, candidates)
    integrity.update(audit_legacy(raw, safe, prepared))
    write_json(folders["results"] / "availability_audit.json", audit_pending_outcomes(raw))
    integrity.update({"request_id_split_matches": 359600, "train_rows": int(train_mask.sum()),
                      "validation_rows": int(valid_mask.sum()), "warmup_history_rows": 59600,
                      "test_feature_or_evaluation_rows": 0,
                      "legacy_plus_candidate_compute_seconds": feature_seconds})
    write_json(folders["results"] / "integrity.json", integrity)
    print("Point-in-time features verified.", flush=True)

    expanded = prepared[["split", "target", "amount", "request_type"]].join(safe).join(candidates)
    require(set(names + FEATURES).issubset(expanded.columns) and
            expanded.index.equals(prepared.index) and len(expanded) == 255000, "Expanded dataset alignment failed")
    expanded = expanded[["split", "target"] + names + FEATURES]
    for kind, mask in (("train", train_mask), ("validation", valid_mask)):
        expanded.loc[mask].to_parquet(folders["data"] / f"expanded_{kind}.parquet", compression="zstd")
    summarize(expanded, folders["results"], names)
    exposure, status = audit_label_exposure(expanded, raw, names + FEATURES)
    exposure.to_csv(folders["results"] / "label_exposure_screen.csv", index=False)
    status.to_csv(folders["results"] / "outcome_label_counts.csv", index=False)
    integrity["direct_label_screen_flags"] = int(exposure.iloc[:, 2:].any(axis=1).sum())
    write_json(folders["results"] / "integrity.json", integrity)

    train = expanded.loc[train_mask]
    validation = expanded.loc[valid_mask]
    legacy_validation = prepared.loc[valid_mask, names]
    minimum_tp = ceil(0.90 * int(y.sum()))
    base_tp = old["tp"]
    parameters = config["model_parameters"]
    models = {"V1": v1}
    scores = {"V1": original_scores}
    metrics, matched, timings, per_type, importances = {}, {}, {}, [], []
    configurations = {"V1": parameters}

    def record(label, model, inputs, score, params, stage):
        models[label], scores[label] = model, score
        configurations[label] = params
        threshold = min_fpr_threshold(y, score, minimum_tp)
        same_tp = min_fpr_threshold(y, score, base_tp, match_tp=True)
        metrics[label] = dict(stage=stage, features=inputs.shape[1], trees=model.num_trees(),
                              **ranking(y, score), **at_threshold(y, score, threshold))
        matched[label] = {**at_threshold(y, score, same_tp), "minimum_tp": base_tp}
        for kind in validation.request_type.cat.categories:
            mask = validation.request_type.eq(kind).to_numpy()
            for policy, point in (("recall_90", threshold), ("matched_v1_production", same_tp)):
                per_type.append(dict(model=label, request_type=kind, policy=policy, rows=int(mask.sum()),
                                     **ranking(y[mask], score[mask]), **at_threshold(y[mask], score[mask], point)))
        if label == "V1":
            size = (backup / "models/final_lightgbm_model.txt").stat().st_size
        else:
            path = folders["models"] / f"{label}.txt"
            model.save_model(str(path))
            restored = lgb.Booster(model_file=str(path))
            np.testing.assert_allclose(restored.predict(inputs, num_threads=args.threads), score, rtol=0, atol=1e-10)
            size = path.stat().st_size
        timings[label] = {**measure(model, inputs, args.threads), "model_bytes": size}
        importances.extend(dict(model=label, feature=feature, splits=int(splits), gain=float(gain))
                           for feature, splits, gain in zip(model.feature_name(),
                                                          model.feature_importance("split"),
                                                          model.feature_importance("gain")))
        print(f"{label}: AP={metrics[label]['ap']:.6f}, FP@90={metrics[label]['fp']}, "
              f"FP@V1={matched[label]['fp']}", flush=True)

    def experiment(label, extra, stage, params=parameters):
        columns = names + extra
        model = fit(params, train, train.target, columns, args.threads)
        inputs = validation[columns]
        record(label, model, inputs, model.predict(inputs, num_threads=args.threads), params, stage)

    record("V1", v1, legacy_validation, original_scores, parameters, "restored")
    experiment("safe17", [], "fixed")
    for group, features in GROUPS.items():
        experiment(group, features, "fixed")
    experiment("all", FEATURES, "fixed")
    for feature in FEATURES:
        experiment(f"single_{feature}", [feature], "selection")

    base = metrics["safe17"]
    selected = [
        feature for feature in FEATURES
        if metrics[f"single_{feature}"]["ap"] > base["ap"] and
        matched[f"single_{feature}"]["fp"] < matched["safe17"]["fp"]
    ]
    if selected:
        experiment("selected", selected, "fixed")
    else:
        experiment("selected_none", [], "selection")

    fixed_labels = [name for name in metrics if name != "V1" and metrics[name]["features"] > len(names)]
    key = lambda name: (matched[name]["fp"], -metrics[name]["ap"], metrics[name]["features"], name)
    conservative = lambda name, reference: (
        metrics[name]["ap"] > metrics[reference]["ap"] and
        metrics[name]["fp"] < metrics[reference]["fp"] and
        matched[name]["fp"] < matched[reference]["fp"]
    )
    eligible = [name for name in fixed_labels if conservative(name, "V1") and conservative(name, "safe17")]
    fixed_challenger = min(eligible or fixed_labels, key=key)
    tuned = []
    if (metrics[fixed_challenger]["ap"] >= base["ap"] + 0.005 and
            matched[fixed_challenger]["fp"] <= 0.99 * matched["safe17"]["fp"]):
        extra = [feature for feature in models[fixed_challenger].feature_name() if feature in FEATURES]
        grid = [
            {"n_estimators": 20}, {"n_estimators": 27},
            {"n_estimators": 20, "learning_rate": 0.075},
            {"num_leaves": 24, "min_child_samples": 80},
            {"min_child_samples": 100}, {"scale_pos_weight": 1.3},
        ]
        for index, overrides in enumerate(grid, 1):
            label = f"tuned_{index}"
            experiment(label, extra, "tuning", {**parameters, **overrides})
            tuned.append(label)
    eligible += [name for name in tuned if conservative(name, "V1") and conservative(name, "safe17")]
    recommendation = min(eligible, key=key) if eligible else "V1"
    challenger = recommendation if recommendation != "V1" else fixed_challenger

    comparison = pd.DataFrame.from_dict(metrics, orient="index").join(pd.DataFrame.from_dict(timings, orient="index"))
    comparison.index.name = "model"
    comparison.to_csv(folders["results"] / "model_comparison.csv")
    matched_frame = pd.DataFrame.from_dict(matched, orient="index")
    matched_frame.index.name = "model"
    matched_frame.to_csv(folders["results"] / "matched_recall.csv")

    for kind in validation.request_type.cat.categories:
        mask = validation.request_type.eq(kind).to_numpy()
        per_type.append(dict(model="V1", request_type=kind, policy="saved_v1", rows=int(mask.sum()),
                             **ranking(y[mask], original_scores[mask]),
                             **at_threshold(y[mask], original_scores[mask], old_threshold)))
    pd.DataFrame(per_type).to_csv(folders["results"] / "transaction_type_performance.csv", index=False)
    importance = pd.DataFrame(importances)
    importance.to_csv(folders["results"] / "feature_importance.csv", index=False)
    compare_errors(folders["results"], y, scores, old, metrics, matched)
    chart_models = ["V1", "safe17", *GROUPS, "all", "selected" if selected else "selected_none", challenger]
    figures(folders["graphs"], y, {name: scores[name] for name in dict.fromkeys(chart_models)},
            comparison, importance, recommendation, challenger)

    write_json(folders["config"] / "model_config.json", {
        "recommended_model": recommendation, "research_challenger": challenger,
        "selection_features": selected, "fixed_challenger": fixed_challenger,
        "models": {name: {
            "path": str((backup / "models/final_lightgbm_model.txt") if name == "V1"
                        else Path("models") / f"{name}.txt"),
            "features": model.feature_name(), "trees": model.num_trees(),
            "detection_threshold_90pct": metrics[name]["threshold"],
            "detection_threshold_matched_v1": matched[name]["threshold"],
            "parameters": configurations[name],
        } for name, model in models.items()},
        "v1_detection_threshold": old_threshold,
        "v1_high_risk_threshold_candidate": config["high_risk_threshold_candidate"],
        "candidate_high_risk_threshold": None,
        "request_type_categories": config["request_type_categories"],
        "prediction_rule": "probability >= threshold",
        "test_evaluation_completed": False,
        "deployment_policy_approved": False,
        "threads": args.threads,
    })
    (output / "requirements.txt").write_text(
        f"# Python {sys.version.split()[0]}\n" + "".join(f"{package}=={version(package)}\n" for package in PACKAGES),
        encoding="utf-8",
    )
    write_report(output, args, comparison, matched_frame, old, verification, integrity, selected, tuned,
                 recommendation, challenger, models[challenger].feature_name(), FEATURES, fixed_challenger)
    print(f"Recommended: {recommendation}. Results: {output}", flush=True)


def summarize(expanded, destination, legacy):
    records = []
    for (split, target), rows in expanded.groupby(["split", "target"]):
        for feature in FEATURES:
            values = rows[feature]
            records.append(dict(split=split, target=target, feature=feature, rows=len(rows),
                                missing=int(values.isna().sum()), zero=int(values.eq(0).sum()),
                                mean=values.mean(), std=values.std(), min=values.min(),
                                p25=values.quantile(.25), median=values.median(),
                                p75=values.quantile(.75), p95=values.quantile(.95), max=values.max()))
    pd.DataFrame(records).to_csv(destination / "feature_statistics.csv", index=False)
    numeric = [name for name in legacy if name != "request_type"]
    for split, rows in expanded.groupby("split"):
        rows[numeric + FEATURES].corr(method="spearman").loc[FEATURES].to_csv(
            destination / f"feature_spearman_{split}.csv"
        )
    audit = []
    for split, rows in expanded.groupby("split"):
        for kind, part in rows.groupby("request_type", observed=True):
            audit.append({"split": split, "request_type": kind, "normal": int(part.target.eq(0).sum()),
                          "fraud": int(part.target.eq(1).sum())})
    pd.DataFrame(audit).to_csv(destination / "label_by_type.csv", index=False)


def compare_errors(destination, y, scores, old, metrics, matched):
    historical = scores["V1"] >= old["threshold"]
    records = []
    for label, score in scores.items():
        for policy, data in (("recall_90", metrics[label]), ("matched_v1_production", matched[label])):
            flags = score >= data["threshold"]
            records.append(dict(model=label, policy=policy, tp=data["tp"], fp=data["fp"],
                                fn=data["fn"], tn=data["tn"], delta_tp=data["tp"] - old["tp"],
                                delta_fp=data["fp"] - old["fp"], delta_fn=data["fn"] - old["fn"],
                                new_fp=int((flags & ~historical & (y == 0)).sum()),
                                cleared_fp=int((~flags & historical & (y == 0)).sum()),
                                new_fn=int((~flags & historical & (y == 1)).sum()),
                                recovered_fn=int((flags & ~historical & (y == 1)).sum())))
    pd.DataFrame(records).to_csv(destination / "error_comparison.csv", index=False)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--csv", type=Path, required=True)
    parser.add_argument("--backup-zip", type=Path, required=True)
    parser.add_argument("--workspace", type=Path, required=True)
    parser.add_argument("--run-name", default="FINK_FDS_V2")
    parser.add_argument("--threads", type=int, default=2)
    args = parser.parse_args()
    if (not args.run_name or any(c not in "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789_-" for c in args.run_name)
            or args.threads < 1):
        parser.error("Use an alphanumeric run name with optional underscores/hyphens and positive threads.")
    output = args.workspace / args.run_name
    output.mkdir(parents=True, exist_ok=False)
    run(args, output, args.workspace / "backup" / "V1")


if __name__ == "__main__":
    main()



