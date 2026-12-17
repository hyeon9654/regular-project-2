"""Measured research outputs, compatible with future aligned ML/DL scores."""
import ctypes
import hashlib
import json
from pathlib import Path
from time import perf_counter

import catboost as cb
import matplotlib.pyplot as plt
import numpy as np
import pandas as pd
import xgboost as xgb
from scipy.stats import ks_2samp
from sklearn.calibration import calibration_curve
from sklearn.metrics import (
    ConfusionMatrixDisplay, average_precision_score, brier_score_loss, precision_recall_curve, roc_curve,
)

from fds_model.personal import COLUMNS, GROUPS
from fds_model.training.audit import audit_label_exposure
from fds_model.training.evaluation import at_threshold, min_fpr_threshold, ranking
from fds_model.training.v3_models import score_time


def fixed_fpr(y, scores, cap):
    fpr, tpr, thresholds = roc_curve(y, scores, drop_intermediate=False)
    candidates = np.flatnonzero(fpr <= cap)
    best = min(candidates, key=lambda i: (-tpr[i], fpr[i]))
    threshold = float(thresholds[best])
    return threshold if np.isfinite(threshold) else np.nextafter(float(scores.max()), np.inf)


def evaluate_scores(y, scores, minimum_tp=409):
    """Evaluation only. Fit/cutoff selection belongs outside a locked final test."""
    low = min_fpr_threshold(y, scores, minimum_tp, match_tp=True)
    out = {**ranking(y, scores), **at_threshold(y, scores, low)}
    out["fnr"] = 1 - out["recall"]
    out["brier"] = brier_score_loss(y, scores) if np.all((scores >= 0) & (scores <= 1)) else np.nan
    for cap in (.01, .02, .032256):
        out[f"recall_fpr_{cap}"] = at_threshold(y, scores, fixed_fpr(y, scores, cap))["recall"]
    return out


def output_chart(root, name, draw, size=(9, 5)):
    fig, ax = plt.subplots(figsize=size)
    draw(ax)
    ax.set_title((ax.get_title() or name.replace("_", " ").title()) + " | FINK V3")
    fig.tight_layout()
    fig.savefig(root / "graphs" / f"{name}.png", dpi=135, bbox_inches="tight")
    plt.close(fig)


def process_memory():
    class Memory(ctypes.Structure):
        _fields_ = [("size", ctypes.c_ulong), ("faults", ctypes.c_ulong)] + [
            (name, ctypes.c_size_t) for name in
            ("peak", "current", "peak_paged", "paged", "peak_nonpaged", "nonpaged", "pagefile", "peak_pagefile")
        ]

    try:
        state = Memory()
        state.size = ctypes.sizeof(state)
        process = ctypes.windll.kernel32.GetCurrentProcess
        process.restype = ctypes.c_void_p
        ok = ctypes.windll.psapi.GetProcessMemoryInfo(ctypes.c_void_p(process()), ctypes.byref(state), state.size)
        return {"process_working_set_bytes": int(state.current), "process_peak_working_set_bytes": int(state.peak)} if ok else {}
    except AttributeError:
        return {}


