"""V4 result deck and reproducible charts built from measured outputs."""
from pathlib import Path
import csv

import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
import numpy as np
import pandas as pd
from sklearn.metrics import ConfusionMatrixDisplay, precision_recall_curve, roc_auc_score, roc_curve

from fds_model.training.followup_docs import table
from fds_model.training.followup_eval import metrics, operating_points


def chart(root, name, draw, size=(10, 5)):
    fig, ax = plt.subplots(figsize=size)
    draw(ax)
    ax.set_title(f"FINK V4 | {ax.get_title() or name.replace('_', ' ')}")
    fig.tight_layout()
    fig.savefig(root/"graphs"/f"{name}.png",dpi=135,bbox_inches="tight")
    plt.close(fig)


def figures(root, ref, scores, summary, gen, comparison, best, importance, types, distributions):
    names = list(dict.fromkeys(["V1", "V2", "V3", "EXP-V4-01-42", "EXP-V4-02-42", "EXP-V4-03-42", best]))
    for name in ("ap","fpr"):
        chart(root,f"model_{name}",lambda ax: summary.loc[names,name].plot.bar(
            ax=ax,title=f"Legacy Validation {name}; at least 409 TP"))
    chart(root,"model_precision_recall",lambda ax: summary.loc[names,["precision","recall"]].plot.bar(
        ax=ax,title="Legacy Validation at matched TP"))
    for kind in ("pr","roc"):
        def curve(ax):
            for label in names:
                score = scores[label]
                if kind=="pr":
                    p,r,_=precision_recall_curve(ref.target,score)
                    ax.plot(r,p,label=label)
                    ax.set(xlabel="Recall",ylabel="Precision",title="Original Validation PR curve")
                else:
                    fpr,tpr,_=roc_curve(ref.target,score)
                    ax.plot(fpr,tpr,label=label)
                    ax.set(xlabel="FPR",ylabel="TPR",title="Original Validation ROC curve")
            ax.legend(fontsize=7)
        chart(root,f"{kind}_curve",curve)
    result = summary.loc[best]
    chart(root,"confusion_matrix",lambda ax: ConfusionMatrixDisplay(
        np.asarray([[result.tn,result.fp],[result.fn,result.tp]],dtype=int)).plot(ax=ax,colorbar=False))
    ablation = summary.loc[summary.index.str.contains("add-|drop-|all|V3|flow")]
    chart(root,"feature_group_performance",lambda ax: ablation.ap.plot.bar(
        ax=ax,title="Legacy Validation AP by feature variant"),(12,6))
    if not importance.empty:
        chart(root,"shap_importance",lambda ax: importance.loc[importance.model.eq(best)].nlargest(14,"mean_abs_shap")
              .set_index("feature").mean_abs_shap.sort_values().plot.barh(ax=ax,title=f"{best} Validation mean absolute TreeSHAP"))
    kind = types.loc[types.dataset.eq("legacy_validation") & types.policy.eq("match_409")
                     & types.group.eq("request_type") & types.model.isin(["V1","V2",best])].copy()
    kr = {"\uc785\uae08":"Deposit","\ucd9c\uae08":"Withdrawal","\uc774\uccb4":"Transfer"}
    kind["value"] = kind.value.replace(kr)
    chart(root,"transaction_type_errors",lambda ax: kind.set_index(["model","value"])[["fn","fp"]].plot.bar(
        ax=ax,title="Original Validation FP/FN by transaction type"))
    held = gen.loc[gen.policy.eq("frozen_legacy_409") & gen.model.isin(["EXP-V4-00",*names])]
    chart(root,"development_generalization",lambda ax: held.pivot(index="model",columns="dataset",values="ap").plot.bar(
        ax=ax,title="Independent synthetic development cohorts AP"))
    chart(root,"class_balance",lambda ax: comparison.loc[comparison.dataset.isin(
        ["original","A-42","B-42","C-42","DEV-202","DEV-411"])].pivot(index="dataset",columns="target",values="rows")
          .plot.bar(ax=ax,logy=True,title="Train or independent synthetic development class balance"))
    for dimension, name in [("amount","amount_distribution"),("profile_type","account_profiles"),
                            ("hour","hour_distribution"),("type","transaction_type_volume"),
                            ("history","account_history"),("scenario_id","scenario_distribution")]:
        rows = distributions.loc[distributions.dimension.eq(dimension) & distributions.split.ne("warmup") &
                                 distributions.dataset.isin(["original","A-42","B-42","C-42","DEV-202"])]
        rows = rows.groupby(["dataset","bucket"],observed=True).rows.sum().reset_index()
        rows["bucket"] = rows.bucket.replace(kr)
        if dimension == "hour":
            rows["bucket"] = rows.bucket.astype(int)
        rows["fraction"] = rows.rows/rows.groupby("dataset").rows.transform("sum")
        chart(root,name,lambda ax: rows.pivot(index="bucket",columns="dataset",values="fraction")
              .plot.bar(ax=ax,title=f"Original Train / V4 arms / DEV-202 {dimension} distribution"),(12,5))
    amounts = distributions.loc[distributions.dimension.eq("amount") & (
        (distributions.dataset.eq("C-42") & distributions.split.eq("train")) |
        (distributions.dataset.eq("legacy_validation") & distributions.split.eq("validation")))].copy()
    amounts["fraction"] = amounts.rows/amounts.groupby(["dataset","target"]).rows.transform("sum")
    chart(root,"label_overlap",lambda ax: amounts.pivot(index="bucket",columns=["dataset","target"],values="fraction")
          .plot.bar(ax=ax,title="Log10 amount overlap: C-42 Train vs Original Validation"),(12,5))
    chart(root,"train_validation_shift",lambda ax: distributions.loc[
        distributions.dimension.eq("history") & distributions.dataset.isin(["original","C-42","legacy_validation"]) &
        distributions.split.ne("warmup")].pivot_table(index="bucket",columns="dataset",values="rows",aggfunc="sum")
        .pipe(lambda t: t/t.sum()).plot.bar(ax=ax,title="Original/V4 Train and original Validation history distribution"))


