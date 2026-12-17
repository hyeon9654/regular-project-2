"""Read-only V1–V3 follow-up and export a separate development handoff."""
import argparse
import hashlib
import json
from pathlib import Path

import joblib
import lightgbm as lgb
import numpy as np
import pandas as pd
from scipy.stats import ks_2samp
from sklearn.metrics import average_precision_score

from fds_model.deep_data import FdsDataset, LENGTHS, PERSONAL
from fds_model.training.followup_eval import FPR_CAP, metrics, operating_points, validate_predictions


def read_json(path):
    return json.loads(path.read_text(encoding="utf-8"))


def digest(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def load_identity(csv, deep):
    # Project away target and all post-request fields before parsing.
    columns = ["request_id", "account_id", "split", "request_type", "amount", "created_at", "to_account_no"]
    parts = [chunk.loc[chunk.split.isin(["warmup", "train", "validation"])] for chunk in
             pd.read_csv(csv, usecols=columns, dtype={"request_id": "string", "account_id": "string",
                                                      "to_account_no": "string"}, chunksize=60000)]
    raw = pd.concat(parts, ignore_index=True)
    raw["created_at"] = pd.to_datetime(raw.created_at, format="mixed")
    raw = raw.sort_values(["account_id", "created_at", "request_id"], kind="stable", ignore_index=True)
    if raw.request_id.isna().any() or not raw.request_id.is_unique:
        raise ValueError("Missing or duplicate source ID")
    events = pd.read_parquet(deep / "sequence_events.parquet")
    query = pd.read_parquet(deep / "sequence_queries.parquet")
    pos = query.event_position.to_numpy()
    for key in ("request_type", "split", "amount"):
        np.testing.assert_array_equal(raw[key].to_numpy(), events[key].to_numpy())
    np.testing.assert_array_equal(raw.created_at.array.asi8, events.event_time_ns)
    index = np.arange(len(raw))
    account_start = np.maximum.accumulate(np.where(raw.account_id.ne(raw.account_id.shift()).fillna(True), index, 0))
    history_stop = np.maximum.accumulate(np.where(
        raw.created_at.ne(raw.created_at.shift()) | (account_start == index), index, 0))
    np.testing.assert_array_equal(account_start, events.account_start)
    np.testing.assert_array_equal(history_stop, events.history_stop)
    gap = np.full(len(events), np.nan)
    prior = history_stop > account_start
    time = events.event_time_ns.to_numpy()
    gap[prior] = (time[prior] - time[history_stop[prior] - 1]) / 1e9
    np.testing.assert_allclose(gap, events.gap_seconds, rtol=0, atol=1e-10)
    linked = events.same_recipient_prior_position.to_numpy()
    has_link = linked >= 0
    for key in ("account_id", "to_account_no", "request_type"):
        np.testing.assert_array_equal(raw[key].iloc[np.flatnonzero(has_link)].to_numpy(),
                                      raw[key].iloc[linked[has_link]].to_numpy())
    pd.testing.assert_series_equal(raw.split.iloc[pos].reset_index(drop=True), query.split, check_names=False)
    interface = raw.iloc[pos][["request_id", "split"]].reset_index(drop=True)
    interface.insert(0, "event_position", pos)
    return raw, interface, query


def predict(root, valid, ref_order):
    v1 = root / "backup/V1"
    v2 = root / "FINK_FDS_V2"
    v3 = root / "FINK_FDS_V3"
    c1 = read_json(v1 / "config/model_config.json")
    c2 = read_json(v2 / "config/model_config.json")
    c2 = c2["models"][c2["recommended_model"]]
    c3 = read_json(v3 / "config/candidate.json")
    prep = pd.read_parquet(v1 / "data/fds_prepared.parquet", filters=[("split", "=", "validation")])
    prep["request_id"] = prep.request_id.astype("string")
    prep = prep.set_index("request_id")
    p1 = lgb.Booster(model_file=str(v1 / "models/final_lightgbm_model.txt")).predict(prep[c1["features"]], num_threads=3)
    np.testing.assert_allclose(p1, np.load(v1 / "results/final_val_probability.npy", allow_pickle=False), rtol=0, atol=1e-10)
    p1 = pd.Series(p1, index=prep.index).loc[ref_order].to_numpy()
    p2 = lgb.Booster(model_file=str(v2 / c2["path"])).predict(valid[c2["features"]], num_threads=3)
    encoded = valid.copy()
    encoded["request_type"] = pd.Categorical(valid.request_type, categories=c1["request_type_categories"]).codes
    p3 = joblib.load(v3 / c3["candidate_model"]).predict_proba(encoded[c3["candidate_features"]])[:, 1]
    return {"V1": p1, "V2": p2, "V3": p3}, encoded


def compare(root, ref, scores, out):
    mapping = {"V1": "EXP-00_V1", "V2": "V2", "V3": "REC-05_combined"}
    operations = pd.read_csv(root / "FINK_FDS_V3/results/threshold_analysis.csv")
    bench = pd.read_csv(root / "FINK_FDS_V3/results/inference_benchmark.csv").set_index("model")
    frame_v1 = ref.assign(probability=scores["V1"])
    v1_threshold, _ = operating_points(frame_v1.target, frame_v1.probability)
    type_tp = {kind: metrics(part, v1_threshold)["tp"] for kind, part in frame_v1.groupby("request_type", observed=True)}
    rows, cases = [], []
    for model, score in scores.items():
        frame = validate_predictions(ref, pd.DataFrame({"request_id": ref.request_id, "probability": score}))
        global_cut, cap_cut = operating_points(frame.target, frame.probability)
        recorded = operations.loc[operations.model.eq(mapping[model]) & operations.policy.eq("recall_matched_v1")].iloc[0]
        high = recorded.high_threshold
        bm = bench.loc[mapping[model]]
        for policy, cutoff in [("match_409", global_cut), ("fixed_fpr", cap_cut), ("type_match_v1", global_cut)]:
            pieces = []
            for kind, part in frame.groupby("request_type", observed=True):
                threshold = cutoff
                if policy == "type_match_v1":
                    threshold = (operating_points(part.target, part.probability, type_tp[kind])[0]
                                 if type_tp[kind] and part.target.nunique() == 2 else np.inf)
                pieces.append(part.assign(threshold=threshold, request_type=kind))
            joined = pd.concat(pieces).sort_index()
            if policy == "match_409":
                check = metrics(joined, cutoff)
                if any(check[key] != recorded[key] for key in ("tp", "fp", "fn", "tn")):
                    raise ValueError("Restored model differs from previous matched point")
                cases.append(joined.assign(model=model, alert=joined.probability.ge(joined.threshold)))
            for kind, part in [("ALL", joined), *joined.groupby("request_type", observed=True)]:
                alert = part.probability.ge(part.threshold)
                automatic = alert & part.probability.ge(np.maximum(part.threshold, high))
                # A binary flag provides exact counts with independently varying per-type cutoffs.
                result = metrics(part.assign(probability=alert.astype(float)), .5)
                result.update({key: value for key, value in metrics(part, cutoff).items()
                               if key in {"ap", "roc_auc", "brier"}})
                rows.append(dict(model=model, policy=policy, request_type=kind,
                                 threshold=part.threshold.iloc[0] if kind != "ALL" or policy != "type_match_v1" else np.nan,
                                 historical_high_threshold=high, holding=int(alert.sum()),
                                 staff_review=int((alert & ~automatic).sum()), automatic_explanation=int(automatic.sum()),
                                 p50_ms=bm.p50_ms, p95_ms=bm.p95_ms, p99_ms=bm.p99_ms, model_bytes=bm.model_bytes,
                                 **result))
    summary = pd.DataFrame(rows)
    summary.to_csv(out / "transaction_type_comparison.csv", index=False)
    cases = pd.concat(cases, ignore_index=True)
    return summary, cases


def calibration(root, data, encoded, out):
    bundle = joblib.load(root / "FINK_FDS_V3/models/recovery_calibration.joblib")
    split = read_json(root / "FINK_FDS_V3/config/temporal_splits.json")
    hold = data.loc[data.split.eq("train") & data.created_at.ge(pd.Timestamp(split["cutoffs"][2]))].copy()
    hold["request_type"] = pd.Categorical(hold.request_type, categories=split["categories"]).codes
    rows = []
    for stage, frame in [("train_calibration", hold), ("validation", encoded)]:
        margin = bundle["base"].predict(frame[bundle["features"]], raw_score=True)
        raw = bundle["base"].predict_proba(frame[bundle["features"]])[:, 1]
        for method, p in [("raw", raw), ("platt", bundle["platt"].predict_proba(margin[:, None])[:, 1]),
                          ("isotonic", bundle["isotonic"].predict(margin))]:
            y = frame.target.to_numpy()
            rows.append(dict(stage=stage, method=method, rows=len(y), prevalence=y.mean(),
                             mean_score=p.mean(), unique_scores=len(np.unique(p)), brier=np.mean((p-y)**2),
                             normal_mse=np.mean(p[y==0]**2), positive_mse=np.mean((p[y==1]-1)**2),
                             ap=average_precision_score(y, p),
                             below_isotonic_fit_range=np.mean(margin < bundle["isotonic"].X_min_),
                             above_isotonic_fit_range=np.mean(margin > bundle["isotonic"].X_max_)))
    output = pd.DataFrame(rows)
    output.to_csv(out / "calibration_diagnostics.csv", index=False)
    return output


def distribution(data, raw, out):
    ids = raw.set_index("request_id").loc[data.index, ["account_id"]]
    d = data[["split", "target", "request_type", "amount", "created_at", "history_count",
              "request_count_7d", "same_type_count_7d", "prior_amount_7d", "time_since_last_transaction"]].join(ids)
    table = d.groupby(["split", "request_type", "target"], observed=True).amount.agg(
        rows="size", amount_median="median", amount_sum="sum").reset_index()
    table.to_csv(out / "type_label_distribution.csv", index=False)
    account = d.groupby(["split", "account_id"], observed=True).agg(requests=("target", "size"),
                     anomaly_rate=("target", "mean"), median_amount=("amount", "median"))
    account.groupby(level=0).quantile([.1,.5,.9,.99]).to_csv(out / "account_distribution_quantiles.csv")
    train, val = (d.loc[d.split.eq(split)] for split in ("train", "validation"))
    shared = set(train.account_id) & set(val.account_id)
    drift = []
    for feature in ("amount", "history_count", "request_count_7d", "same_type_count_7d",
                    "prior_amount_7d", "time_since_last_transaction"):
        for label in (0, 1):
            a, b = (part.loc[part.target.eq(label), feature].dropna() for part in (train, val))
            drift.append(dict(feature=feature, label=label, train_median=a.median(), validation_median=b.median(),
                              ks=ks_2samp(a, b).statistic))
    drift = pd.DataFrame(drift)
    drift.to_csv(out / "conditional_drift.csv", index=False)
    # Match the validation class prior while retaining Train feature distributions.
    weights = np.where(train.target.eq(1), .01 / .10, .99 / .90)
    base = train.request_count_7d.to_numpy()
    ap = [average_precision_score(train.target, base),
          average_precision_score(train.target, base, sample_weight=weights),
          average_precision_score(val.target, val.request_count_7d)]
    portions = d.assign(month=d.created_at.dt.to_period("M").astype(str)).groupby(
        ["split","month"], observed=True).target.agg(["size","sum","mean"])
    portions.to_csv(out / "monthly_prevalence.csv")
    return table, drift, ap, len(shared), train.account_id.nunique(), val.account_id.nunique()


def compare_stability(cases, raw, out):
    """Pair account-cluster resamples at the fixed Validation decision points."""
    ids = raw.set_index("request_id").account_id
    cases = cases.assign(account=cases.request_id.map(ids),
                         false_alert=cases.alert & cases.target.eq(0),
                         missed=~cases.alert & cases.target.eq(1))
    counts = cases.groupby(["account", "model"])[["false_alert", "missed"]].sum().unstack("model")
    generator = np.random.default_rng(42)
    records = []
    for candidate, base in (("V2", "V1"), ("V3", "V2")):
        for metric in ("false_alert", "missed"):
            differences = (counts[(metric, candidate)] - counts[(metric, base)]).to_numpy()
            sampled = [generator.choice(differences, size=len(differences)).sum() for _ in range(1000)]
            records.append(dict(candidate=candidate, reference=base, metric=metric,
                                observed_delta=int(differences.sum()),
                                p025=float(np.quantile(sampled, .025)), p975=float(np.quantile(sampled, .975))))
    pd.DataFrame(records).to_csv(out / "validation_paired_bootstrap.csv", index=False)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--workspace", type=Path, required=True)
    parser.add_argument("--csv", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    root, out = args.workspace, args.output
    out.mkdir(exist_ok=False)
    v3 = root / "FINK_FDS_V3"
    raw, identity, query = load_identity(args.csv, v3 / "data")
    data = pd.read_parquet(v3 / "data/personal_features.parquet", filters=[("split", "in", ["train", "validation"])])
    data.index = data.index.astype("string")
    canonical = pd.read_parquet(root / "backup/V1/data/fds_prepared.parquet",
                                columns=["request_id", "split", "target"],
                                filters=[("split", "in", ["train", "validation"])])
    canonical["request_id"] = canonical.request_id.astype("string")
    canonical = canonical.set_index("request_id").loc[data.index]
    np.testing.assert_array_equal(data[["split", "target"]], canonical[["split", "target"]])
    matched = data.loc[identity.request_id]
    np.testing.assert_array_equal(matched.split, query.split)
    np.testing.assert_array_equal(matched.target, query.target)
    np.testing.assert_allclose(matched[PERSONAL], query[PERSONAL], rtol=0, atol=0, equal_nan=True)
    identity.to_csv(out / "development_identity.csv", index=False)
    loader = FdsDataset(v3 / "data", out / "development_identity.csv")
    coverage = []
    for split in ("train", "validation"):
        ids = loader.rows(split)
        pos = loader.queries.event_position.to_numpy()[ids]
        count = loader.stop[pos] - loader.start[pos]
        for length in LENGTHS:
            for start in range(0, len(ids), 1024):
                batch = loader.batch(ids[start:start+1024], length)
                mask = batch["observed_mask"]
                np.testing.assert_array_equal(mask.sum(axis=1), np.minimum(count[start:start+1024], length))
                if np.any(batch["history_continuous"][~mask]) or not np.isfinite(batch["personal"]).all():
                    raise ValueError("Invalid padding or personal tensor")
            coverage.append(dict(split=split, length=length, rows=len(ids), no_history=int((count==0).sum()),
                                 full_fraction=float((count>=length).mean()),
                                 observed_fraction=float(np.minimum(count, length).mean()/length),
                                 median=float(np.median(count)), p90=float(np.quantile(count,.9)),
                                 maximum=int(count.max())))
    pd.DataFrame(coverage).to_csv(out / "sequence_coverage.csv", index=False)
    valid = data.loc[data.split.eq("validation")].sort_index()
    reference = valid[["split","target","request_type","amount"]].rename_axis("request_id").reset_index()
    reference.to_csv(out / "validation_manifest.csv", index=False)
    scores, encoded = predict(root, valid, reference.request_id)
    summary, cases = compare(root, reference, scores, out)
    cross = cases.groupby(["model", "request_type", "target", "alert"], observed=True).agg(
        amount_median=("amount","median"), amount_sum=("amount","sum"), score_median=("probability","median"),
        rows=("amount","size")).reset_index()
    cross.to_csv(out / "error_profiles.csv", index=False)
    pair = cases.pivot(index=["request_id", "request_type", "target", "amount"], columns="model",
                       values="alert").reset_index()
    pair.groupby(["request_type", "target", "V1", "V2", "V3"], observed=True).amount.agg(
        rows="size", amount_sum="sum", amount_median="median").to_csv(out / "paired_decisions.csv")
    compare_stability(cases, raw, out)
    stats = distribution(data, raw, out)
    cal = calibration(root, data, encoded, out)
    paths = [v3 / "data" / f"{name}.parquet" for name in ("sequence_events","sequence_queries","personal_features")]
    paths += [out / "development_identity.csv", out / "validation_manifest.csv"]
    (out / "manifest_sha256.json").write_text(json.dumps({p.name: digest(p) for p in paths}, indent=2), encoding="utf-8")
    from fds_model.training.followup_docs import write_reports
    write_reports(root, out, summary, stats, cal, coverage, cross)
    print(f"Completed development-only reports: {out}", flush=True)


if __name__ == "__main__":
    main()