def compare(runs, root, cfg):
    rows, ops, benchmarks = [], [], []
    for name, scores in runs.scores.items():
        metric = evaluate_scores(runs.y, scores)
        if runs.notes[name]["family"] in {"statistical", "unsupervised", "offline_rules"}:
            metric["brier"] = np.nan
        rows.append({"model": name, **metric, "fp_delta_vs_saved_v1": metric["fp"] - 1437,
                     "train_seconds": runs.notes[name].get("training_seconds"),
                     "feature_count": len(runs.features[name])})
        for policy, threshold in (
            ("recall_90", min_fpr_threshold(runs.y, scores, 405)),
            ("recall_matched_v1", metric["threshold"]),
            ("fpr_1pct", fixed_fpr(runs.y, scores, .01)),
            ("fpr_2pct", fixed_fpr(runs.y, scores, .02)),
            ("fpr_3.2256pct", fixed_fpr(runs.y, scores, .032256)),
        ):
            high = max(threshold, fixed_fpr(runs.y, scores, .005))
            alerts, escalations = scores >= threshold, scores >= high
            ops.append({"model": name, "policy": policy, **at_threshold(runs.y, scores, threshold),
                        "high_threshold": high, "holding_count": int(alerts.sum()),
                        "holding_rate": float(alerts.mean()), "staff_review_count": int((alerts & ~escalations).sum()),
                        "automatic_explanation_count": int(escalations.sum()),
                        "automatic_explanation_rate": float(escalations.mean())})
        predict, frame = runs.predictions[name]
        tick = perf_counter()
        predict(frame)
        batch_ms = 1000 * (perf_counter() - tick)
        p50, p95, p99 = score_time(predict, frame.iloc[:1])
        benchmarks.append({"model": name, "batch_rows": len(frame), "batch_ms": batch_ms,
                           "p50_ms": p50, "p95_ms": p95, "p99_ms": p99,
                           "model_bytes": runs.notes[name].get("model_bytes"),
                           "shared_bundle_bytes": runs.notes[name].get("bundle_bytes"), **process_memory()})
    saved = runs.scores["EXP-00_V1"]
    ops.append({"model": "EXP-00_V1", "policy": "saved_policy",
                **at_threshold(runs.y, saved, cfg["detection_threshold"]),
                "high_threshold": cfg["high_risk_threshold_candidate"],
                "holding_count": int((saved >= cfg["detection_threshold"]).sum()),
                "holding_rate": float((saved >= cfg["detection_threshold"]).mean()),
                "staff_review_count": int(((saved >= cfg["detection_threshold"]) &
                                           (saved < cfg["high_risk_threshold_candidate"])).sum()),
                "automatic_explanation_count": int((saved >= cfg["high_risk_threshold_candidate"]).sum()),
                "automatic_explanation_rate": float((saved >= cfg["high_risk_threshold_candidate"]).mean())})
    comparison = pd.DataFrame(rows).set_index("model")
    comparison.to_csv(root / "results/model_comparison.csv")
    pd.DataFrame(ops).to_csv(root / "results/threshold_analysis.csv", index=False)
    performance = pd.DataFrame(benchmarks).set_index("model")
    performance.to_csv(root / "results/inference_benchmark.csv")
    comparisons = [name for name in comparison.index if name.startswith(("EXP-00", "EXP-01", "EXP-02",
                                                                            "EXP-03", "EXP-04", "EXP-05", "EXP-06"))]
    comparison.loc[comparisons].to_csv(root / "results/feature_experiment_results.csv")
    history = [{"experiment_id": name, **note, "features": json.dumps(runs.features[name]),
                "baseline_delta_ap": comparison.loc[name, "ap"] - comparison.loc["EXP-00_V1", "ap"],
                "selection_basis": "Temporal group gain, fixed operating points and validation trade-offs",
                "data_feature_manifest": "../config/manifest.json",
                "validation_ap": comparison.loc[name, "ap"], "validation_fp": comparison.loc[name, "fp"]}
               for name, note in runs.notes.items()]
    pd.DataFrame(history).to_csv(root / "results/experiment_history.csv", index=False)
    keep = []
    for name, m in comparison.iterrows():
        dominated = ((comparison.ap >= m.ap) & (comparison.fp <= m.fp) & (comparison.tp >= m.tp) &
                     ((comparison.ap > m.ap) | (comparison.fp < m.fp) | (comparison.tp > m.tp))).any()
        if not dominated:
            keep.append(name)
    comparison.loc[keep].to_csv(root / "results/pareto_frontier.csv")
    return comparison, performance, pd.DataFrame(ops)


