"""V5 data-mixing experiments with resumable account-local feature and model checkpoints."""
import argparse
import json
from pathlib import Path
from time import perf_counter

import lightgbm as lgb
import numpy as np
import pandas as pd

from fds_model.mixing_v5 import account_selection, align_variant, mix
from fds_model.synthetic_v4 import SCHEMA
from fds_model.training.followup_eval import FPR_CAP, metrics, operating_points
from fds_model.training.v4 import features, sha, timed, verify_pit

TARGET_RECALL = 409 / 450


def json_save(path, data):
    temporary = path.with_suffix(".tmp")
    temporary.write_text(json.dumps(data, indent=2, ensure_ascii=False),encoding="utf-8")
    temporary.replace(path)


def parquet_save(frame, path):
    temporary = path.with_suffix(".tmp")
    frame.to_parquet(temporary,compression="zstd")
    temporary.replace(path)


def cuts(frame, scores):
    minimum = int(np.ceil(TARGET_RECALL * frame.target.sum() - 1e-10))
    return operating_points(frame.target, scores, minimum_tp=minimum, fpr_cap=FPR_CAP)


def run(args):
    work = args.workspace
    out = work/args.run_name
    if out.exists() and not args.resume:
        raise FileExistsError(f"{out} already exists; use --resume")
    for folder in ("reports","results","models","checkpoints","data","graphs","code"):
        (out/folder).mkdir(parents=True,exist_ok=True)
    bank = work/"backup/V1/data/fds_prepared.parquet"
    v4 = work/"FINK_FDS_V4"
    v2 = work/"FINK_FDS_V2"
    v3 = work/"FINK_FDS_V3"
    follow = work/"FINK_FDS_Followup_20261211_v1"
    baseline_conf = json.loads((v2/"config/model_config.json").read_text(encoding="utf-8"))
    spec = baseline_conf["models"][baseline_conf["recommended_model"]]
    cats, cols = baseline_conf["request_type_categories"], spec["features"]
    params = {k:v for k,v in spec["parameters"].items() if k not in ("n_jobs","random_state")}
    source_paths = {"original":bank, "legacy_manifest":follow/"validation_manifest.csv",
                    "legacy_features":v3/"data/personal_features.parquet", "v2_model":v2/spec["path"],
                    "v2_config":v2/"config/model_config.json"}
    source_paths.update({f"{a}-{s}":v4/"data/generated"/f"{a}-{s}.parquet" for a in "ABC" for s in (42,77)})
    source_paths.update({f"DEV-{s}":v4/"data/features"/f"DEV-{s}.parquet" for s in (202,411)})
    truth_hashes=json.loads((follow/"manifest_sha256.json").read_text(encoding="utf-8"))
    fingerprints={k:sha(p) for k,p in source_paths.items()}
    if fingerprints["legacy_manifest"]!=truth_hashes["validation_manifest.csv"]:
        raise ValueError("Canonical Validation manifest mismatch")
    code_files = [Path(__file__),Path(__file__).parents[1]/"mixing_v5.py"]
    manifest = {"input_sha256":fingerprints,"model_parameters":params,"features":cols,"threads":args.threads,
                "training_seed":42,"initial_variant_seed":42,"confirm_variant_seed":77,"ratios":[5,10,20],
                "test_labels_accessed":False,"operating_threshold_changed":False,
                "code_sha256":{p.name:sha(p) for p in code_files}}
    config=out/"checkpoints/config.json"
    if config.exists() and json.loads(config.read_text(encoding="utf-8"))!=manifest:
        raise ValueError("Input, model setup, or training code changed; choose a new run name")
    json_save(config,manifest)
    raw=pd.read_parquet(bank,columns=SCHEMA,filters=[("split","in",["warmup","train"])])
    for c in ("request_id","account_id","to_account_no"):
        raw[c]=raw[c].astype("string")
    raw=raw.set_index("request_id")
    if not raw.index.is_unique or raw.loc[raw.split.eq("train"),"target"].agg(["size","sum"]).tolist()!=[210000,21000]:
        raise ValueError("Unexpected Train source")
    original_train=raw.loc[raw.split.eq("train")].sort_values("created_at")
    cutoff=original_train.created_at.iloc[round(.85*len(original_train))]
    ref=pd.read_csv(source_paths["legacy_manifest"],dtype={"request_id":"string"}).set_index("request_id")
    old_valid=pd.read_parquet(source_paths["legacy_features"],filters=[("split","=","validation")])
    old_valid.index=old_valid.index.astype("string")
    old_valid=old_valid.loc[ref.index]
    np.testing.assert_array_equal(old_valid[["split","target","amount","request_type"]],
                                   ref[["split","target","amount","request_type"]])
    if len(ref)!=45000 or ref.target.sum()!=450 or not set(ref.index).isdisjoint(raw.index):
        raise ValueError("Legacy evaluation identity mismatch")
    evaluation={"legacy_validation":old_valid}
    dev_accounts=set()
    train_accounts=set(raw.account_id)
    for seed in (202,411):
        key=f"DEV-{seed}"
        frame=pd.read_parquet(source_paths[key],filters=[("split","=","validation")])
        events=pd.read_parquet(v4/"data/development_validation"/f"{key}.parquet",columns=["account_id"])
        accounts=set(events.account_id)
        if (not frame.index.is_unique or not set(frame.index).isdisjoint(raw.index)
                or not set(frame.index).isdisjoint(ref.index) or accounts & (train_accounts | dev_accounts)):
            raise ValueError("Train, legacy Validation or independent DEV identity collision")
        dev_accounts |= accounts
        evaluation[key]=frame
    fitted_sources={}
    checkpoints={}
    changed_accounts={}

    def get_features(name, events):
        path=out/"data"/f"{name}_account_features.parquet"
        if path.exists():
            return pd.read_parquet(path)
        f=features(events,cats,False)
        parquet_save(f,path)
        print(f"Feature checkpoint saved: {name}",flush=True)
        return f

    def variant_for(arm,seed):
        key=f"{arm}-{seed}"
        if key not in fitted_sources:
            v=align_variant(raw,pd.read_parquet(source_paths[key]),f"{key}-{seed}")
            fitted_sources[key]=(v,get_features(key,v))
        return fitted_sources[key]

    base=get_features("original",raw)
    baseline=lgb.Booster(model_file=str(source_paths["v2_model"]))
    v2_prob=baseline.predict(old_valid[cols],num_threads=args.threads)
    point=metrics(old_valid.assign(probability=v2_prob),cuts(old_valid,v2_prob)[0])
    if [point["tp"],point["fp"],point["fn"]] != [409,1260,41] or abs(point["ap"]-.29151295638986163)>1e-10:
        raise ValueError("Saved V2 baseline failed reproduction")

    def fit_one(label, events, f, mode, train_mask, seed):
        model_path=out/"models"/f"{label}_{mode}.txt"
        timing_path=out/"checkpoints"/f"{label}_{mode}_fit.json"
        if model_path.exists() and timing_path.exists():
            return lgb.Booster(model_file=str(model_path)),json.loads(timing_path.read_text(encoding="utf-8"))
        train_ids=events.loc[train_mask].sort_values("created_at",kind="stable").index
        train=f.loc[train_ids]
        tick=perf_counter()
        estimator=lgb.LGBMClassifier(**params,random_state=seed,n_jobs=args.threads)
        estimator.fit(train[cols],train.target,categorical_feature=["request_type"])
        duration=perf_counter()-tick
        tmp=model_path.with_suffix(".tmp")
        estimator.booster_.save_model(str(tmp))
        tmp.replace(model_path)
        info={"fit_seconds":duration,"training_rows":len(train),"training_anomalies":int(train.target.sum()),
              "model_bytes":model_path.stat().st_size,"model_seed":seed}
        json_save(timing_path,info)
        return estimator.booster_,info

    def assess(records, types, name, dataset, policy, frame, score, threshold, timing=None):
        scored=frame.assign(probability=score)
        row=dict(model=name,dataset=dataset,policy=policy,threshold=float(threshold),
                 holding=int(np.count_nonzero(score>=threshold)),**metrics(scored,threshold),**(timing or {}))
        records.append(row)
        for key, part in scored.groupby("request_type",observed=True):
            types.append(dict(model=name,dataset=dataset,policy=policy,request_type=key,
                              **metrics(part,threshold)))
        return row

    def inspect(label, events, mixed, flags, arm, pct, seed, model_seed=42):
        checkpoint=out/"checkpoints"/f"{label}.json"
        if checkpoint.exists():
            data=json.loads(checkpoint.read_text(encoding="utf-8"))
            checkpoints[label]=data
            print(f"Reused completed experiment: {label}",flush=True)
            return
        is_train=events.split.eq("train")
        early=is_train & events.created_at.lt(cutoff)
        hold=is_train & events.created_at.ge(cutoff)
        history, records, types=[],[],[]
        # Check account-local equivalence and unavailable outcome handling on every blend.
        replay_rows=verify_pit(events,mixed,cats)
        for mode, mask in (("internal_fit",early),("full_train",is_train)):
            model, info=fit_one(label,events,mixed,mode,mask,model_seed)
            history.append(dict(model=label,mode=mode,**info))
            if mode=="internal_fit":
                internal=mixed.loc[hold]
                score=model.predict(internal[cols],num_threads=args.threads)
                internal_thresholds=cuts(internal,score)
                for p,t in zip(("internal_calibration_recall","internal_calibration_fpr"),internal_thresholds):
                    assess(records,types,label,"internal_calibration",p,internal,score,t)
            for dataset, frame in evaluation.items():
                score,batch,p95=timed(model,frame,cols,args.threads)
                points=internal_thresholds if mode=="internal_fit" else cuts(frame,score)
                policies=(("fixed_internal_recall","fixed_internal_fpr") if mode=="internal_fit"
                          else ("exploratory_recall","exploratory_fpr"))
                for policy, t in zip(policies,points):
                    assess(records,types,label,dataset,policy,frame,score,t,{"batch_ms":batch,"p95_ms":p95,**info})
        origin = flags & is_train
        selected = set(events.loc[flags,"account_id"])
        links = events.loc[events.to_account_no.notna(),"to_account_no"]
        legacy_keys = set(raw.to_account_no.dropna())
        new_keys = set(links)-legacy_keys
        if any(not str(value).startswith(f"{arm}-{seed}-{seed}-P") for value in new_keys):
            raise ValueError("New recipient keys are not isolated")
        direct_links = events.loc[events.to_account_no.isin(train_accounts),["account_id","to_account_no"]]
        baseline_internal_links = raw.loc[raw.to_account_no.isin(train_accounts)]
        observed_edges=set(map(tuple,direct_links.to_numpy()))
        original_edges=set(map(tuple,baseline_internal_links[["account_id","to_account_no"]].to_numpy()))
        new_direct=int(len(observed_edges-original_edges))
        lost_direct=int(len(original_edges-observed_edges))
        if (events.loc[~flags,"to_account_no"].astype("string").fillna("").ne(
                raw.loc[~flags,"to_account_no"].astype("string").fillna("")).any()):
            raise ValueError("Unselected recipient link changed")
        quality=dict(model=label,arm=arm,requested_percent=pct,generator_seed=seed,model_seed=model_seed,
                     selected_accounts=len(selected),warmup_rows=int(events.split.eq("warmup").sum()),
                     mixed_warmup_rows=int((flags & events.split.eq("warmup")).sum()),
                     train_rows=int(is_train.sum()),anomalies=int(events.loc[is_train,"target"].sum()),
                     mixed_train_rows=int(origin.sum()),mixed_anomalies=int(events.loc[origin,"target"].sum()),
                     actual_percent=float(100*origin.sum()/is_train.sum()),replay_rows=replay_rows,
                     internal_holdout_rows=int(hold.sum()),cutoff=str(cutoff),unique_recipients=int(links.nunique()),
                     shared_legacy_recipient_keys=int(len(set(links)&legacy_keys)),
                     new_namespaced_recipient_keys=int(len(new_keys)),direct_within_source_links=int(len(direct_links)),
                     new_direct_account_edges=new_direct,lost_direct_account_edges=lost_direct)
        records=[{k:(None if isinstance(v,float) and not np.isfinite(v) else v) for k,v in row.items()} for row in records]
        types=[{k:(None if isinstance(v,float) and not np.isfinite(v) else v) for k,v in row.items()} for row in types]
        if flags.any():
            parquet_save(pd.DataFrame({"request_id":events.index,"variant":flags.to_numpy()}),
                         out/"data"/f"{label}_membership.parquet")
        data={"quality":quality,"models":history,"rows":records,"types":types}
        json_save(checkpoint,data)
        checkpoints[label]=data
        item=next(row for row in records if row["dataset"]=="legacy_validation" and row["policy"]=="exploratory_recall")
        print(f"{label}: AP={item['ap']:.6f}, FP={item['fp']}, TP={item['tp']}",flush=True)

    inspect("MIX-00",raw,base,pd.Series(False,index=raw.index),"original",0,42)
    # Freeze the original-trained operating point separately from newly calibrated fixed models.
    baseline_rows, baseline_types=[],[]
    saved_threshold=spec["detection_threshold_matched_v1"]
    for key, frame in evaluation.items():
        score,batch,p95=timed(baseline,frame,cols,args.threads)
        benchmark={"model_bytes":source_paths["v2_model"].stat().st_size,"batch_ms":batch,"p95_ms":p95}
        assess(baseline_rows,baseline_types,"V2-saved",key,"historical_fixed",frame,score,saved_threshold,benchmark)
        for p,t in zip(("exploratory_recall","exploratory_fpr"),cuts(frame,score)):
            assess(baseline_rows,baseline_types,"V2-saved",key,p,frame,score,t,benchmark)

    def try_mix(arm,pct,seed,model_seed):
        key=f"{arm}-MIX-{pct:02d}-G{seed}"
        if (out/"checkpoints"/f"{key}.json").exists():
            checkpoints[key]=json.loads((out/"checkpoints"/f"{key}.json").read_text(encoding="utf-8"))
            return
        variant,enriched=variant_for(arm,seed)
        selection_key=(pct,seed)
        if selection_key not in changed_accounts:
            changed_accounts[selection_key]=account_selection(raw,pct,seed)
        events,flags=mix(raw,variant,changed_accounts[selection_key])
        # V2 features only use source-account history and recipient equality. Full account substitution
        # makes independently recomputed account feature blocks exactly equivalent to mixed recomputation.
        assembled=pd.concat([base.loc[~flags],enriched.loc[flags]]).loc[raw.index]
        inspect(key,events,assembled,flags,arm,pct,seed,model_seed)

    for arm in "ABC":
        for ratio in (5,10,20):
            try_mix(arm,ratio,42,42)
    def records_of(run):
        return pd.DataFrame(checkpoints[run]["rows"])
    def compare_key(run):
        table=records_of(run)
        legacy=table.loc[table.dataset.eq("legacy_validation") & table.policy.eq("exploratory_recall")].iloc[0]
        dev=table.loc[table.dataset.ne("legacy_validation") & table.policy.eq("fixed_internal_recall")]
        return (legacy.ap, -legacy.fp, dev.ap.mean())
    shortlist=sorted((key for key in checkpoints if key!="MIX-00"),key=compare_key,reverse=True)[:2]
    for key in shortlist:
        parts=key.split("-")
        try_mix(parts[0],int(parts[2]),77,77)
    quality=pd.DataFrame([x["quality"] for x in checkpoints.values()])
    all_rows=pd.DataFrame([*baseline_rows,*(r for x in checkpoints.values() for r in x["rows"])])
    types=pd.DataFrame([*baseline_types,*(r for x in checkpoints.values() for r in x["types"])])
    history=pd.DataFrame([r for x in checkpoints.values() for r in x["models"]]).merge(quality,on="model")
    model_comparison=all_rows.loc[all_rows.dataset.eq("legacy_validation")]
    gen=all_rows.loc[all_rows.dataset.isin(["DEV-202","DEV-411"])]
    fixed=all_rows.loc[all_rows.policy.str.startswith(("fixed_","historical_","internal_"))]
    ratios=quality.merge(model_comparison.loc[model_comparison.policy.eq("exploratory_recall"),
                                           ["model","ap","tp","fp","fn"]],on="model")
    for name, values in {"model_comparison":model_comparison,"generalization_results":gen,
                         "fixed_threshold_evaluation":fixed,"transaction_type_comparison":types,
                         "mixing_ratio_comparison":ratios,"experiment_history":history}.items():
        values.to_csv(out/"results"/f"{name}.csv",index=False)
    json_save(out/"dataset_manifest.json",{**manifest,"calibration_cutoff":str(cutoff),
        "selected_for_confirmation":shortlist,"artifacts":{p.relative_to(out).as_posix():sha(p)
            for directory in ("data","models","checkpoints") for p in (out/directory).glob("*") if p.is_file()}})
    from shutil import copyfile
    from fds_model.training.v5_reports import write_reports
    import fds_model.training.v5_reports as reports
    for path in [*code_files,Path(reports.__file__)]:
        copyfile(path,out/"code"/path.name)
    write_reports(out,work,ratios,all_rows,types,shortlist,args.threads)
    print(f"V5 artifacts complete: {out}",flush=True)


def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--workspace",type=Path,required=True)
    p.add_argument("--run-name",default="FINK_FDS_V5")
    p.add_argument("--threads",type=int,default=3)
    p.add_argument("--resume",action="store_true")
    a=p.parse_args()
    if not a.run_name or any(c not in "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789_-" for c in a.run_name) or a.threads<1:
        p.error("Invalid run name or thread count")
    run(a)


if __name__=="__main__":
    main()
