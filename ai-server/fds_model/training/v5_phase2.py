"""V5 phase 2: bounded personalisation experiments and frozen novel transfer."""
import argparse
import json
from pathlib import Path
from time import perf_counter

import joblib
import lightgbm as lgb
import numpy as np
import pandas as pd

from fds_model.mixing_v5 import align_variant, mix
from fds_model.personal import GROUPS, generate
from fds_model.robust_v5 import PERSONAL, SMOOTH, fit_priors, novel_events, smooth
from fds_model.synthetic_v4 import SCHEMA
from fds_model.training.followup_eval import metrics
from fds_model.training.v4 import features, sha, timed, verify_pit
from fds_model.training.v5 import cuts, json_save, parquet_save


EXTRAS = {
    "amount_profile": GROUPS["amount"][3:8],
    "relative_amount": GROUPS["amount"][8:],
    "time_rarity": GROUPS["personal_time"],
    "frequency_gap": ["transaction_count_10m","transaction_amount_1h","transaction_amount_24h"],
    "recipient": GROUPS["recipient"],
    "history": GROUPS["amount"][:3],
    "flow": GROUPS["flow"],
}


def read(path):
    return json.loads(path.read_text(encoding="utf-8"))


def main(args):
    work=args.workspace
    v5=work/"FINK_FDS_V5"
    root=v5/args.run_name
    if root.exists() and not args.resume:
        raise FileExistsError(root)
    for name in ("checkpoints","models","data","results","reports","graphs","code"):
        (root/name).mkdir(parents=True,exist_ok=True)
    v4,v3,v2=(work/f"FINK_FDS_V{x}" for x in (4,3,2))
    cp=read(v5/"dataset_manifest.json")
    v2_config=read(v2/"config/model_config.json")
    v2spec=v2_config["models"]["tuned_6"]
    v3spec=read(v3/"config/candidate.json")
    cats,base=v2_config["request_type_categories"],v2spec["features"]
    params={k:v for k,v in v2spec["parameters"].items() if k not in ("n_jobs","random_state")}
    fingerprint={"phase1_manifest":sha(v5/"dataset_manifest.json"),"threads":args.threads,
                 "code":{p.name:sha(p) for p in (Path(__file__),Path(__file__).parents[1]/"robust_v5.py")},
                 "fit_budget":20}
    settings=root/"checkpoints/settings.json"
    if settings.exists() and read(settings)!=fingerprint:
        raise ValueError("Phase2 configuration or source changed")
    json_save(settings,fingerprint)
    reference_dir=work/"FINK_FDS_Followup_20261211_v1"
    ref_path=reference_dir/"validation_manifest.csv"
    if sha(ref_path)!=read(reference_dir/"manifest_sha256.json")[ref_path.name]:
        raise ValueError("Validation identity changed")
    ref=pd.read_csv(ref_path,dtype={"request_id":"string"}).set_index("request_id")
    person=v3/"data/personal_features.parquet"
    valid=pd.read_parquet(person,filters=[("split","=","validation")])
    valid.index=valid.index.astype("string")
    valid=valid.loc[ref.index]
    np.testing.assert_array_equal(valid[["split","target","request_type","amount"]],ref[["split","target","request_type","amount"]])
    old_train=pd.read_parquet(person,filters=[("split","=","train")])
    old_train.index=old_train.index.astype("string")
    raw_path=work/"backup/V1/data/fds_prepared.parquet"
    raw=pd.read_parquet(raw_path,columns=SCHEMA,filters=[("split","in",["warmup","train"])])
    for c in ("request_id","account_id","to_account_no"):
        raw[c]=raw[c].astype("string")
    raw=raw.set_index("request_id")
    cutoff=pd.Timestamp(cp["calibration_cutoff"])

    def mix_frame():
        cache=root/"data/B10_features.parquet"
        if cache.exists():
            return pd.read_parquet(cache)
        key="B-MIX-10-G42"
        flags_file=v5/"data"/f"{key}_membership.parquet"
        if sha(flags_file)!=cp["artifacts"][f"data/{flags_file.name}"]:
            raise ValueError("Membership checkpoint changed")
        flags=pd.read_parquet(flags_file).set_index("request_id").variant.loc[raw.index]
        paired=align_variant(raw,pd.read_parquet(v4/"data/generated/B-42.parquet"),"B-42-42")
        selected=set(raw.loc[flags,"account_id"])
        mixed,_=mix(raw,paired,selected)
        if not flags.equals(raw.account_id.isin(selected).rename(flags.name)):
            raise ValueError("Selected flags do not contain full accounts")
        # Reuse the verified phase1 account feature blocks and reconstruct only new profile inputs.
        original=pd.read_parquet(v5/"data/original_account_features.parquet")
        alternative=pd.read_parquet(v5/"data/B-42_account_features.parquet")
        selected_data=features(mixed.loc[flags],cats,True)
        exact_cols=["amount",*base[2:]]
        np.testing.assert_allclose(selected_data[exact_cols],alternative.loc[selected_data.index,exact_cols],
                                   rtol=1e-10,atol=1e-9,equal_nan=True)
        check=pd.concat([original.loc[~flags],selected_data]).loc[mixed.index]
        json_save(root/"checkpoints/mixed_pit.json",{"sample_rows":verify_pit(mixed,check,cats)
                  if "history_count" not in check else verify_pit(mixed,check[original.columns],cats)})
        keep=flags & mixed.split.eq("train")
        part=selected_data.loc[mixed.index[keep]].join(mixed[["created_at"]])
        f=pd.concat([old_train.loc[old_train.index.difference(part.index)],part]).loc[old_train.index]
        parquet_save(f,cache)
        return f

    datasets={"legacy_validation":valid}
    for seed in (202,411):
        key=f"DEV-{seed}"
        cache=root/"data"/f"{key}_profiles.parquet"
        if not cache.exists():
            events=pd.read_parquet(v4/"data/development_validation"/f"{key}.parquet")
            saved=pd.read_parquet(v4/"data/features"/f"{key}.parquet")
            profile,*_=generate(events)
            frame=saved.join(profile).join(events[["created_at"]])
            parquet_save(frame.loc[frame.split.eq("validation")],cache)
        datasets[key]=pd.read_parquet(cache)
    train={"original":old_train,"B10":mix_frame()}
    rows,typed,cold,history=[],[],[],[]
    scores,registry={},{}
    reference_ids=set(raw.index)|set(valid.index)
    used_accounts=set(raw.account_id)
    for seed in (202,411):
        key=f"DEV-{seed}"
        if not set(datasets[key].index).isdisjoint(reference_ids):
            raise ValueError("Development IDs overlap")
        reference_ids |= set(datasets[key].index)
        used_accounts |= set(pd.read_parquet(v4/"data/development_validation"/f"{key}.parquet",
                                            columns=["account_id"]).account_id)

    def inputs(frame, entry):
        x=smooth(frame,entry["priors"]) if entry.get("priors") else frame
        if entry.get("encoded"):
            x=x.assign(request_type=pd.Categorical(x.request_type,categories=cats).codes)
        return x

    def infer(entry,frame):
        x=inputs(frame,entry)
        if entry.get("encoded"):
            t=perf_counter()
            s=entry["object"].predict_proba(x[entry["columns"]])[:,1]
            duration=(perf_counter()-t)*1000
            calls=[]
            for _ in range(15):
                t=perf_counter()
                entry["object"].predict_proba(x[entry["columns"]].iloc[:1])
                calls.append((perf_counter()-t)*1000)
            return s,duration,float(np.quantile(calls,.95))
        return timed(entry["object"],x,entry["columns"],args.threads)

    def measure(name,entry,label,frame,explore):
        score,batch,p95=infer(entry,frame)
        data=frame[["amount","target","request_type","history_count"]].assign(probability=score)
        scores[(name,label)]=score
        points=[(f"{entry['policy_prefix']}_{p}",t) for p,t in zip(("recall","fpr"),entry["thresholds"])]
        if explore:
            points += list(zip(("exploratory_recall","exploratory_fpr"),cuts(frame,score)))
        for policy,t in points:
            row=dict(model=name,dataset=label,policy=policy,threshold=t,
                     holding=int((score>=t).sum()),holding_rate=float((score>=t).mean()),
                     batch_ms=batch,p95_ms=p95,model_bytes=Path(entry["path"]).stat().st_size,**metrics(data,t))
            rows.append(row)
            for kind, group in data.groupby("request_type",observed=True):
                typed.append(dict(model=name,dataset=label,policy=policy,request_type=kind,**metrics(group,t)))
            bucket=pd.cut(data.history_count,[-1,0,4,15,31,np.inf],labels=["0","1-4","5-15","16-31","32+"])
            for kind, group in data.groupby(bucket,observed=True):
                cold.append(dict(model=name,dataset=label,policy=policy,history=str(kind),**metrics(group,t)))

    def register(name,entry):
        registry[name]=entry
        for label,frame in datasets.items():
            measure(name,entry,label,frame,True)

    # Archived full-range models keep their existing exploratory Validation thresholds.
    for name,path,spec,encoded in (("V2-saved",v2/v2spec["path"],v2spec,False),
                                   ("V3-REC05",v3/v3spec["candidate_model"],v3spec,True)):
        cols=spec["candidate_features" if encoded else "features"]
        entry=dict(path=str(path),columns=cols,encoded=encoded,policy_prefix="historical",
                   object=joblib.load(path) if encoded else lgb.Booster(model_file=str(path)))
        score,_,_=infer(entry,valid)
        if name=="V2-saved":
            restored=metrics(valid.assign(probability=score),cuts(valid,score)[0])
            if (restored["tp"],restored["fp"],restored["fn"])!=(409,1260,41):
                raise ValueError("Saved V2 baseline changed")
        entry["thresholds"]=list(cuts(valid,score))
        register(name,entry)
    for name in ("MIX-00","B-MIX-10-G42","B-MIX-10-G77","C-MIX-10-G42"):
        path=v5/"models"/f"{name}_internal_fit.txt"
        if sha(path)!=cp["artifacts"][f"models/{path.name}"]:
            raise ValueError("Saved phase1 model hash mismatch")
        old=read(v5/"checkpoints"/f"{name}.json")
        threshold=[next(r["threshold"] for r in old["rows"] if r["policy"]==f"internal_calibration_{p}")
                   for p in ("recall","fpr")]
        register(name,dict(path=str(path),columns=base,thresholds=threshold,policy_prefix="internal_fixed",
                           object=lgb.Booster(model_file=str(path))))
        history.append({"model":name,"cohort":old["quality"]["arm"],"source":"phase1 checkpoint",
                        **next(x for x in old["models"] if x["mode"]=="internal_fit")})

    def fit(name,cohort,cols,seed=42,weight=None,typed_prior=None):
        cols=list(dict.fromkeys(cols))
        model_path=root/"models"/f"{name}.txt"
        config_path=root/"checkpoints"/f"{name}.json"
        if config_path.exists():
            entry=read(config_path)
            if sha(model_path)!=entry["model_sha256"]:
                raise ValueError(f"Checkpoint checksum mismatch: {name}")
            entry["object"]=lgb.Booster(model_file=str(model_path))
            history.append(entry["history"])
        else:
            frame=train[cohort].sort_values("created_at",kind="stable")
            pre=frame.loc[frame.created_at.lt(cutoff)]
            hold=frame.loc[frame.created_at.ge(cutoff)]
            prior=fit_priors(pre,typed_prior) if typed_prior is not None else None
            settings=params.copy()
            if weight=="balanced":
                settings.update(class_weight="balanced",scale_pos_weight=1.)
            elif weight is not None:
                settings.update(class_weight=None,scale_pos_weight=weight)
            entry=dict(path=str(model_path),columns=cols,priors=prior,policy_prefix="internal_fixed")
            tick=perf_counter()
            est=lgb.LGBMClassifier(**settings,random_state=seed,n_jobs=args.threads)
            est.fit(inputs(pre,entry)[cols],pre.target,categorical_feature=["request_type"])
            duration=perf_counter()-tick
            est.booster_.save_model(str(model_path))
            score=est.booster_.predict(inputs(hold,entry)[cols],num_threads=args.threads)
            entry.update(thresholds=list(cuts(hold,score)),model_sha256=sha(model_path),history={
                "model":name,"cohort":cohort,"seed":seed,"source":"phase2 training",
                "fit_rows":len(pre),"calibration_rows":len(hold),"calibration_cutoff":str(cutoff),
                "fit_seconds":duration,"weight":str(weight),"features":json.dumps(cols)})
            history.append(entry["history"])
            json_save(config_path,entry)
            entry["object"]=est.booster_
            for policy,t in zip(("internal_recall_selection","internal_fpr_selection"),entry["thresholds"]):
                rows.append(dict(model=name,dataset="internal_calibration",policy=policy,threshold=t,
                                 **metrics(hold.assign(probability=score),t)))
        register(name,entry)
        print(name,flush=True)

    for name,cols in EXTRAS.items():
        fit(f"V2-add-{name}","original",base+cols)
    full=base+list(dict.fromkeys(sum((v for k,v in EXTRAS.items() if k!="flow"),[])))
    fit("V2-personal-joint","original",full)
    fit("V2-drop-relative","original",[c for c in full if c not in EXTRAS["relative_amount"]])
    fit("V2-smooth-global","original",base+SMOOTH,typed_prior=False)
    fit("V2-smooth-typed","original",base+SMOOTH,typed_prior=True)
    fit("B10-native","B10",base+PERSONAL)
    fit("B10-smooth-typed","B10",base+SMOOTH,typed_prior=True)
    for cohort in ("original","B10"):
        for w in (1.,"balanced",2.):
            fit(f"{cohort}-weight-{w}",cohort,base,weight=w)
    previous=pd.DataFrame(rows)
    eligible=previous.loc[previous.dataset.eq("legacy_validation") & previous.policy.eq("internal_fixed_recall")
                          & previous.model.str.startswith("V2-") & previous.model.ne("V2-saved")]
    best=eligible.sort_values(["ap","fp"],ascending=[False,True]).iloc[0].model
    # Nineteen first-pass fits plus at most one selected confirmation.
    confirm=registry[best]
    fit(f"{best}-seed77","original",confirm["columns"],77,
        typed_prior=confirm.get("priors",{}).get("typed") if confirm.get("priors") else None)
    previous=pd.DataFrame(rows)
    n_new=sum(row["source"]=="phase2 training" for row in history)
    if n_new>20:
        raise ValueError("Fit budget exceeded")
    chosen=["V2-saved","V3-REC05","MIX-00","B-MIX-10-G42","B-MIX-10-G77","C-MIX-10-G42",
            best,f"{best}-seed77","B10-native","B10-smooth-typed"]
    frozen={}
    for name in chosen:
        details=registry[name]
        frozen[name]={k:v for k,v in details.items() if k!="object"}
        frozen[name]["model_sha256"]=sha(Path(details["path"]))
    freeze_path=root/"checkpoints/novel_freeze.json"
    state={"selection":"Legacy Validation AP within the prespecified original personal families; B10 profiles retained for comparison",
           "models":frozen,"novel_seed":613,"new_fits":n_new}
    if freeze_path.exists() and read(freeze_path)!=state:
        raise ValueError("Novel evaluation checkout does not match previous freeze")
    json_save(freeze_path,state)
    parquet_save(previous,root/"checkpoints/pre_novel_results.parquet")
    event_path=root/"data/NOVEL-613_events.parquet"
    data_path=root/"data/NOVEL-613_features.parquet"
    meta_path=root/"data/NOVEL-613_scenarios.parquet"
    if not (event_path.exists() and data_path.exists() and meta_path.exists()):
        events,meta=novel_events()
        if set(events.index)&reference_ids or set(events.account_id)&used_accounts:
            raise ValueError("Novel accounts or events overlap")
        novel=features(events,cats,True).join(events[["created_at"]])
        replay=verify_pit(events,novel,cats)
        json_save(root/"checkpoints/novel_integrity.json",
                  {"rows":len(events),"account_count":int(events.account_id.nunique()),"replay_rows":replay,
                   "validation_rows":int(events.split.eq("validation").sum()),"positives":int(events.target.sum())})
        parquet_save(events,event_path)
        parquet_save(meta,meta_path)
        parquet_save(novel.loc[novel.split.eq("validation")],data_path)
    novel=pd.read_parquet(data_path)
    events=pd.read_parquet(event_path,columns=["account_id"])
    meta=pd.read_parquet(meta_path)
    scenario=[]
    for name in chosen:
        if sha(Path(registry[name]["path"]))!=frozen[name]["model_sha256"]:
            raise ValueError("Model changed after threshold freeze")
        measure(name,registry[name],"NOVEL-613",novel,False)
        data=novel.assign(probability=scores[(name,"NOVEL-613")],scenario=meta.loc[novel.index,"scenario"])
        for kind,part in data.loc[data.target.eq(1)].groupby("scenario"):
            scenario.append(dict(model=name,scenario=kind,**metrics(part,frozen[name]["thresholds"][0])))
    from fds_model.training.v5_phase2_report import report
    report(root,work,pd.DataFrame(rows),pd.DataFrame(typed),pd.DataFrame(cold),pd.DataFrame(history),
           pd.DataFrame(scenario),scores,novel,events,chosen,best,args.threads)
    from shutil import copyfile
    for path in (Path(__file__),Path(__file__).parents[1]/"robust_v5.py",Path(__file__).with_name("v5_phase2_report.py")):
        copyfile(path,root/"code"/path.name)
    print(f"V5 phase2 complete: {root}",flush=True)


if __name__=="__main__":
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--workspace",type=Path,required=True)
    parser.add_argument("--run-name",default="phase2_20261211")
    parser.add_argument("--threads",type=int,default=3)
    parser.add_argument("--resume",action="store_true")
    args=parser.parse_args()
    if not args.run_name or any(c not in "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789_-" for c in args.run_name) or args.threads<1:
        parser.error("Invalid run name or thread count")
    main(args)