def explain(root, models, validation, ref, best, scores, work, threads):
    import lightgbm as lgb
    import json
    config = json.loads((work/"FINK_FDS_V2/config/model_config.json").read_text(encoding="utf-8"))
    spec = config["models"][config["recommended_model"]]
    baseline = lgb.Booster(model_file=str(work/"FINK_FDS_V2"/spec["path"]))
    rows = []
    chosen_plot = None
    sample = validation.sample(1300,random_state=42)
    for name,(model, columns) in [("V2",(baseline,spec["features"])),(best,models[best])]:
        X = sample[columns]
        matrices = model.predict(X,pred_contrib=True,num_threads=threads)
        margin = model.predict(X,raw_score=True,num_threads=threads)
        np.testing.assert_allclose(matrices.sum(axis=1),margin,atol=1e-9,rtol=1e-9)
        contrib = pd.DataFrame(matrices[:,:-1],columns=columns,index=X.index)
        gains = model.feature_importance("gain")
        for i, column in enumerate(columns):
            rows.append(dict(model=name,feature=column,mean_abs_shap=contrib[column].abs().mean(),gain=gains[i]))
        if name==best:
            chosen_plot = (X,contrib)
    if chosen_plot is not None:
        X,c = chosen_plot
        important = c.abs().mean().nlargest(12).sort_values().index
        def beeswarm(ax):
            rng = np.random.default_rng(42)
            for i,name in enumerate(important):
                rank = X[name].rank(pct=True).fillna(.5) if pd.api.types.is_numeric_dtype(X[name]) else .5
                ax.scatter(c[name],i+rng.normal(0,.09,len(c)),c=np.broadcast_to(rank,(len(c),)),
                           cmap="coolwarm",vmin=0,vmax=1,s=5,alpha=.4)
            ax.set(yticks=range(len(important)),yticklabels=important,xlabel="TreeSHAP contribution to raw margin",
                   title=f"{best} original Validation TreeSHAP")
        chart(root,"shap_beeswarm",beeswarm,(10,7))
    result = pd.DataFrame(rows)
    result.to_csv(root/"results/shap_importance.csv",index=False)
    return result


