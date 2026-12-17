"""Fundamental data audit using frozen development data and stored models."""
import argparse
import json
from pathlib import Path

import joblib
import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
import numpy as np
import pandas as pd
from scipy.stats import ks_2samp, wasserstein_distance
from sklearn.decomposition import PCA
from sklearn.metrics import average_precision_score, mutual_info_score, roc_auc_score
from sklearn.neighbors import NearestNeighbors
from sklearn.preprocessing import StandardScaler

from fds_model.training.followup_eval import FPR_CAP, operating_points
from fds_model.training.followup import predict
from fds_model.training.v3_models import rule_score

NUMERIC = ["amount","night_flag","recent_count_1h","transaction_count_24h","time_since_last_transaction",
           "account_amount_median","account_amount_percentile","amount_ratio_3m","recipient_familiarity",
           "time_rarity","history_count","request_count_7d","activity_ratio_24h_7d","gap_ratio"]
GROUPS = {"current_request":["amount","request_type","hour"],
          "request_and_history":["amount","request_type","hour","transaction_count_24h","time_since_last_transaction"],
          "personal":["amount","request_type","account_amount_percentile","recipient_familiarity","time_rarity","history_count"],
          "flow":["request_type","request_count_7d","activity_ratio_24h_7d","gap_ratio"]}


def compare_features(train, frames):
    records, cuts = [], {}
    for name in NUMERIC + ["hour"]:
        reference=train[name].dropna()
        cuts[name]=np.unique(reference.quantile([.1,.25,.5,.75,.9]).to_numpy())
        direction=1 if roc_auc_score(train.target,train[name].fillna(reference.median()))>=.5 else -1
        for label,d in frames.items():
            values=d[name]
            finite=values.notna()
            a,b=(values.loc[finite & d.target.eq(k)] for k in (0,1))
            bins=bucket_values(values,cuts[name])
            av=np.bincount(bins[d.target.eq(0)],minlength=len(cuts[name])+2)
            bv=np.bincount(bins[d.target.eq(1)],minlength=len(cuts[name])+2)
            score=values.fillna(reference.median())*direction
            records.append(dict(dataset=label,feature=name,method="train_direction_numeric",observed_rows=len(values),
                prevalence=d.target.mean(),missing_rate=1-finite.mean(),direction=direction,
                ap=average_precision_score(d.target,score),roc_auc=roc_auc_score(d.target,score),
                mutual_information_nats=mutual_info_score(d.target,bins),
                binned_overlap=np.minimum(av/av.sum(),bv/bv.sum()).sum(),
                ks=ks_2samp(a,b).statistic if len(a) and len(b) else np.nan,
                wasserstein=wasserstein_distance(a,b) if len(a) and len(b) else np.nan))
    # Discrete risk order is fitted on Train rates with additive smoothing.
    type_prior = train.groupby("request_type",observed=True).target.agg(["sum","size"])
    rates=(type_prior["sum"]+1)/(type_prior["size"]+2)
    for label,d in frames.items():
        dist=pd.crosstab(d.request_type,d.target,normalize="columns")
        score=d.request_type.astype(object).map(rates).fillna(train.target.mean())
        records.append(dict(dataset=label,feature="request_type",method="train_smoothed_category_rate",
                 prevalence=d.target.mean(),observed_rows=len(d),missing_rate=d.request_type.isna().mean(),
                 ap=average_precision_score(d.target,score),roc_auc=roc_auc_score(d.target,score),
                 mutual_information_nats=mutual_info_score(d.target,d.request_type),
                 binned_overlap=dist.min(axis=1).sum()))
    return pd.DataFrame(records),cuts


def bucket_values(values, edges):
    codes=np.searchsorted(edges,values.fillna(0))
    return np.where(values.isna(),len(edges)+1,codes)


def quantized(frame, keys, edges):
    return pd.DataFrame({key:frame[key].astype("string").fillna("<missing>") if key=="request_type"
                         else bucket_values(frame[key],edges[key]) for key in keys},index=frame.index)


def conflict(keys, labels):
    counts=keys.assign(target=labels).groupby(list(keys.columns),observed=True,dropna=False).target.agg(
        n="size",p="sum")
    mixed=counts.p.gt(0)&counts.p.lt(counts.n)
    return dict(signatures=len(counts),mixed_signatures=int(mixed.sum()),
                rows_in_mixed=int(counts.loc[mixed,"n"].sum()),
                positives_in_mixed=int(counts.loc[mixed,"p"].sum()),
                minority_rows=int(np.minimum(counts.p,counts.n-counts.p).sum()),
                mixed_row_fraction=counts.loc[mixed,"n"].sum()/len(labels))