def analyze_data(root, data, raw, prepared):
    d = data.copy()
    d["hour"] = d.created_at.dt.hour
    d["history_bin"] = pd.cut(d.history_count, [-1, 0, 4, 15, np.inf], labels=["0", "1-4", "5-15", "16+"])
    for cols, name in [(["split", "request_type", "target"], "type"),
                       (["split", "hour", "target"], "hour"),
                       (["split", "history_bin", "target"], "history"),
                       (["split", "recipient_unseen", "target"], "recipient")]:
        d.groupby(cols, observed=True, dropna=False).size().rename("rows").to_csv(root / f"results/distribution_{name}.csv")
    per_account = raw.groupby(["split", "account_id"], observed=True).agg(
        transactions=("amount", "size"), fraud_fraction=("target", "mean"), avg_amount=("amount", "mean"))
    per_account.groupby(level=0).quantile([0, .1, .5, .9, 1]).to_csv(root / "results/account_quantiles.csv")
    trained = set(raw.loc[raw.split.ne("validation"), "account_id"])
    age = raw.loc[raw.split.eq("validation"), ["account_id", "target"]]
    age.groupby([age.account_id.isin(trained).rename("observed_before_validation"), "target"]).size().to_csv(
        root / "results/new_account_distribution.csv")
    train, valid = d[d.split.eq("train")], d[d.split.eq("validation")]
    features = [c for c in d if c in COLUMNS or c.startswith("all_")]
    drift = []
    for column in features:
        a, b = train[column].dropna(), valid[column].dropna()
        ks = ks_2samp(a, b).statistic if len(a) and len(b) else np.nan
        drift.append({"feature": column, "ks": ks, "train_missing": train[column].isna().mean(),
                      "validation_missing": valid[column].isna().mean(), "infinite": int(np.isinf(d[column]).sum())})
    pd.DataFrame(drift).to_csv(root / "results/feature_drift.csv", index=False)
    correlation = train[features].corr(method="spearman")
    correlation.to_csv(root / "results/feature_correlation.csv")
    labels, status = audit_label_exposure(d, raw, features + ["amount", "request_type"])
    labels.to_csv(root / "results/label_exposure.csv", index=False)
    status.to_csv(root / "results/outcome_label_association.csv", index=False)
    pd.crosstab(prepared.target, prepared.rule_prediction, margins=True).to_csv(
        root / "results/legacy_rule_label_overlap.csv")
    near = d[["split", "request_type", "amount", "target"]].copy()
    near["amount_bucket"] = pd.cut(near.amount, [0, 100000, 500000, 1000000, 3000000, np.inf],
                                   include_lowest=True)
    near.groupby(["split", "request_type", "amount_bucket", "target"], observed=True).size().to_csv(
        root / "results/amount_overlap.csv")
    output_chart(root, "split_and_class_distribution",
                 lambda ax: d.groupby(["split", "target"]).size().unstack().plot.bar(ax=ax, logy=True))
    def hist(ax):
        for target, rows in valid.groupby("target"):
            ax.hist(np.log10(rows.amount.clip(lower=1)), bins=36, density=True, alpha=.45, label=str(target))
        ax.set(xlabel="Log10 amount", ylabel="Density", title="Validation amount by label")
        ax.legend()
    output_chart(root, "amount_distribution", hist)
    def heat(ax):
        artist = ax.imshow(correlation, vmin=-1, vmax=1, cmap="coolwarm")
        ax.set(xticks=range(len(features)), yticks=range(len(features)))
        ax.set_xticklabels(features, rotation=90, fontsize=6)
        ax.set_yticklabels(features, fontsize=6)
        ax.figure.colorbar(artist, ax=ax, shrink=.7)
    output_chart(root, "feature_correlation", heat, (13, 11))
    anonym = raw.loc[raw.account_id.isin(raw.account_id.drop_duplicates().sample(5, random_state=42))].copy()
    anonym["profile"] = pd.factorize(anonym.account_id, sort=True)[0] + 1
    anonym["hour"] = anonym.created_at.dt.hour
    output_chart(root, "account_hour_profiles", lambda ax: anonym.groupby(["hour", "profile"]).size().unstack(
        fill_value=0).plot(ax=ax, marker=".", title="Five anonymized account hour profiles"))
    output_chart(root, "account_amount_profiles", lambda ax: anonym.assign(
        amount=np.log10(anonym.amount.clip(lower=1))).boxplot(column="amount", by="profile", ax=ax))


