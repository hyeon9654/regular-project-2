"""Reproducible V4 factorial experiment. Research cohorts only."""
import argparse
import hashlib
import json
from pathlib import Path
from time import perf_counter

import lightgbm as lgb
import numpy as np
import pandas as pd
from scipy.stats import ks_2samp
from sklearn.metrics import average_precision_score

from fds_model.features import compute_features
from fds_model.legacy import rebuild_legacy
from fds_model.personal import GROUPS, generate
from fds_model.synthetic_v4 import HELD_OUT, SCHEMA, SETTINGS, VERSION, development, perturb
from fds_model.training.followup import predict
from fds_model.training.followup_eval import metrics, operating_points

ARMS = {"A": (True, False), "B": (False, True), "C": (True, True)}
GROUP_FEATURES = {
    "amount": GROUPS["amount"][3:],
    "time": GROUPS["personal_time"],
    "recipient": GROUPS["recipient"],
    "history": GROUPS["amount"][:3],
    "flow": GROUPS["flow"],
}


def sha(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def write(path, value):
    path.write_text(json.dumps(value, indent=2, ensure_ascii=False, allow_nan=False), encoding="utf-8")


def features(frame, categories, personal):
    base = frame[["amount", "request_type", "split", "target"]].join(rebuild_legacy(frame)).join(compute_features(frame))
    if personal:
        enriched, *_ = generate(frame)
        base = base.join(enriched)
    base["request_type"] = pd.Categorical(base.request_type, categories=categories)
    if base.request_type.isna().any():
        raise ValueError("Unknown category")
    return base


def audit_and_save(root, name, frame, meta, feats):
    dev = frame.split.eq("validation").any()
    folder = root / "data" / ("development_validation" if dev else "generated")
    frame = frame.sort_values(["created_at", "account_id"], kind="stable")
    frame.to_csv(folder / f"{name}.csv", index=True)
    frame.to_parquet(folder / f"{name}.parquet", compression="zstd")
    meta.to_parquet(root / "data/metadata" / f"{name}.parquet", index=False)
    feats.to_parquet(root / "data/features" / f"{name}.parquet", compression="zstd")


def summary(name, frame, meta=None):
    selected = frame[frame.split.ne("warmup")]
    labels = []
    history = selected.groupby("account_id", observed=True).amount.size()
    for label, rows in selected.groupby("target"):
        labels.append(dict(dataset=name, target=int(label), rows=len(rows), fraction=len(rows)/len(selected),
                           warmup=int(frame.split.eq("warmup").sum()), accounts=rows.account_id.nunique(),
                           account_median_requests=float(history.median()), amount_median=float(rows.amount.median()),
                           amount_p95=float(rows.amount.quantile(.95)), time_min=str(rows.created_at.min()),
                           time_max=str(rows.created_at.max()), transfers=int(rows.request_type.eq("\uc774\uccb4").sum()),
                           unique_recipients=int(rows.to_account_no.nunique()), missing_recipient=int(
                               (rows.request_type.eq("\uc774\uccb4") & rows.to_account_no.isna()).sum()),
                           missing_processed=int(rows.processed_at.isna().sum()),
                           duplicates=int(rows.reset_index().duplicated().sum())))
    return labels


def verify_pit(frame, base, cat):
    # Recompute deterministic account sample after truncating the time horizon and masking unavailable outcomes.
    cutoff = frame.created_at.median()
    ids = frame.account_id.drop_duplicates().sample(32, random_state=42)
    part = frame.loc[frame.account_id.isin(ids) & frame.created_at.le(cutoff)].copy()
    pending = part.processed_at.ge(cutoff) | part.processed_at.isna()
    part.loc[pending, "status"] = "unknown"
    personal = "history_count" in base
    replay = features(part, cat, personal)
    columns = list(replay.select_dtypes(include="number").columns)
    np.testing.assert_allclose(replay[columns], base.loc[replay.index, columns], rtol=1e-10, atol=1e-9, equal_nan=True)
    return len(part)


def timed(model, frame, columns, threads):
    start = perf_counter()
    score = model.predict(frame[columns], num_threads=threads)
    batch = 1000 * (perf_counter() - start)
    unit = frame.loc[:, columns].iloc[:1]
    samples = []
    for _ in range(21):
        start = perf_counter()
        model.predict(unit, num_threads=threads)
        samples.append(1000 * (perf_counter() - start))
    return score, batch, float(np.quantile(samples, .95))


def run(args):
    root = args.workspace / args.run_name
    root.mkdir(exist_ok=False)
    for directory in ("config","data/generated","data/metadata","data/features","data/development_validation",
                      "models","results","graphs","reports","experiments","logs","generators"):
        (root/directory).mkdir(parents=True, exist_ok=True)
    work = args.workspace
    legacy_path = work / "backup/V1/data/fds_prepared.parquet"
    src = pd.read_parquet(legacy_path, columns=SCHEMA, filters=[("split","in",["warmup","train"])])
    src["request_id"] = src.request_id.astype("string")
    src = src.set_index("request_id")
    src["account_id"] = src.account_id.astype("string")
    c2path = work / "FINK_FDS_V2/config/model_config.json"
    c2 = json.loads(c2path.read_text(encoding="utf-8"))
    model_info = c2["models"][c2["recommended_model"]]
    params = {key: value for key, value in model_info["parameters"].items() if key not in ("n_jobs", "random_state")}
    base_columns = model_info["features"]
    v3 = work / "FINK_FDS_V3"
    cfg3 = json.loads((v3 / "config/candidate.json").read_text(encoding="utf-8"))
    v3_columns = cfg3["candidate_features"]
    union = list(dict.fromkeys(base_columns + v3_columns + sum(GROUP_FEATURES.values(), [])))
    cat = c2["request_type_categories"]
    prior = work / "FINK_FDS_Followup_20261211_v1"
    ref_path = prior / "validation_manifest.csv"
    prior_hashes = json.loads((prior / "manifest_sha256.json").read_text(encoding="utf-8"))
    if sha(ref_path) != prior_hashes[ref_path.name]:
        raise ValueError("Validation manifest checksum mismatch")
    ref = pd.read_csv(ref_path, dtype={"request_id": "string"}).set_index("request_id")
    validation = pd.read_parquet(v3 / "data/personal_features.parquet", filters=[("split","=","validation")])
    validation.index = validation.index.astype("string")
    validation = validation.loc[ref.index]
    assert len(ref)==45000 and ref.target.sum()==450 and ref.index.is_unique
    np.testing.assert_array_equal(ref[["split","target","request_type","amount"]], validation[
        ["split","target","request_type","amount"]])
    train_ref = pd.read_parquet(v3 / "data/personal_features.parquet",
         columns=list(dict.fromkeys(["split","target"]+union)), filters=[("split","=","train")])
    legacy_scores, _ = predict(work, validation, ref.index)
    old_model = lgb.Booster(model_file=str(work / "FINK_FDS_V2" / model_info["path"]))
    metadata = {"version": VERSION, "generator_seeds": [42, 77], "model_seeds": [42, 77],
                "dev_seeds": [202, 411], "dev_prevalence": [.01, .03], "validation_sha256": sha(ref_path),
                "v2_config_sha256": sha(c2path), "source_schema": SCHEMA, "generator_settings": SETTINGS,
                "held_out_families": [HELD_OUT], "train_sizes": {"normal":189000, "anomaly":21000},
                "arms": ARMS, "threads": args.threads, "test_loaded": False}
    write(root/"config/settings.json", metadata)
    comparison, gen_results, type_rows, history, quality, comparison_data, drift, data_groups = [], [], [], [], [], [], [], []
    scores, models, dev_data, categorical_frame = {}, {}, {}, {}
    artifacts = {}
    for seed, rate in ((202,.01),(411,.03)):
        key = f"DEV-{seed}"
        frame, meta = development(seed, key, prevalence=rate)
        feat = features(frame, cat, False)
        audit_and_save(root, key, frame, meta, feat)
        quality.append(dict(dataset=key, replay_rows=verify_pit(frame, feat, cat)))
        comparison_data.extend(summary(key, frame, meta))
        register_data_groups(data_groups, key, frame, meta)
        mask = feat.split.eq("validation")
        dev_data[key] = (frame.loc[feat.index[mask]], feat.loc[mask], meta.set_index("request_id").loc[feat.index[mask]].scenario_id)

    def assess(name, score, truth, policy, cutoff, dataset, benchmark=None, group=None, metadata=None):
        frame = truth[["amount","target","request_type"]].assign(probability=score)
        row = dict(model=name, dataset=dataset, policy=policy, threshold=cutoff,
                   holding=int(np.count_nonzero(score>=cutoff)), **metrics(frame, cutoff),
                   **(benchmark or {}))
        (comparison if dataset == "legacy_validation" else gen_results).append(row)
        for kind, rows in frame.groupby("request_type", observed=True):
            type_rows.append(dict(model=name, dataset=dataset, policy=policy, group="request_type", value=kind,
                                  **metrics(rows, cutoff)))
        if group is not None:
            frame["history_bin"] = pd.cut(np.asarray(group), [-1,0,4,15,31,np.inf],
                                          labels=["0","1-4","5-15","16-31","32+"])
            for level, rows in frame.groupby("history_bin", observed=True):
                type_rows.append(dict(model=name, dataset=dataset, policy=policy, group="history", value=level,
                                      **metrics(rows, cutoff)))
        if metadata is not None:
            for scenario, rows in frame.loc[frame.target.eq(1)].groupby(metadata, observed=True):
                type_rows.append(dict(model=name,dataset=dataset,policy=policy,group="anomaly_scenario",
                                      value=scenario, **metrics(rows, cutoff)))

    def evaluate(name, score, benchmark=None):
        score = np.asarray(score)
        scores[name] = score
        for policy, threshold in zip(("match_409","fixed_fpr"), operating_points(ref.target, score)):
            assess(name, score, ref, policy, threshold, "legacy_validation", benchmark, validation.history_count)

    for key, score in legacy_scores.items():
        evaluate(key, score)
    evaluate("EXP-V4-00", legacy_scores["V2"], {"model_bytes":(work/"FINK_FDS_V2"/model_info["path"]).stat().st_size})
    cut_v2 = operating_points(ref.target, legacy_scores["V2"])[0]

    def eval_development(name, model, columns, threshold):
        for key, (frame, feat, scenarios) in dev_data.items():
            current = feat
            if not set(columns).issubset(current.columns):
                if key not in categorical_frame:
                    source = pd.read_parquet(root/"data/development_validation"/f"{key}.parquet")
                    categorical_frame[key] = features(source, cat, True).loc[feat.index]
                current = categorical_frame[key]
            score = model.predict(current[columns], num_threads=args.threads)
            # History count available from the underlying account sequence, independent of model input.
            source_path = root/"data/development_validation"/f"{key}.parquet"
            if key not in dev_history:
                event_rows = pd.read_parquet(source_path, columns=["account_id","created_at"])
                dev_history[key] = event_rows.groupby("account_id").created_at.rank(method="min") - 1
            counts = dev_history[key].loc[frame.index]
            assess(name, score, frame, "frozen_legacy_409", threshold, key, group=counts, metadata=scenarios)
            demand = int(np.ceil(.90888888889 * frame.target.sum()))
            for policy, t in zip(("exploratory_90.89recall","exploratory_fixed_fpr"),
                                 operating_points(frame.target, score, minimum_tp=demand)):
                assess(name, score, frame, policy, t, key, group=counts, metadata=scenarios)

    dev_history = {}
    eval_development("EXP-V4-00", old_model, base_columns, cut_v2)

    def fit(label, data, columns, seed, cohort, overrides=None, dev=False, gen_seed=None):
        start = perf_counter()
        clf = lgb.LGBMClassifier(**{**params, **(overrides or {})}, random_state=seed, n_jobs=args.threads)
        clf.fit(data[columns], data.target, categorical_feature=["request_type"])
        elapsed = perf_counter()-start
        model = clf.booster_
        path = root/"models"/f"{label}.txt"
        model.save_model(str(path))
        score, batch, unit = timed(model, validation, columns, args.threads)
        evaluate(label, score, {"model_bytes":path.stat().st_size, "fit_seconds":elapsed,
                                 "validation_batch_ms":batch,"single_p95_ms":unit})
        history.append(dict(model=label, cohort=cohort, seed=seed, generator_seed=gen_seed, features=json.dumps(columns),
                            parameters=json.dumps({**params,**(overrides or {})}), fit_seconds=elapsed,
                            validation_ap=average_precision_score(ref.target, score)))
        models[label] = (model, columns)
        if dev:
            threshold, _ = operating_points(ref.target, score)
            eval_development(label, model, columns, threshold)
        print(f"{label}: AP={history[-1]['validation_ap']:.6f}", flush=True)
        return model

    comparison_data.extend(summary("original",src))
    register_data_groups(data_groups, "original", src, None)
    fit("EXP-V4-refit-original", train_ref, base_columns, 42, "original", dev=True)
    datasets = {}
    for seed in (42,77):
        for arm, (normal, anomaly) in ARMS.items():
            key = f"{arm}-{seed}"
            frame, meta = perturb(src, seed, key, normal, anomaly)
            assert frame.split.value_counts().to_dict()=={"train":210000,"warmup":59600}
            assert frame.target.sum()==21000 and set(frame.index).isdisjoint(src.index)
            assert not meta.scenario_id.eq(HELD_OUT).any()
            feat = features(frame,cat,seed==42)
            audit_and_save(root,key,frame,meta,feat)
            quality.append(dict(dataset=key,replay_rows=verify_pit(frame,feat,cat)))
            comparison_data.extend(summary(key,frame,meta))
            register_data_groups(data_groups, key, frame, meta)
            data = feat.loc[feat.split.eq("train")]
            for column in (c for c in union if c!="request_type" and c in data):
                for target in (0,1):
                    a = train_ref.loc[train_ref.target.eq(target),column].dropna()
                    b = data.loc[data.target.eq(target),column].dropna()
                    drift.append(dict(dataset=key,feature=column,target=target,original_median=a.median(),
                                      generated_median=b.median(),ks=ks_2samp(a,b).statistic if len(a) and len(b) else np.nan,
                                      generated_missing=1-len(b)/len(data.loc[data.target.eq(target)]),
                                      infinite=int(np.isinf(data[column].to_numpy()).sum())))
            fit(f"EXP-V4-0{1+'ABC'.index(arm)}-{seed}",data,base_columns,42,key,dev=True,gen_seed=seed)
            if seed==42:
                fit(f"{key}-seed77",data,base_columns,77,key,gen_seed=seed)
                fit(f"{key}-V3",data,v3_columns,42,key,dev=True,gen_seed=seed)
                fit(f"{key}-flow",data,base_columns+GROUP_FEATURES["flow"],42,key,dev=True,gen_seed=seed)
                datasets[key] = data

    for group, addition in GROUP_FEATURES.items():
        columns = list(dict.fromkeys(base_columns+addition))
        fit(f"C-42-add-{group}",datasets["C-42"],columns,42,"C-42",dev=True,gen_seed=42)
    all_columns = list(dict.fromkeys(base_columns+sum(GROUP_FEATURES.values(),[])))
    fit("C-42-all",datasets["C-42"],all_columns,42,"C-42",dev=True,gen_seed=42)
    for group in GROUP_FEATURES:
        fit(f"C-42-drop-{group}",datasets["C-42"],[c for c in all_columns if c not in GROUP_FEATURES[group]],
            42,"C-42",dev=True,gen_seed=42)
    for weight in (1., 2.):
        fit(f"C-42-weight-{weight}",datasets["C-42"],base_columns,42,"C-42",{"scale_pos_weight":weight},
            dev=True,gen_seed=42)

    table = pd.DataFrame(comparison)
    core = table.loc[table.policy.eq("match_409")].set_index("model")
    baseline = core.loc["EXP-V4-00"]
    core_candidates = [name for name in models if name.startswith(("EXP-V4-01","EXP-V4-02","EXP-V4-03"))]
    eligible = [name for name in core_candidates if core.loc[name,"ap"]>baseline.ap and core.loc[name,"fp"]<baseline.fp]
    if eligible:
        trial_name = max(eligible, key=lambda name: core.loc[name,"ap"])
        cohort = next(row["cohort"] for row in history if row["model"]==trial_name)
        tuning_data = datasets.get(cohort)
        if tuning_data is None:
            generated = pd.read_parquet(root/"data/features"/f"{cohort}.parquet")
            tuning_data = generated.loc[generated.split.eq("train")]
        from fds_model.training.v3_models import tune
        cut = int(.8*len(tuning_data))
        # Use actual chronological order in the generated transaction file.
        time = pd.read_parquet(root/"data/generated"/f"{cohort}.parquet", columns=["created_at"]).created_at
        ordered = tuning_data.loc[time.loc[tuning_data.index].sort_values().index]
        boundary = time[ordered.index[cut]]
        inner = time.loc[ordered.index].lt(boundary)
        tuned, trials = tune("lightgbm",ordered.loc[inner],ordered.loc[~inner],base_columns,5,root/"experiments",args.threads)
        trials.to_csv(root/"results/optuna_trials.csv",index=False)
        fit("V4-limited-optuna",tuning_data,base_columns,42,cohort,tuned,dev=True)
    table = pd.DataFrame(comparison)
    gen = pd.DataFrame(gen_results)
    history = pd.DataFrame(history)
    type_rows = pd.DataFrame(type_rows)
    drift = pd.DataFrame(drift)
    comparison_data = pd.DataFrame(comparison_data)
    outputs = {"model_comparison":table,"generalization_results":gen,"transaction_type_comparison":type_rows,
               "feature_comparison":drift,"dataset_comparison":comparison_data,"experiment_history":history,
               "data_quality":pd.DataFrame(quality),"data_distributions":pd.DataFrame(data_groups),
               "feature_ablation_results":table.loc[table.model.str.contains("add-|drop-|all|V3|flow|weight")]}
    for file, value in outputs.items():
        value.to_csv(root/"results"/f"{file}.csv",index=False)
    for path in (root/"data").rglob("*"):
        if path.is_file():
            artifacts[path.relative_to(root).as_posix()] = {"bytes":path.stat().st_size,"sha256":sha(path)}
    for path in (root/"models").glob("*.txt"):
        artifacts[path.relative_to(root).as_posix()] = {"bytes":path.stat().st_size,"sha256":sha(path)}
    from shutil import copyfile
    for source in (Path(__file__),Path(__file__).with_name("v4_reporting.py"),
                   Path(__file__).parents[1]/"synthetic_v4.py"):
        copyfile(source,root/"generators"/source.name)
    write(root/"config/dataset_manifest.json",{**metadata,"artifacts":artifacts})
    from fds_model.training.v4_reporting import report
    report(root,work,ref,validation,scores,models,outputs,eligible,args.threads)
    print(f"Completed V4: {root}",flush=True)


def register_data_groups(target, dataset, frame, meta):
    hours = frame.created_at.dt.hour
    history = frame.groupby("account_id",observed=True).created_at.rank(method="min")-1
    amounts = pd.cut(np.log10(frame.amount), [0,3,4,4.5,5,5.5,6,6.5,7,8],include_lowest=True)
    rec = frame.to_account_no
    repeat = frame.assign(rec=rec).sort_values("created_at").duplicated(["account_id","rec"],keep="first") & rec.notna()
    dimensions = {"hour":hours,"type":frame.request_type,"history":pd.cut(history,[-1,0,4,15,31,np.inf]),
                  "amount":amounts, "seen_recipient":repeat}
    if meta is not None:
        for key in ("profile_type","scenario_id"):
            dimensions[key] = meta.set_index("request_id").loc[frame.index,key]
    for key, values in dimensions.items():
        subset = frame.assign(bucket=values.astype("string"))
        groups = subset.groupby(["split","target","bucket"], observed=True, dropna=False).size()
        target.extend(dict(dataset=dataset,dimension=key,split=s,target=y,bucket=b,rows=int(n))
                      for (s,y,b),n in groups.items())


def regenerate_reports(args):
    """Resume only the reporting stage from saved scores metadata and model checkpoints."""
    from fds_model.training.v4_reporting import report

    work = args.workspace
    root = work / args.run_name
    files = ["model_comparison","generalization_results","transaction_type_comparison",
             "feature_comparison","dataset_comparison","experiment_history","data_quality",
             "data_distributions","feature_ablation_results"]
    outputs = {name:pd.read_csv(root/"results"/f"{name}.csv",float_precision="round_trip") for name in files}
    paths = work/"FINK_FDS_Followup_20261211_v1"
    manifest = paths/"validation_manifest.csv"
    saved = json.loads((paths/"manifest_sha256.json").read_text(encoding="utf-8"))
    if sha(manifest)!=saved[manifest.name]:
        raise ValueError("Validation manifest checksum mismatch")
    ref = pd.read_csv(manifest,dtype={"request_id":"string"}).set_index("request_id")
    validation=pd.read_parquet(work/"FINK_FDS_V3/data/personal_features.parquet",
                               filters=[("split","=","validation")])
    validation.index=validation.index.astype("string")
    validation=validation.loc[ref.index]
    np.testing.assert_array_equal(ref[["split","target","request_type","amount"]],
                                  validation[["split","target","request_type","amount"]])
    scores,_=predict(work,validation,ref.index)
    scores["EXP-V4-00"]=scores["V2"]
    models={}
    for row in outputs["experiment_history"].itertuples(index=False):
        columns=json.loads(row.features)
        model=lgb.Booster(model_file=str(root/"models"/f"{row.model}.txt"))
        models[row.model]=(model,columns)
        scores[row.model]=model.predict(validation[columns],num_threads=args.threads)
    matched=outputs["model_comparison"].loc[
        outputs["model_comparison"].policy.eq("match_409")].set_index("model")
    for name, score in scores.items():
        restored_threshold, _ = operating_points(ref.target, score)
        if not np.isclose(restored_threshold, matched.loc[name,"threshold"], rtol=1e-12, atol=1e-14):
            raise ValueError(f"Saved threshold mismatch: {name}")
        point=metrics(ref.assign(probability=score),restored_threshold)
        if any(point[key] != matched.loc[name,key] for key in ("tp","fp","fn","tn")):
            raise ValueError(f"Saved checkpoint mismatch: {name}")
    baseline=matched.loc["EXP-V4-00"]
    eligible=[name for name in models if name.startswith(("EXP-V4-01","EXP-V4-02","EXP-V4-03"))
              and matched.loc[name,"ap"]>baseline.ap and matched.loc[name,"fp"]<baseline.fp]
    report(root,work,ref,validation,scores,models,outputs,eligible,args.threads)
    print(f"Completed V4 reports from checkpoints: {root}",flush=True)


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--workspace",type=Path,required=True)
    parser.add_argument("--run-name",default="FINK_FDS_V4")
    parser.add_argument("--threads",type=int,default=3)
    parser.add_argument("--report-only",action="store_true")
    args=parser.parse_args()
    if not args.run_name or any(c not in "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789_-" for c in args.run_name):
        parser.error("Invalid run name")
    if args.threads < 1:
        parser.error("Expected positive thread count")
    if args.report_only:
        regenerate_reports(args)
    else:
        run(args)


if __name__=="__main__":
    main()