def projection(out,train,frames):
    columns=["amount","time_since_last_transaction","transaction_count_24h","history_count",
             "account_amount_percentile","time_rarity","recipient_familiarity"]
    def matrix(d):
        x=d[columns].copy()
        x[["amount","time_since_last_transaction"]]=np.log1p(x[["amount","time_since_last_transaction"]].clip(lower=0))
        return pd.concat([x,x.isna().astype(float).add_suffix("_missing"),
                          pd.get_dummies(d.request_type,prefix="type",dtype=float)],axis=1)
    initial=matrix(train)
    med=initial.median().fillna(0)
    scaler=StandardScaler().fit(initial.fillna(med))
    fitted=PCA(n_components=2,random_state=42).fit(scaler.transform(initial.fillna(med)))
    fig,axes=plt.subplots(1,3,figsize=(13,4),sharex=True,sharey=True)
    for (name,d),ax in zip(frames.items(),axes):
        sample=pd.concat([d.loc[d.target.eq(k)].sample(min(2200,int(d.target.eq(k).sum())),random_state=42)
                          for k in (0,1)])
        data=matrix(sample).reindex(columns=med.index,fill_value=0).fillna(med)
        xy=fitted.transform(scaler.transform(data))
        for target,color in [(0,"#465eac"),(1,"#c74430")]:
            mask=sample.target.eq(target).to_numpy()
            ax.scatter(xy[mask,0],xy[mask,1],s=6,alpha=.25,c=color,label=str(target))
        ax.set(title=name,xlabel="PC1",ylabel="PC2")
    axes[0].legend()
    fig.tight_layout()
    fig.savefig(out/"graphs/pca_overlap.png",dpi=145)
    plt.close(fig)
    near=[]
    for name,d in frames.items():
        # Within-cohort 1NN, stratified 2,000-per-label cap. This is a geometry audit, not a classifier score.
        sampled=pd.concat([d.loc[d.target.eq(k)].sample(min(2000,int(d.target.eq(k).sum())),random_state=43)
                            for k in (0,1)])
        vec=scaler.transform(matrix(sampled).reindex(columns=med.index,fill_value=0).fillna(med))
        distances,idx=NearestNeighbors(n_neighbors=2,n_jobs=2).fit(vec).kneighbors(vec)
        first=np.where(idx[:,0]==np.arange(len(idx)),1,0)
        near_idx=idx[np.arange(len(idx)),first]
        y=sampled.target.to_numpy()
        near.append(dict(dataset=name,sampled=len(y),sample_prevalence=y.mean(),
                         normal_opposite_neighbor=np.mean(y[near_idx[y==0]]!=0),
                         positive_opposite_neighbor=np.mean(y[near_idx[y==1]]!=1),
                         median_distance=np.median(distances[np.arange(len(idx)),first])))
    return pd.DataFrame(near),fitted.explained_variance_ratio_


def auxiliary(work,valid):
    v3=work/"FINK_FDS_V3"
    model_cfg=json.loads((work/"backup/V1/config/model_config.json").read_text(encoding="utf-8"))
    probs,encoded=predict(work,valid,valid.index)
    bundle=joblib.load(v3/"models/temporal_bundle.joblib")
    scores={"V2":probs["V2"],"IsolationForest":-bundle["isolation"].score_samples(encoded[bundle["anomaly_features"]]),
            "Rule":rule_score(valid,model_cfg["rule_weights"])}
    labels=valid.target.to_numpy()==1
    baseline_threshold=operating_points(valid.target,scores["V2"])[0]
    baseline=scores["V2"]>=baseline_threshold
    outputs=[]
    for name,score in scores.items():
        t_recall,t_cap=operating_points(valid.target,score)
        candidates=[("at_least_409",t_recall),("at_v1_fpr_cap",t_cap)]
        if name=="Rule":
            candidates.append(("any_rule",np.nextafter(0,1)))
        for policy,t in candidates:
            pred=score>=t
            outputs.append(dict(model=name,policy=policy,threshold=t,ap=average_precision_score(labels,score),
                tp=int((pred&labels).sum()),fp=int((pred&~labels).sum()),fn=int((~pred&labels).sum()),
                unique_detection_vs_v2=int((pred&~baseline&labels).sum()),
                unique_fp_vs_v2=int((pred&~baseline&~labels).sum()),
                shared_fn_vs_v2=int((~pred&~baseline&labels).sum()),shared_fp_vs_v2=int((pred&baseline&~labels).sum())))
    return pd.DataFrame(outputs)