def explain(root, runs, comparison, chosen):
    importance, groups, local = [], [], []
    for name in dict.fromkeys(["EXP-07_lightgbm", "EXP-08_xgboost", "EXP-09_catboost", chosen]):
        if name not in runs.fits:
            continue
        model = runs.fits[name]
        cols = runs.features[name]
        all_x = runs.valid[cols]
        flags = runs.scores[name] >= comparison.loc[name, "threshold"]
        errors = np.select([flags & (runs.y == 0), ~flags & (runs.y == 1)], ["FP", "FN"], default="correct")
        sample = all_x.sample(1200, random_state=42)
        if hasattr(model, "booster_"):
            contrib = model.booster_.predict(sample, pred_contrib=True)
            predicted_margin = model.booster_.predict(sample, raw_score=True)
        elif hasattr(model, "get_booster"):
            matrix = xgb.DMatrix(sample)
            contrib = model.get_booster().predict(matrix, pred_contribs=True)
            predicted_margin = model.get_booster().predict(matrix, output_margin=True)
        else:
            contrib = model.get_feature_importance(cb.Pool(sample), type="ShapValues")
            predicted_margin = model.predict(sample, prediction_type="RawFormulaVal")
        np.testing.assert_allclose(contrib.sum(axis=1), predicted_margin, rtol=1e-4, atol=1e-4)
        contribution = pd.DataFrame(contrib[:, :-1], columns=cols, index=sample.index)
        ordered = contribution.abs().mean().sort_values()
        importance.extend({"model": name, "feature": c, "mean_abs_shap": ordered[c],
                           "native_importance": float(model.feature_importances_[cols.index(c)])} for c in cols)
        for group, names in {**GROUPS, "all_amount": ["all_" + c for c in GROUPS["amount"]],
                             "baseline": [c for c in cols if c not in COLUMNS and not c.startswith("all_")]}.items():
            column_list = [c for c in names if c in contribution]
            groups.append({"model": name, "group": group,
                           "sum_mean_abs_shap": contribution[column_list].abs().mean().sum()})
        sampled_errors = pd.Series(errors, index=all_x.index).loc[sample.index]
        for kind in ("FP", "FN"):
            for rank, (query, factors) in enumerate(contribution.loc[sampled_errors.eq(kind)].head(10).iterrows(), 1):
                for feat in factors.abs().nlargest(4).index:
                    local.append(dict(model=name, outcome=kind, anonymous_example=rank, feature=feat, log_odds_delta=factors[feat]))
        if name == chosen or (chosen not in runs.fits and name == "EXP-07_lightgbm"):
            best = ordered.tail(14)
            output_chart(root, "shap_summary", lambda ax: best.plot.barh(ax=ax, xlabel="Mean absolute TreeSHAP"))
            def beeswarm(ax):
                rng = np.random.default_rng(42)
                for i, col in enumerate(best.index):
                    vals = sample[col]
                    rank = vals.rank(pct=True).fillna(.5)
                    ax.scatter(contribution[col], i + rng.normal(0, .085, len(sample)), s=4, alpha=.42,
                               c=rank, cmap="coolwarm", vmin=0, vmax=1)
                ax.set(yticks=range(len(best)), yticklabels=best.index, xlabel="SHAP contribution to raw margin",
                       title=f"{name} Validation TreeSHAP")
            output_chart(root, "shap_beeswarm", beeswarm, (10, 7))
    pd.DataFrame(importance).to_csv(root / "results/feature_importance.csv", index=False)
    pd.DataFrame(groups).to_csv(root / "results/shap_groups.csv", index=False)
    pd.DataFrame(local).to_csv(root / "results/shap_anonymized_cases.csv", index=False)