def error_analysis(root,work,ref,validation,scores,best):
    frame=ref[["target","amount","request_type"]].copy()
    old=scores["V2"]
    challenger=scores[best]
    old_cut,_=operating_points(ref.target,old)
    candidate_cut,_=operating_points(ref.target,challenger)
    old_alarm=old>=old_cut
    new_alarm=challenger>=candidate_cut
    frame["history"]=pd.cut(validation.history_count,[-1,0,4,15,31,np.inf])
    frame["hour"]=validation.created_at.dt.hour
    frame["amount_bin"]=pd.cut(frame.amount,[0,10**5,5*10**5,10**6,3*10**6,np.inf])
    frame["transition"]=np.select([old_alarm & ~new_alarm, ~old_alarm & new_alarm,old_alarm],
                                  ["cleared","new","both"],default="neither")
    records=[]
    for dim in ("request_type","history","hour","amount_bin"):
        part=frame.assign(bucket=frame[dim].astype("string")).groupby(
            ["target","transition","bucket"],observed=True).amount.agg(rows="size",amount_total="sum").reset_index()
        records.append(part.assign(dimension=dim))
    pd.concat(records,ignore_index=True).to_csv(root/"results/error_transitions.csv",index=False)
    accounts=pd.read_parquet(work/"backup/V1/data/fds_prepared.parquet",columns=["request_id","account_id"],
                             filters=[("split","=","validation")]).astype("string").set_index("request_id")
    flags=frame.assign(account=accounts.loc[frame.index,"account_id"],
                       fp_delta=(new_alarm.astype(int)-old_alarm) * frame.target.eq(0),
                       fn_delta=(old_alarm.astype(int)-new_alarm) * frame.target.eq(1))
    aggregate=flags.groupby("account")[["fp_delta","fn_delta"]].sum().to_numpy()
    rng=np.random.default_rng(42)
    simulations=np.stack([aggregate[rng.integers(0,len(aggregate),len(aggregate))].sum(axis=0) for _ in range(1000)])
    bootstrap=pd.DataFrame({"metric":["FP","FN"],"observed":aggregate.sum(axis=0),
                            "p025":np.quantile(simulations,.025,axis=0),"p975":np.quantile(simulations,.975,axis=0)})
    bootstrap.to_csv(root/"results/paired_account_bootstrap.csv",index=False)
    changes=frame.groupby(["target","transition"],observed=True).amount.agg(rows="size",amount_total="sum").reset_index()
    return changes,bootstrap


def factorial_checks(root, matched):
    contrasts, checks = [], []
    result_dir = root / "data/generated"
    for seed in (42, 77):
        paths = [result_dir / f"{arm}-{seed}.parquet" for arm in "ABC"]
        columns = ["target", "split", "created_at", "processed_at", "request_type", "amount", "to_account_no"]
        a, b, c = (pd.read_parquet(path, columns=columns) for path in paths)
        for frame in (a, b, c):
            frame.index = frame.index.str.split("-R", n=1).str[-1]
            frame["to_account_no"] = frame.to_account_no.str.replace(r"^[ABC]-\d+-", "", regex=True)
            frame.sort_index(inplace=True)
        np.testing.assert_array_equal(a.target, b.target)
        np.testing.assert_array_equal(a.target, c.target)
        mask = c.target.eq(1)
        pd.testing.assert_frame_equal(c.loc[mask], b.loc[mask])
        pd.testing.assert_frame_equal(c.loc[~mask], a.loc[~mask])
        checks.append({"generator_seed": seed, "paired_rows": len(c),
                       "positive_retained_b_vs_c": int(mask.sum()), "normal_retained_a_vs_c": int((~mask).sum())})
        a, b, c = (matched.loc[f"EXP-V4-0{i}-{seed}"] for i in (1, 2, 3))
        ref = matched.loc["EXP-V4-refit-original"]
        for metric in ("ap", "fp", "fn", "recall"):
            contrasts.append({"generator_seed":seed,"metric":metric,"A_minus_original":a[metric]-ref[metric],
                              "B_minus_original":b[metric]-ref[metric],"C_minus_original":c[metric]-ref[metric],
                              "A_B_interaction":c[metric]-a[metric]-b[metric]+ref[metric]})
    pd.DataFrame(checks).to_csv(root/"results/factorial_integrity.csv",index=False)
    pd.DataFrame(contrasts).to_csv(root/"results/factorial_contrasts.csv",index=False)