def run(work,out,resume):
    if out.exists() and not resume:
        raise FileExistsError(out)
    for folder in ("graphs","checkpoints"):
        (out/folder).mkdir(parents=True,exist_ok=True)
    from fds_model.training.v4 import sha
    original=work/"FINK_FDS_V3/data/personal_features.parquet"
    novel=work/"FINK_FDS_V5/phase2_20261211/data/NOVEL-613_features.parquet"
    manifest=work/"FINK_FDS_Followup_20261211_v1/validation_manifest.csv"
    saved_manifest=json.loads(manifest.with_name("manifest_sha256.json").read_text(encoding="utf-8"))
    if sha(manifest)!=saved_manifest[manifest.name]:
        raise ValueError("Canonical Validation hash mismatch")
    fingerprints={f.name:sha(f) for f in (original,novel,manifest,Path(__file__))}
    checkpoint=out/"checkpoints/inputs.json"
    if checkpoint.exists() and json.loads(checkpoint.read_text())!=fingerprints:
        raise ValueError("Inputs or analysis code changed")
    checkpoint.write_text(json.dumps(fingerprints,indent=2))
    train=pd.read_parquet(original,filters=[("split","=","train")])
    valid=pd.read_parquet(original,filters=[("split","=","validation")])
    valid.index=valid.index.astype("string")
    canon=pd.read_csv(manifest,dtype={"request_id":"string"}).set_index("request_id")
    valid=valid.loc[canon.index]
    np.testing.assert_array_equal(valid[["target","amount","split","request_type"]],canon[["target","amount","split","request_type"]])
    outside=pd.read_parquet(novel,filters=[("split","=","validation")])
    frames={"Train":train,"Legacy Validation":valid,"NOVEL-613":outside}
    for d in frames.values():
        d["hour"]=d.created_at.dt.hour
    specs=json.loads((work/"FINK_FDS_V2/config/model_config.json").read_text(encoding="utf-8"))
    base=specs["models"]["tuned_6"]["features"]
    inputs_exist=all((out/f"{name}.csv").exists() for name in (
        "feature_separability_analysis","signature_conflicts","nearest_overlap","auxiliary_overlap",
        "difficulty_by_segment","domain_conditional_shift"))
    if inputs_exist:
        sep, collisions, nearest, aux, difficulty, drift=(pd.read_csv(out/f"{name}.csv") for name in (
            "feature_separability_analysis","signature_conflicts","nearest_overlap","auxiliary_overlap",
            "difficulty_by_segment","domain_conditional_shift"))
    else:
        sep,edges=compare_features(train,frames)
        conflicts=[]
        for label,d in frames.items():
            groups={"V2_exact":d[base],**{key:quantized(d,keys,edges) for key,keys in GROUPS.items()}}
            for mode,values in groups.items():
                conflicts.append({"dataset":label,"signature":mode,"rows":len(d),"positive_rows":int(d.target.sum()),
                                  **conflict(values,d.target)})
        collisions=pd.DataFrame(conflicts)
        nearest,variance=projection(out,train,frames)
        aux=auxiliary(work,valid)
        import lightgbm as lgb
        v2=lgb.Booster(model_file=str(work/"FINK_FDS_V2"/specs["models"]["tuned_6"]["path"]))
        difficulty=[]
        for name,d in frames.items():
            scored=d.assign(score=v2.predict(d[base],num_threads=3))
            groups=[("type",scored.request_type),("history",pd.cut(scored.history_count,[-1,0,4,15,31,np.inf]))]
            for kind,grp in groups:
                for key,part in scored.groupby(grp,observed=True):
                    both=part.target.nunique()==2
                    difficulty.append(dict(dataset=name,group=kind,bucket=str(key),rows=len(part),
                        positives=int(part.target.sum()),ap=average_precision_score(part.target,part.score) if both else np.nan,
                        auc=roc_auc_score(part.target,part.score) if both else np.nan))
        difficulty=pd.DataFrame(difficulty)
        drift=[]
        for col in NUMERIC+["hour"]:
            for y in (0,1):
                a=valid.loc[valid.target.eq(y),col].dropna()
                b=outside.loc[outside.target.eq(y),col].dropna()
                drift.append(dict(feature=col,target=y,legacy_median=a.median(),novel_median=b.median(),
                    ks=ks_2samp(a,b).statistic if len(a) and len(b) else np.nan))
        drift=pd.DataFrame(drift)
        for name,frame in {"feature_separability_analysis":sep,"signature_conflicts":collisions,
                           "nearest_overlap":nearest,"auxiliary_overlap":aux,
                           "difficulty_by_segment":difficulty,"domain_conditional_shift":drift}.items():
            temp=out/f"{name}.tmp"
            frame.to_csv(temp,index=False)
            temp.replace(out/f"{name}.csv")
        (out/"checkpoints/projection.json").write_text(json.dumps({"explained_variance":variance.tolist()}))
    from fds_model.training.fundamental_reports import report
    report(work,out,sep,collisions,nearest,aux,difficulty,drift)
    print(f"Fundamental audit saved: {out}",flush=True)


if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--workspace",type=Path,required=True)
    p.add_argument("--output",type=Path,required=True)
    p.add_argument("--resume",action="store_true")
    args=p.parse_args()
    run(args.workspace,args.output,args.resume)