def errors(root, runs, data, comparison, pick, challenger, cfg):
    valid = data.loc[data.split.eq("validation")].copy()
    valid["hour"] = valid.created_at.dt.hour
    valid["history_bin"] = pd.cut(valid.history_count, [-1, 0, 4, 15, np.inf])
    valid["amount_bin"] = pd.cut(valid.amount, [0, 100000, 500000, 1000000, 3000000, np.inf])
    valid["rarity_bin"] = pd.cut(valid.time_rarity, [-1, 2, 3, 4, np.inf])
    records = []
    for name in dict.fromkeys(["EXP-00_V1", "V2", pick, challenger]):
        threshold = cfg["detection_threshold"] if name == "EXP-00_V1" else comparison.loc[name, "threshold"]
        flag = runs.scores[name] >= threshold
        outcome = np.select([flag & (runs.y == 1), ~flag & (runs.y == 0), flag], ["TP", "TN", "FP"], default="FN")
        valid["outcome"], valid["score"] = outcome, runs.scores[name]
        for dimension in ("request_type", "hour", "amount_bin", "history_bin", "rarity_bin", "recipient_unseen"):
            groups = valid.assign(value=valid[dimension].astype("string").fillna("missing")).groupby(
                ["value", "outcome"], observed=True).score.agg(["size", "median"]).reset_index()
            records.extend(groups.assign(model=name, dimension=dimension).to_dict("records"))
    result = pd.DataFrame(records)
    result.to_csv(root / "results/error_segments.csv", index=False)
    initial = runs.scores["EXP-00_V1"] >= cfg["detection_threshold"]
    disagreement = []
    for name in dict.fromkeys([pick, challenger]):
        final = runs.scores[name] >= comparison.loc[name, "threshold"]
        table = pd.DataFrame({"request_type": valid.request_type, "target": valid.target,
                              "v1_alert": initial, "candidate_alert": final})
        disagreement.append(table.groupby(list(table), observed=True).size().rename("count").reset_index().assign(model=name))
    pd.concat(disagreement, ignore_index=True).to_csv(root / "results/error_disagreements.csv", index=False)
    chart_data = result.loc[result.dimension.eq("request_type") & result.outcome.isin(["FP", "FN"])].copy()
    from fds_model.features import DEPOSIT, TRANSFER, WITHDRAWAL
    chart_data["value"] = chart_data.value.replace({DEPOSIT: "Deposit", WITHDRAWAL: "Withdrawal", TRANSFER: "Transfer"})
    output_chart(root, "false_positives_and_negatives", lambda ax: chart_data.pivot_table(
        index=["value", "outcome"], columns="model", values="size", aggfunc="sum", fill_value=0).plot.bar(ax=ax))