def source_and_separation(root, work):
    source = Path("C:/Users/Public/Documents/fink_fds_full.csv")
    legacy = pd.read_parquet(work/"backup/V1/data/fds_prepared.parquet",
        columns=["request_id","split","amount","target","request_type","created_at"],
        filters=[("split","in",["warmup","train","validation"])])
    if source.exists():
        records = []
        with source.open(encoding="utf-8-sig",newline="") as stream:
            reader = csv.reader(stream)
            header = next(reader)
            split_col = header.index("split")
            positions = [header.index(name) for name in legacy.columns]
            for row in reader:
                if row[split_col] in ("warmup","train","validation"):
                    records.append([row[i] for i in positions])
        raw = pd.DataFrame(records,columns=legacy.columns)
        raw["amount"] = raw.amount.astype("int64")
        raw["target"] = raw.target.astype("int64")
        raw["created_at"] = pd.to_datetime(raw.created_at,format="mixed")
        legacy["request_id"] = legacy.request_id.astype("string")
        raw["request_id"] = raw.request_id.astype("string")
        pd.testing.assert_frame_equal(raw.set_index("request_id").sort_index(),
            legacy.assign(request_type=legacy.request_type.astype(object)).set_index("request_id").sort_index(),
            check_dtype=False,check_categorical=False)
        pd.DataFrame([{"development_rows_verified":len(raw),"test_labels_accessed":0}]).to_csv(
            root/"results/original_csv_agreement.csv",index=False)
    diagnostics = []
    for name in ("A-42","B-42","C-42","A-77","B-77","C-77"):
        data=pd.read_parquet(root/"data/features"/f"{name}.parquet",filters=[("split","=","train")])
        for column in data.select_dtypes(include="number"):
            if column=="target":
                continue
            vector=data[column]
            fill=vector.median()
            if pd.isna(fill):
                continue
            score=roc_auc_score(data.target,vector.fillna(fill))
            diagnostics.append(dict(dataset=name,feature=column,auc=max(score,1-score),
                                    perfect_separation=score in (0.,1.)))
    pd.DataFrame(diagnostics).to_csv(root/"results/single_feature_separation.csv",index=False)