def charts(root, runs, comparison, bench, operations, chosen):
    finalists = list(dict.fromkeys(["EXP-00_V1", "V2", "EXP-07_lightgbm",
                                   "EXP-08_xgboost", "EXP-09_catboost", "EXP-12_stacking", chosen]))
    for name in ("ap", "recall", "precision", "fpr"):
        output_chart(root, f"model_{name}", lambda ax: comparison.loc[finalists, name].plot.bar(
            ax=ax, title=f"Validation {name} at at least 409 TP" if name != "ap" else "Validation AP"))
    output_chart(root, "feature_group_performance", lambda ax: comparison.loc[
        comparison.index.str.startswith(("EXP-01", "EXP-02", "EXP-03", "EXP-04", "EXP-05", "EXP-06")),
        "ap"].plot.bar(ax=ax, title="Validation fixed-parameter feature experiments"), (12, 6))
    for kind in ("pr", "roc"):
        def plot(ax):
            for name in finalists:
                score = runs.scores[name]
                if kind == "pr":
                    p, r, _ = precision_recall_curve(runs.y, score)
                    ax.plot(r, p, label=name)
                    ax.set(xlabel="Recall", ylabel="Precision", title="Validation precision-recall")
                else:
                    fpr, tpr, _ = roc_curve(runs.y, score)
                    ax.plot(fpr, tpr, label=name)
                    ax.set(xlabel="FPR", ylabel="TPR", title="Validation ROC")
            ax.legend(fontsize=7)
        output_chart(root, f"{kind}_curve", plot)
    m = comparison.loc[chosen]
    output_chart(root, "confusion_matrix", lambda ax: ConfusionMatrixDisplay(
        np.asarray([[m.tn, m.fp], [m.fn, m.tp]], dtype=int)).plot(ax=ax, colorbar=False), (5, 5))
    def calibration(ax):
        ax.plot([0, 1], [0, 1], ":", color="gray")
        for name in ("EXP-13_raw", "EXP-13_platt", "EXP-13_isotonic",
                     "EXP-13_safe_raw", "EXP-13_safe_platt", "EXP-13_safe_isotonic"):
            observed, mean = calibration_curve(runs.y, runs.scores[name], n_bins=12, strategy="quantile")
            ax.plot(mean, observed, marker=".", label=name)
        ax.set(xlabel="Mean score", ylabel="Observed fraction", title="Validation calibration")
        ax.legend()
    output_chart(root, "calibration_curve", calibration)
    curve = ["EXP-07_learning_25", "EXP-07_learning_50", "EXP-07_learning_75", "EXP-07_lightgbm"]
    seed = ["EXP-07_lightgbm", "EXP-07_seed_17", "EXP-07_seed_77", "EXP-07_seed_2026"]
    output_chart(root, "learning_curve", lambda ax: ax.plot(
        [runs.notes[name]["training_rows"] for name in curve], comparison.loc[curve, "ap"], marker="o"))
    output_chart(root, "seed_stability", lambda ax: comparison.loc[seed, "ap"].plot.bar(ax=ax))
    comparison.loc[seed, ["ap", "fp", "fn"]].agg(["mean", "std"]).to_csv(root / "results/seed_stability.csv")
    opt = pd.read_csv(root / "results/optuna_results.csv")
    def optimization(ax):
        for family, rows in opt.groupby("family"):
            ax.plot(rows.number, rows.value.cummax(), marker=".", label=family)
        ax.set(xlabel="Trial number", ylabel="Cumulative best Train-holdout AP")
        ax.legend()
    output_chart(root, "optuna_optimization_history", optimization)
    output_chart(root, "holding_and_explanation_rates", lambda ax: operations.loc[operations.model.eq(chosen)].set_index(
        "policy")[["holding_rate", "automatic_explanation_rate"]].plot.bar(ax=ax))
    def latency(ax):
        bench.loc[finalists, "p95_ms"].plot.bar(ax=ax, color="steelblue")
        ax.set_ylabel("Single-row P95 ms")
        other = ax.twinx()
        other.plot(range(len(finalists)), bench.loc[finalists, "model_bytes"] / 1024, "o-", color="darkorange")
        other.set_ylabel("Serialized model KiB")
    output_chart(root, "inference_model_size", latency)


def synthetic_stress(root, runs, selected, cfg):
    """Out-of-design paired stresses. Score rank movements, not fraud prevalence."""
    from fds_model.features import COMPLETED, DEPOSIT, TRANSFER, compute_features
    from fds_model.legacy import rebuild_legacy
    from fds_model.personal import generate

    rng = np.random.default_rng(2609)
    events, queries = [], []
    for scenario in ("large_amount", "new_recipient", "activity_burst", "unusual_hour"):
        for i in range(24):
            typical = int(rng.integers(60000, 140000))
            for variant in ("reference", "stress"):
                account = f"{scenario}_{i}_{variant}"
                stressed = variant == "stress"
                current = pd.Timestamp("2026-11-14 15:00")
                if stressed and scenario == "unusual_hour":
                    current = current.replace(hour=3)
                for j in range(18):
                    timestamp = pd.Timestamp("2026-11-14 15:00") - pd.Timedelta(days=19-j, minutes=5*j)
                    if stressed and scenario == "activity_burst" and j >= 13:
                        timestamp = current - pd.Timedelta(minutes=4*(18-j))
                    kind = DEPOSIT if j % 4 == 0 else TRANSFER
                    events.append((f"{account}_{j}", account, kind, typical + 250*j,
                                   "regular" if kind == TRANSFER else None,
                                   timestamp, timestamp + pd.Timedelta(seconds=2), COMPLETED))
                amount = typical * 5 if stressed and scenario == "large_amount" else typical
                recipient = "novel" if stressed and scenario == "new_recipient" else "regular"
                key = f"{account}_query"
                events.append((key, account, TRANSFER, amount, recipient, current, pd.NaT, "pending"))
                queries.append((key, scenario, i, variant))
    raw = pd.DataFrame(events, columns=["request_id", "account_id", "request_type", "amount", "to_account_no",
                                        "created_at", "processed_at", "status"]).set_index("request_id")
    query = pd.DataFrame(queries, columns=["request_id", "scenario", "pair", "variant"]).set_index("request_id")
    personal, *_ = generate(raw)
    all_amount, *_ = generate(raw, same_type=False)
    frame = (raw[["amount", "request_type"]].join(rebuild_legacy(raw)).join(compute_features(raw))
             .join(personal).join(all_amount[GROUPS["amount"][2:]].add_prefix("all_"))).loc[query.index]
    frame["request_type"] = pd.Categorical(frame.request_type, categories=cfg["request_type_categories"])
    predict_v2, _ = runs.predictions["V2"]
    query["V2"] = predict_v2(frame[runs.features["V2"]])
    predict_selected, _ = runs.predictions[selected]
    frame["request_type"] = frame.request_type.cat.codes
    query[selected] = predict_selected(frame)
    grouped = query.pivot(index=["scenario", "pair"], columns="variant", values=["V2", selected])
    output = []
    for name in ("V2", selected):
        delta = grouped[name]["stress"] - grouped[name]["reference"]
        for scenario, values in delta.groupby(level=0):
            output.append({"model": name, "scenario": scenario, "pairs": len(values),
                           "median_score_delta": values.median(), "fraction_higher": values.gt(0).mean()})
    pd.DataFrame(output).to_csv(root / "results/synthetic_stress_pairs.csv", index=False)


def shift_recovery(root, runs, cfg):
    """A bounded second pass after the external Validation flow-family failure."""
    from sklearn.isotonic import IsotonicRegression
    from sklearn.linear_model import LogisticRegression
    from sklearn.metrics import roc_auc_score
    from fds_model.training.v3_models import train_model

    baseline = runs.features["EXP-00_safe_base"]
    fixed = {key: value for key, value in cfg["model_parameters"].items()
             if key not in {"random_state", "n_jobs", "verbosity"}}
    fit_params = {**fixed, "scale_pos_weight": 1.3}
    columns = {
        "REC-01_baseline": baseline,
        "REC-02_amount_percentile": baseline + ["account_amount_percentile", "amount_robust_zscore"],
        "REC-03_personal_time": baseline + ["hour_probability", "weekday_probability"],
        "REC-04_recipient": baseline + ["recipient_last_gap", "recipient_familiarity"],
        "REC-05_combined": baseline + ["account_amount_percentile", "hour_probability", "recipient_familiarity"],
    }
    for name, inputs in columns.items():
        params = {**fit_params, "n_estimators": 21 if name == "REC-01_baseline" else 13}
        runs.fit(name, "lightgbm", params, inputs)
        runs.notes[name]["selection_stage"] = "External Validation flow-group failure follow-up"
    records = []
    for column in dict.fromkeys([*GROUPS["flow"], *GROUPS["amount"], *GROUPS["personal_time"]]):
        tr, va = runs.train[column], runs.valid[column]
        fill = tr.median()
        if pd.isna(fill):
            continue
        a, b = tr.fillna(fill), va.fillna(fill)
        direction = 1 if roc_auc_score(runs.train.target, a) >= .5 else -1
        records.append({"feature": column, "train_selected_direction": direction,
                        "train_ap": average_precision_score(runs.train.target, a * direction),
                        "validation_ap": average_precision_score(runs.y, b * direction)})
    pd.DataFrame(records).to_csv(root / "results/shift_recovery_diagnostics.csv", index=False)
    cuts = json.loads((root / "config/temporal_splits.json").read_text(encoding="utf-8"))["cutoffs"]
    core = runs.train.loc[runs.train.created_at.lt(pd.Timestamp(cuts[0]))]
    cal = runs.train.loc[runs.train.created_at.ge(pd.Timestamp(cuts[2]))]
    base = train_model("lightgbm", fit_params, core[baseline], core.target, 42, runs.threads)
    margin = base.predict(cal[baseline], raw_score=True)
    platt = LogisticRegression().fit(margin[:, None], cal.target)
    iso = IsotonicRegression(out_of_bounds="clip").fit(margin, cal.target)
    import joblib
    joblib.dump({"base": base, "features": baseline, "platt": platt, "isotonic": iso},
                root / "models/recovery_calibration.joblib", compress=3)
    runs.add("EXP-13_safe_raw", lambda x: base.predict_proba(x[baseline])[:, 1], runs.valid,
             {"family": "raw_recovery"}, baseline)
    runs.add("EXP-13_safe_platt", lambda x: platt.predict_proba(
        base.predict(x[baseline], raw_score=True)[:, None])[:, 1], runs.valid,
        {"family": "platt_recovery"}, baseline)
    runs.add("EXP-13_safe_isotonic", lambda x: iso.predict(base.predict(x[baseline], raw_score=True)),
             runs.valid, {"family": "isotonic_recovery"}, baseline)
    return list(columns)