def report(root,work,ref,validation,scores,models,outputs,eligible,threads):
    from importlib.metadata import version
    from shutil import copyfile
    import sys

    repository = Path(__file__).resolve().parents[2]
    for source in (repository/"fds_model/v4_sequences.py", repository/"fds_model_tests/test_fds_synthetic_v4.py",
                   repository/"fds_model/training/v4.py",Path(__file__)):
        copyfile(source,root/"generators"/source.name)
    packages = ("numpy","pandas","pyarrow","scipy","scikit-learn","lightgbm","joblib","matplotlib","optuna")
    (root/"config/environment.txt").write_text(
        f"Python {sys.version.split()[0]}\n" + "".join(f"{name}=={version(name)}\n" for name in packages),
        encoding="utf-8",
    )
    overall=outputs["model_comparison"]
    matched=overall.loc[overall.policy.eq("match_409")].set_index("model")
    factorial_checks(root,matched)
    source_and_separation(root,work)
    v2_score = np.asarray(scores["EXP-V4-00"])
    refit_score = np.asarray(scores["EXP-V4-refit-original"])
    v2_cut, _ = operating_points(ref.target, v2_score)
    agreement = {"max_absolute_score_delta": float(np.max(np.abs(v2_score-refit_score))),
                 "saved_threshold_classification_changes": int(np.count_nonzero(
                     (v2_score>=v2_cut) != (refit_score>=v2_cut)))}
    pd.DataFrame([agreement]).to_csv(root/"results/control_reproduction.csv",index=False)
    gen=outputs["generalization_results"]
    types=outputs["transaction_type_comparison"]
    base=matched.loc["EXP-V4-00"]
    new_models = [name for name in models if name != "EXP-V4-refit-original"]
    best=max(new_models,key=lambda name:(matched.loc[name,"ap"],-matched.loc[name,"fp"]))
    low_fp=min(new_models,key=lambda name:(matched.loc[name,"fp"],-matched.loc[name,"ap"]))
    if best not in set(gen.model):
        model, columns = models[best]
        extra = []
        for dataset in sorted(gen.dataset.unique()):
            frame = pd.read_parquet(root/"data/features"/f"{dataset}.parquet",
                                    filters=[("split","=","validation")])
            frame = frame.assign(probability=model.predict(frame[columns],num_threads=threads))
            threshold = matched.loc[best,"threshold"]
            extra.append({"dataset":dataset,"model":best,"policy":"frozen_legacy_409","threshold":threshold,
                          "holding":int(frame.probability.ge(threshold).sum()), **metrics(frame,threshold)})
        gen = pd.concat([gen,pd.DataFrame(extra)],ignore_index=True)
        gen.to_csv(root/"results/generalization_results.csv",index=False)
    # Promotion requires improvement at the matched point and no transfer degradation.
    core=set(eligible) | {"V4-limited-optuna"}
    transfer = types.loc[types.value.eq("\uc774\uccb4") & types.policy.eq("match_409") &
                         types.dataset.eq("legacy_validation")].set_index("model")
    frozen=gen.loc[gen.policy.eq("frozen_legacy_409")]
    reviewed=[]
    for name in core.intersection(models):
        m=matched.loc[name]
        same_cohorts=frozen.loc[frozen.model.eq(name)].set_index("dataset")
        dev_base=frozen.loc[frozen.model.eq("EXP-V4-00")].set_index("dataset")
        if (m.ap>base.ap and m.fp<base.fp and transfer.loc[name,"fn"]<=transfer.loc["EXP-V4-00","fn"]
            and len(same_cohorts)==len(dev_base) and (same_cohorts.ap>=dev_base.ap).all()):
            reviewed.append(name)
    recommendation=max(reviewed,key=lambda name:matched.loc[name,"ap"]) if reviewed else "V2 tuned_6"
    importance=explain(root,models,validation,ref,best,scores,work,threads)
    changes,bootstrap=error_analysis(root,work,ref,validation,scores,best)
    distributions=outputs["data_distributions"]
    if "label" in distributions:
        distributions = distributions.assign(target=distributions.target.fillna(distributions.label)
                                             if "target" in distributions else distributions.label).drop(columns="label")
    def legacy_distribution():
        history=pd.cut(validation.history_count,[-1,0,4,15,31,np.inf]).astype("string")
        amount=pd.cut(np.log10(ref.amount),[0,3,4,4.5,5,5.5,6,6.5,7,8],include_lowest=True).astype("string")
        blocks=[]
        for dimension,bins in (("history",history),("amount",amount)):
            rows=ref.assign(bucket=bins).groupby(["target","bucket"],observed=True).size().rename("rows").reset_index()
            blocks.append(rows.assign(dataset="legacy_validation",dimension=dimension,split="validation"))
        return pd.concat(blocks)
    distributions=pd.concat([distributions.loc[distributions.dataset.ne("legacy_validation")],
                             legacy_distribution()],ignore_index=True)
    distributions.to_csv(root/"results/data_distributions.csv",index=False)
    figures(root,ref,scores,matched,gen,outputs["dataset_comparison"],best,importance,types,distributions)
    b=matched.loc[best]
    abc=["EXP-V4-01-42","EXP-V4-02-42","EXP-V4-03-42",
         "EXP-V4-01-77","EXP-V4-02-77","EXP-V4-03-77"]
    primary=matched.loc[["V1","V2","V3",*abc,best]].reset_index().drop_duplicates("model")
    coredata=outputs["dataset_comparison"]
    drift=outputs["feature_comparison"]
    flow=matched.loc[[n for n in matched.index if n.endswith("-flow") or n.startswith("EXP-V4-0")
                      and n not in ["EXP-V4-00"]]].reset_index()
    transfer_view=types.loc[types.dataset.eq("legacy_validation") & types.policy.eq("match_409") &
                            types.group.eq("request_type") & types.model.isin(["V1","V2","V3",best])]
    families=types.loc[types.dataset.ne("legacy_validation") & types.policy.eq("frozen_legacy_409") &
                       types.group.eq("anomaly_scenario") & types.value.eq("regime_change") &
                       types.model.isin(["EXP-V4-00",best])].rename(columns={"value":"scenario"})
    promoted=bool(eligible)
    paragraphs={
        "original_data_generation_analysis.md": """# 원본 생성 구조 분석
저장소 external-server/src/main/resources/db/init2.sql에서 Warm-up와 기간별 블록을 확인했다.
Train 이상 블록은 11개 중 10개, Validation은 10개 중 1개이며 각 블록 말단에 이상 라벨을 둔다.
Train 이상 블록은 첫 행을 생략한다. 블록 시나리오 번호는 기간별로 회전하고, 시나리오에 따라
유형·금액·요청 간격·수취처를 함께 설정한다. 정상과 이상에 시간순 이력 및 정책별 신호를
제공하는 장점이 있다. 블록 생성과 피처가 같은 신호를 공유해 일반화가 어려워질 수 있다.
CSV에 시나리오·생성 버전이 없어 개별 SQL 시나리오와 원본 행을 연결할 수 없다.
원본 수치, 클래스별 금액·시간·유형·이력·수취처 비교는 results/dataset_comparison.csv와
data_distributions.csv를 참조한다. 기존 독립 Test 데이터에 대한 분석은 진행하지 않았다.
""",
        "synthetic_data_design.md": """# 합성 데이터 및 비교 설계
A는 정상 슬롯, B는 이상 슬롯, C는 양쪽 이벤트의 직접 입력을 바꾸는 2요인 비교다.
원본 210,000 Train 슬롯, 59,600 Warm-up, 라벨, 계좌별 거래 수와 상대적 이벤트 순서를 유지했다.
시각 조정은 앞뒤 간격의 45% 이내와 기존 split 범위로 제한한다. 처리 지연을 유지하며
정책 피처는 수정된 전체 계좌 스트림에서 다시 계산한다. 같은 시드에서 C의 직접 입력은 A와 B의
개입을 합친 것이다. 반대 클래스의 직접 필드가 유지돼도 주변 이력이 바뀌므로 그 피처는 바뀔 수 있다.
원본 수준에서 변경하지 않은 Warm-up은 각 새 네임스페이스에 함께 복제했다. 계좌·요청·수취인 식별자에
별도 네임스페이스를 적용했다. 클래스별 슬롯 수와 원본 라벨 사전확률을 고정했으므로 표본수 증가의 효과는 없다.
데이터에는 거래 상태·시각과 거래 스키마만 두고 프로파일과 가상 사건 메타데이터는 별도 Parquet으로 분리했다.
독립 DEV-202·411은 신규 계좌·별도 시드·새 기간·비동일 이벤트와 1%/3% 긍정 비율을 사용한다.
""",
        "normal_behavior_profiles.md": """# 정상 행동 프로파일
계좌별 규모·주기 선호·활동 선호 시간·수취인 풀을 난수로 설정하고 계절적 변화,
반복 수취인 및 신규 수취인, 간헐적 고액, 유형 혼합을 적용한다.
주기적인 계좌와 소액·고액·야간·다수 수취인 특성은 중첩될 수 있다. profile_type은 집계 표시용 대표 값이다.
저활동 계좌와 기존 거래 이력량 정보는 원본 슬롯 유지로 표현하고, 독립 개발 세트에는
냉시작 및 길이가 다른 계좌를 별도로 포함했다. 훈련 3개 팔의 총 거래 빈도는 통제로 고정했으므로,
신규 계좌 생성의 효과나 전체 거래량 증가 효과를 이 실험에서 추정할 수 없다.
정상 요청 시각은 기존 이웃 간격에서만 바뀐다. 원장 잔액, 거래의 법적 정당성, 실제 고객 행동 다양성은
데이터에 존재하지 않으며 이 생성기에서 검증하지 않았다.
""",
        "anomaly_scenario_design.md": """# 가상 이상 사건 설계
상대 금액, 거래 시각, 간격 문맥, 신규 수취인, 거래 유형, 복합 특성, 정상과 겹치는 사건을 사용했다.
학습에서는 기존 이상 슬롯의 가상 라벨을 유지한 상태에서 독립 난수로 시나리오를 배정하고,
독립 DEV에서는 먼저 사건 슬롯을 추출한 후 관측 입력을 변화시켰다. 룰 적중 여부로 라벨을 생성하지 않았다.
문맥 변화는 기존 이웃 이벤트와의 거리 조정이며 새 거래 삽입으로 활동량을 부풀리지 않는다.
regime_change는 독립 DEV 전용이며 복합 특성 변형을 사용한다. 일부 구성 요소를 학습의 복합 사건과
공유하므로 전혀 새로운 물리적 사기 메커니즘을 검증한 것으로 해석할 수 없다.
실제 사기나 탐지 회피를 검증하는 데이터가 아니다.
""",
        "data_quality_report.md": f"""# 데이터 품질과 시점 검증
{table(outputs['data_quality'],['dataset','replay_rows'])}

계좌 샘플별 미래 삭제 및 미확정 상태 변경 후 동일 시점 피처가 동일했다.
요청 ID·라벨·기간·처리시각과 Train 클래스 수를 점검했다. 피처 결측과 무한대,
클래스별 KS와 중앙값은 feature_comparison.csv, 중복·처리시각·수취인 결측은 dataset_comparison.csv에 있다.
원본 CSV와 백업 Parquet의 개발 구간 교차검증은 original_csv_agreement.csv,
수치 피처 단독 순위 분리 검사는 single_feature_separation.csv에 기록했다.
계좌·프로파일·시나리오·일정 관계는 집계로 관찰할 수 있다.
모델 입력은 설정의 명시된 V2/V3/그룹 피처만 사용했고 라벨·시나리오·계좌 ID는 제외했다.
""",
        "distribution_shift_comparison.md": f"""# 분포 변화
{table(coredata,['dataset','target','rows','fraction','accounts','account_median_requests','amount_median','amount_p95'])}

조건부 KS 상위 피처
{table(drift.nlargest(12,'ks'),['dataset','feature','target','original_median','generated_median','ks'])}

계좌 슬롯 고정은 계좌별 거래량 차이 통제에 유리하지만 V3에서 발견한 합성 시나리오의 잠재적 구조를
제거하지 않는다. 분포를 흔든 결과가 실제 운영 일반화로 이어지는지는 검증 범위 밖이다.
""",
        "error_analysis.md": f"""# 동일 요청 ID 오류 분석
비교 모델 {best}의 409건 이상 매칭 운영점과 V2를 비교했다.

{table(changes,['target','transition','rows','amount_total'])}

{table(transfer_view,['model','value','tp','fp','fn','recall','fn_amount','fp_amount'])}

{table(bootstrap,['metric','observed','p025','p975'])}

계좌 단위 짝지은 1,000회 부트스트랩의 구간이다. 시드 및 훈련 자체의 변동과
독립적으로 해석한다. 시간대·이력·금액구간별 관측은 error_transitions.csv에 있다.
신규 합성 프로파일을 원본 Validation 계좌에 부여하지 않았으므로 Validation 오류와의 관계는
관측 계좌 이력량으로만 비교한다. 업무량은 탐지 건수 HOLDING 가정이며 운영 라우팅은 미확정이다.
""",
        "explainability_report.md": f"""# TreeSHAP과 피처 사용
V2와 {best}를 동일한 원본 Validation 1,300건에서 비교했다.
TreeSHAP 합계와 모델 raw margin이 일치했다.
{table(importance.sort_values('mean_abs_shap',ascending=False).groupby('model').head(7),
 ['model','feature','gain','mean_abs_shap'])}

중요도는 모델이 활용한 신호의 크기다. 가상 시나리오의 인과 설명이나 실제 사기 원인으로 해석하지 않는다.
""",
        "deep_learning_handoff.md": f"""# 딥러닝 인수인계
신규 스키마 데이터와 메타데이터는 data/generated 및 data/metadata, 독립 개발 코호트는
data/development_validation에 별도로 저장했다. 요청별 V2/V3 피처 Parquet은
data/features에 있다. 표형 MLP/FT-Transformer는 승인된 피처를 사용하고 identity·target·메타데이터를
모델 입력에서 제외한다. GRU/Transformer는 V3의 계좌·생성 시각·요청 ID 정렬과
strict history stop 규격을 사용할 수 있도록 별도 시퀀스 내보내기 단계를 사용한다.
이번 연구는 추천 변경과 시퀀스 자동 교체를 하지 않았다. 기존 Colab·ML 환경과 기존 V3의
sequence_events/sequence_queries는 보존했다. V4 딥러닝 학습은 실행하지 않았다.

V3 공통 로더 형태로 내보내는 명령은 아래와 같다. 이 exporter는 소규모 Train/DEV 데이터로 검증했다.
별도 연구 환경에서 실행하며 데이터와 코드가 같은 계보를 쓰도록 버전을 고정한다.

```powershell
python -m fds.v4_sequences --train '{root / 'data/generated/C-42.parquet'}' --dev '{root / 'data/development_validation/DEV-202.parquet'}' --output '{root / 'data/sequences_C42_DEV202'}'
```

시퀀스가 생성되면 `fds.deep_data.FdsDataset`에 출력 디렉터리와 그 안의 development_identity.csv를 전달한다.
DEV와 기존 원본 Validation의 요청 ID는 서로 다르므로 원본 공통 평가와 DEV 결과를 별도로 기록한다.
""",
        "reproduction_commands.md": f"""# 재현 방법
저장소 ai-server에서 기존 Python 3.12 가상환경을 사용한다.
NumPy, pandas, PyArrow, SciPy, scikit-learn, LightGBM, joblib, matplotlib 필요.
선택된 모델의 제한 탐색에만 기존 Optuna를 사용한다. 신규 GPU/딥러닝 환경 설치는 필요 없다.

```powershell
.venv/Scripts/python.exe -X utf8 -m unittest discover -s tests
.venv/Scripts/python.exe -X utf8 -m fds_model.training.v4 --workspace '{work}' --run-name {root.name}_repro --threads {threads}
```

결과 경로는 새 이름을 선택한다. config/settings.json과 dataset_manifest.json의
시드·파라미터·해시, experiments 결과의 모델 조건을 함께 보관한다.
이번 실행에서 확인한 Python 및 패키지 버전은 config/environment.txt에 있다.
학습과 결과 CSV가 끝난 뒤 보고서만 다시 생성할 때는 원래 run-name에 --report-only를 추가한다.
""",
        "final_model_report.md": f"""# FINK V4 최종 연구 결과
**연구 추천 {recommendation}**. V4에서 원본 Validation AP가 가장 높은 후보는 {best}
(AP {b.ap:.6f}, FP {b.fp:.0f}, FN {b.fn:.0f})다. V2 AP는 {base.ap:.6f}이며 FP {base.fp:.0f}, FN {base.fn:.0f}다.
동일 탐지 조건의 V4 최소 FP 후보는 {low_fp}이며 FP {matched.loc[low_fp,'fp']:.0f},
TP {matched.loc[low_fp,'tp']:.0f}, AP {matched.loc[low_fp,'ap']:.6f}다.
원본·독립 개발 검증은 별도이며, 독립 Test·배포 작업은 수행하지 않았다.

## 데이터 개입 비교
{table(primary,['model','ap','roc_auc','tp','fp','fn','precision','recall','fpr'])}

A는 정상, B는 이상, C는 두 그룹 다양화다. 두 데이터 시드는 비교하지만 훈련 표본 수와 10% 비율은 고정했다.
원본 재학습과 보존 V2 대조의 최대 점수 차이는 {agreement['max_absolute_score_delta']:.6g},
V2 매칭 임계값에서 분류가 달라진 건수는 {agreement['saved_threshold_classification_changes']}건이다.
409 TP 매칭에 점수 동률이 있으면 409를 넘을 수 있다. 미탐과 오탐의 비교에는 실측 TP를 함께 사용한다.
업무에는 거래 유형별 리스크와 사람 검토 비용이 필요해 임의의 새 운영 임계값을 확정하지 않았다.

## 흐름 피처와 독립 개발 데이터
{table(flow,['model','ap','fp','fn'])}

{table(frozen.loc[frozen.model.isin(['EXP-V4-00',*abc,best])],
       ['dataset','model','ap','roc_auc','tp','fp','fn','fpr','holding'])}

위 DEV 정책은 원본 Validation에서 선택된 임계값을 그대로 적용한다. 개발 세트 자체에서 조정한
비교 운영점은 generalization_results.csv에 별도 표기되며 동결 임계값의 일반화 성능과 구분된다.
합성 DEV에서 AP가 높아져도 동결 운영점에서 오경보와 HOLDING이 증가할 수 있다.
순위 지표, 원본 Validation, 동결 임계값의 업무 부담을 함께 비교한다.
{table(families,['dataset','model','scenario','rows','tp','fn','recall'])}

## 판단 범위
승격 기준은 V2 대비 원본 AP 상승과 FP 감소, 이체 미탐 비증가, 두 DEV의 AP 비하락이다.
추가 최적화 시작 기준의 두 조건(AP·FP)을 만족한 고정 팔은 {len(eligible)}개다.
V4는 원본 합성 분포에서의 데이터 조작 실험으로 딥러닝 대조 연구에 사용할 수 있다.
데이터 수 확대를 우선하기 전에 계좌별 시간 연속성·대표성 및 분할 간 조건부 차이를 확인해야 한다.
실제 사기 확정 라벨과 운영 부담 검증, 승인된 독립 Test가 남아 있다.
""",
    }
    for name, value in paragraphs.items():
        (root/"reports"/name).write_text(value,encoding="utf-8")