def finish(args, root, runs, data, raw, prepared, cfg, partitions):
    from fds_model.training import v3_documents

    report_sources = {}
    for path in (Path(__file__), Path(v3_documents.__file__)):
        with path.open("rb") as stream:
            report_sources[path.name] = hashlib.file_digest(stream, "sha256").hexdigest()
    (root / "config/report_sources.json").write_text(json.dumps(report_sources, indent=2), encoding="utf-8")
    observed_schema = pd.read_csv(args.csv, nrows=0).columns.tolist()
    expected_schema = "request_id request_no split account_id request_type amount to_account_no created_at processed_at status target".split()
    inventory = {"ordered_csv_columns": observed_schema, "schema_matches": observed_schema == expected_schema,
                 "development_counts": raw.groupby("split").target.agg(["size", "sum"]).to_dict("index"),
                 "independent_test_id_count": 45000}
    (root / "results/input_schema.json").write_text(json.dumps(inventory, indent=2), encoding="utf-8")
    recovery = shift_recovery(root, runs, cfg)
    comparison, bench, operations = compare(runs, root, cfg)
    trained = ["EXP-07_lightgbm", "EXP-08_xgboost", "EXP-09_catboost", *recovery]
    v1, v2 = comparison.loc["EXP-00_V1"], comparison.loc["V2"]
    # Research promotion requires better AP and lower FP than both saved baselines.
    qualified = [name for name in trained if comparison.loc[name, "ap"] > max(v1.ap, v2.ap)
                 and comparison.loc[name, "fp"] < min(v1.fp, v2.fp)]
    chosen = min(qualified or trained, key=lambda n: (comparison.loc[n, "fp"], -comparison.loc[n, "ap"]))
    pick = chosen if qualified else "V2"
    analyze_data(root, data, raw, prepared)
    explain(root, runs, comparison, chosen)
    errors(root, runs, data, comparison, pick, chosen, cfg)
    synthetic_stress(root, runs, chosen, cfg)
    charts(root, runs, comparison, bench, operations, chosen)
    info = {"research_candidate": pick, "v3_challenger": chosen, "test_evaluated": False,
            "operating_policy_approved": False, "candidate_features": runs.features[chosen],
            "candidate_model": f"models/{chosen}.joblib",
            "threshold_comparable_to_v1": float(comparison.loc[chosen, "threshold"]), **partitions}
    (root / "config/candidate.json").write_text(json.dumps(info, indent=2), encoding="utf-8")
    v3_documents.write_reports(args, root, runs, comparison, bench, operations, chosen, pick, partitions)
    print(f"Reports saved. V3 challenger {chosen}, research candidate {pick}: {root}", flush=True)
