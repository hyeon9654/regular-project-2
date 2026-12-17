"""V5 measured post-run reports and V4 distribution diagnostics."""
import json
from pathlib import Path

import lightgbm as lgb
import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
import numpy as np
import pandas as pd
from scipy.stats import ks_2samp, wasserstein_distance

from fds_model.training.followup_docs import table
from fds_model.training.followup_eval import operating_points


def shift(a, b):
    a = np.asarray(a,dtype=float)
    b = np.asarray(b,dtype=float)
    a = a[np.isfinite(a)]
    b = b[np.isfinite(b)]
    if not len(a) or not len(b):
        return dict(ks=np.nan,wasserstein=np.nan,psi=np.nan,overlap=np.nan)
    edges=np.r_[-np.inf,np.unique(np.quantile(a,np.linspace(.1,.9,9))),np.inf]
    x=np.histogram(a,edges)[0]+.5
    y=np.histogram(b,edges)[0]+.5
    x,y=x/x.sum(),y/y.sum()
    return dict(ks=ks_2samp(a,b).statistic,wasserstein=wasserstein_distance(a,b),
                psi=float(np.sum((y-x)*np.log(y/x))),overlap=float(np.minimum(x,y).sum()))


def chart(out,name,data,title,kind="bar"):
    fig,ax=plt.subplots(figsize=(12,5))
    data.plot(kind=kind,ax=ax,title=title)
    fig.tight_layout()
    fig.savefig(out/"graphs"/f"{name}.png",dpi=135,bbox_inches="tight")
    plt.close(fig)


def v4_audit(out,work,threads):
    v4=work/"FINK_FDS_V4"
    v3=work/"FINK_FDS_V3"
    v2=work/"FINK_FDS_V2"
    cols=["amount","transaction_count_24h","recent_count_1h","time_since_last_transaction",
          "amount_ratio_3m","recipient_frequency_ratio","recipient_familiarity","history_count",
          "hour_probability","request_count_7d","prior_amount_7d","activity_ratio_24h_7d",
          "same_type_count_7d","night_flag"]
    old=pd.read_parquet(v3/"data/personal_features.parquet", filters=[("split","=","train")])
    legacy=pd.read_parquet(v3/"data/personal_features.parquet", filters=[("split","=","validation")])
    frames={"original":old}
    for arm in "ABC":
        for seed in (42,77):
            key=f"{arm}-{seed}"
            frames[key]=pd.read_parquet(v4/"data/features"/f"{key}.parquet",filters=[("split","=","train")])
    rows, overlaps, types=[],[],[]
    for name,f in frames.items():
        for column in [c for c in cols if c in f]:
            n=f.loc[f.target.eq(0),column]
            p=f.loc[f.target.eq(1),column]
            overlaps.append(dict(dataset=name,feature=column,normal_median=n.median(),positive_median=p.median(),
                                 **shift(n,p)))
            if name!="original":
                for y in (0,1):
                    x=old.loc[old.target.eq(y),column]
                    z=f.loc[f.target.eq(y),column]
                    rows.append(dict(dataset=name,label=y,feature=column,original_median=x.median(),
                                     variant_median=z.median(),original_missing=x.isna().mean(),
                                     variant_missing=z.isna().mean(),**shift(x,z)))
        types.append(f.groupby(["target","request_type"],observed=True).size().rename("rows").reset_index().assign(dataset=name))
    conditional=pd.DataFrame(rows)
    overlap=pd.DataFrame(overlaps)
    conditional.to_csv(out/"results/v4_conditional_shift.csv",index=False)
    overlap.to_csv(out/"results/v4_class_overlap.csv",index=False)
    pd.concat(types).to_csv(out/"results/v4_type_distribution.csv",index=False)
    distribution=pd.read_csv(v4/"results/data_distributions.csv")
    dimensions=distribution.loc[distribution.split.eq("train") & distribution.dimension.isin(
        ["hour","type","history","seen_recipient","amount"])]
    dimensions.to_csv(out/"results/v4_behavior_distribution.csv",index=False)
    stratified = []
    for dim, subset in dimensions.groupby("dimension"):
        for label, group in subset.groupby("target"):
            matrix=group.pivot_table(index="bucket",columns="dataset",values="rows",aggfunc="sum",fill_value=0)
            matrix=matrix.div(matrix.sum())
            for name in matrix.columns.difference(["original"]):
                stratified.append({"dimension":dim,"target":label,"dataset":name,
                                   "total_variation":.5*(matrix[name]-matrix["original"]).abs().sum()})
    aggregate=pd.DataFrame(stratified)
    aggregate.to_csv(out/"results/v4_behavior_total_variation.csv",index=False)
    bench=pd.read_csv(v4/"results/model_comparison.csv")
    bench=bench.loc[bench.policy.eq("match_409") & (
        bench.model.str.startswith("EXP-V4-0") | bench.model.str.endswith("-flow"))]
    gen=pd.read_csv(v4/"results/generalization_results.csv")
    gen=gen.loc[gen.policy.eq("frozen_legacy_409") & gen.model.isin(
        ["EXP-V4-00","EXP-V4-01-42","EXP-V4-02-42","EXP-V4-03-42"])]
    spec=json.loads((v2/"config/model_config.json").read_text(encoding="utf-8"))["models"]["tuned_6"]
    score_rows=[]
    dev={name:pd.read_parquet(v4/"data/features"/f"{name}.parquet",filters=[("split","=","validation")])
         for name in ("DEV-202","DEV-411")}
    for model,path in {"V2":v2/spec["path"],**{f"{arm}-{seed}":v4/"models"/
            f"EXP-V4-0{i}-{seed}.txt" for i,arm in enumerate("ABC",1) for seed in (42,77)}}.items():
        model_obj=lgb.Booster(model_file=str(path))
        lv=model_obj.predict(legacy[spec["features"]],num_threads=threads)
        threshold=operating_points(legacy.target,lv)[0]
        for name,data in {"legacy_validation":legacy,**dev}.items():
            score=lv if name=="legacy_validation" else model_obj.predict(data[spec["features"]],num_threads=threads)
            for label in (0,1):
                s=score[data.target.eq(label)]
                score_rows.append(dict(model=model,dataset=name,target=label,rows=len(s),threshold=threshold,
                                       mean=s.mean(),p10=np.quantile(s,.1),median=np.median(s),
                                       p90=np.quantile(s,.9),p99=np.quantile(s,.99),alert_rate=(s>=threshold).mean()))
    score=pd.DataFrame(score_rows)
    score.to_csv(out/"results/v4_score_distribution.csv",index=False)
    chart(out,"v4_conditional_ks",conditional.loc[conditional.dataset.isin(["A-42","B-42","C-42"])].pivot(
          index=["feature","label"],columns="dataset",values="ks"),"V4 Train | class-conditional KS vs original")
    chart(out,"v4_normal_scores",score.loc[score.target.eq(0) & score.model.isin(["V2","A-42","B-42","C-42"])].pivot(
          index="dataset",columns="model",values="alert_rate"),"V4 | normal alert rate at each model's legacy operating point")
    return conditional,overlap,aggregate,bench,gen,score


def load_or_audit(out,work,threads):
    names=("v4_conditional_shift","v4_class_overlap","v4_behavior_total_variation",
           "v4_prior_model_comparison","v4_prior_generalization","v4_score_distribution")
    files=[out/"results"/f"{name}.csv" for name in names]
    if all(path.exists() for path in files):
        return tuple(pd.read_csv(path) for path in files)
    analysis=v4_audit(out,work,threads)
    for path,data in zip(files,analysis):
        if not path.exists():
            data.to_csv(path,index=False)
    return analysis


def write_reports(out,work,quality,rows,types,shortlist,threads):
    conditional,overlap,behavior,bench,prior_gen,score=load_or_audit(out,work,threads)
    amount_overlap=overlap.loc[overlap.feature.eq("amount") & overlap.dataset.isin(["original","A-42","B-42","C-42"])]
    calibration=rows.loc[rows.dataset.eq("internal_calibration") & rows.policy.eq("internal_calibration_recall")]
    initial=quality.loc[(quality.generator_seed.eq(42)) & quality.arm.ne("original")]
    known=rows.loc[rows.dataset.eq("legacy_validation")]
    exploration=known.loc[known.policy.eq("exploratory_recall")].sort_values("ap",ascending=False)
    compare_columns=["model","ap","roc_auc","tp","fp","fn","recall","precision","fpr"]
    fixed=rows.loc[rows.policy.eq("fixed_internal_recall")]
    stable=quality.loc[quality.generator_seed.eq(77),"model"].tolist()
    benchmark=exploration.set_index("model").loc["V2-saved"]
    scores=exploration.loc[~exploration.model.isin(["V2-saved","MIX-00"])]
    best=scores.iloc[0]
    best_key=best.model
    least=scores.sort_values(["fp","ap"],ascending=[True,False]).iloc[0]
    fair=fixed.loc[fixed.model.isin(["MIX-00",best_key])].sort_values(["dataset","model"])
    baseline=fixed.loc[fixed.model.eq("MIX-00")].set_index("dataset")
    stability=[]
    for initial_name in shortlist:
        confirm=initial_name.replace("G42","G77")
        for model in (initial_name,confirm):
            leg=exploration.set_index("model").loc[model]
            dev=fixed.loc[fixed.model.eq(model) & fixed.dataset.ne("legacy_validation")]
            orig=fixed.loc[fixed.model.eq(model) & fixed.dataset.eq("legacy_validation")].iloc[0]
            stability.append(dict(model=model,ap=leg.ap,tp=leg.tp,fp=leg.fp,
                                  fixed_legacy_fp=orig.fp,fixed_legacy_recall=orig.recall,
                                  dev_202_ap=dev.loc[dev.dataset.eq("DEV-202"),"ap"].iloc[0],
                                  dev_411_ap=dev.loc[dev.dataset.eq("DEV-411"),"ap"].iloc[0]))
    stable_table=pd.DataFrame(stability)
    stable_table.to_csv(out/"results/seed_confirmation.csv",index=False)
    qualified=[]
    for candidate in stable:
        pair=[candidate,candidate.replace("G77","G42")]
        passes=True
        for model in pair:
            m=exploration.set_index("model").loc[model]
            data=fixed.loc[fixed.model.eq(model)].set_index("dataset")
            passes &= bool(m.ap>=benchmark.ap and m.fp<=benchmark.fp and
                           (data.ap>=baseline.ap).all() and (data.fp<=baseline.fp).all() and
                           (data.recall>=baseline.recall).all())
        if passes:
            qualified.append(candidate)
    recommendation = "V2 tuned_6" if not qualified else ", ".join(qualified)
    chart(out,"v5_legacy_ap",exploration.set_index("model").ap,"V5 | original Validation exploratory AP")
    chart(out,"v5_fixed_false_positives",fixed.pivot(index="model",columns="dataset",values="fp"),
          "V5 | false positives under frozen internal-recall thresholds")
    chart(out,"v5_dev_ap",rows.loc[rows.policy.eq("exploratory_recall") & rows.dataset.isin(["DEV-202","DEV-411"])]
          .pivot(index="model",columns="dataset",values="ap"),"V5 | reused DEV cohorts AP")
    chart(out,"v5_mixing_ratio",initial.pivot(index="requested_percent",columns="arm",values="ap"),
          "V5 | original Validation AP by whole-account mixing ratio",kind="line")

    legacy_types=types.loc[types.dataset.eq("legacy_validation") & types.policy.eq("exploratory_recall") &
                           types.model.isin(["V2-saved",best_key])]
    docs={
        "v4_failure_analysis.md":f"""# V4 성능 저하 원인 분석

V4는 원본 거래 슬롯을 유지한 합성 개입이었다. A는 정상 직접 입력, B는 이상 직접 입력,
C는 양쪽을 수정했다. 계좌 이력 피처는 주변 사건이 바뀌면 반대 클래스에서도 달라진다.
원본 SQL의 시나리오별 블록과 주기 구조가 특정 흐름 신호에 연동될 수 있으나
원본 사건 ID가 없어 규칙 암기의 기여를 직접 추정할 수 없다.

## 원본 Validation, 두 생성 시드 및 흐름 피처
{table(bench,["model","ap","tp","fp","fn","fpr"])}

## 라벨 조건부 변화
{table(conditional.nlargest(18,"ks"),["dataset","label","feature","original_median","variant_median","ks","psi","wasserstein"])}

거래금액·시간대·유형·과거 이력 및 반복 수취처 변화는 v4_behavior_distribution.csv와
v4_behavior_total_variation.csv에 있다. 수취처 친숙도는 개인화 피처가 저장된 첫 생성 시드에서만 비교했다.
KS는 경험 분포의 거리, PSI는 원본 Train 분위수 구간과 0.5 보정, Wasserstein은 변수 단위의 거리다.
0과 1의 금액/빈도 등 중복은 같은 방법의 구간 overlap으로 별도 저장했다.
거래량 슬롯 유지로 계좌별 개수는 통제되지만 개별 시점, 같은 유형/수취처 관계, 가용한 결과는 달라질 수 있다.
어떤 한 피처가 인과 원인이라는 증거는 없다.

{table(amount_overlap,["dataset","normal_median","positive_median","ks","overlap"])}

C에서는 거래 금액만으로 정상과 이상을 구분할 수 있는 정도가 약해졌다. 이 현상과 흐름 모델의 AP 하락은
함께 관찰되었다. 흐름 피처에는 과거 거래 구조와 생성 슬롯에 결합된 신호가 남았을 가능성이 있다.

## V4-C의 오경보 및 개발 세트 AP
{table(score.loc[score.model.isin(["V2","C-42","C-77"]) & score.target.eq(0)],
       ["model","dataset","threshold","median","p90","p99","alert_rate"])}

{table(prior_gen,["model","dataset","ap","tp","fp","fn","holding"])}

C의 정상 점수 상위 분포 및 알림 비중, 원본과 개발의 AP를 함께 확인했다.
새 합성 환경에서 C의 AP가 높다는 것은 해당 표본에서 정상보다 이상을 앞에 놓는 순위가 개선됐음을 뜻한다.
C와 DEV가 일부 생성 규칙을 공유하므로 분포 친화성은 가능한 설명이며 실제 은행 사기나 독립 성능의 근거가 아니다.
고정 임계값에서 높은 정상 점수 및 오경보가 함께 관찰되어 순위 개선을 업무량 개선으로 해석할 수 없다.
""",
        "data_mixing_design.md":f"""# V5 계좌 단위 혼합 설계

원본과 V4가 공유하는 canonical 요청 슬롯을 먼저 복원하고 계좌별로 V4 또는 원본 이력 전체를 선택한다.
A/B/C는 같은 혼합 비율과 생성 시드에서 동일한 계좌 표본을 쓴다. 계좌의 Train 및 양성 건수 서명별
정수 배분으로 행 비율과 양성 비율을 맞추고, 그룹별 실제 계좌는 난수로 고른다.
Warm-up도 같은 계좌 소스에서 따라오며 원본과 변형을 한 계좌에 중복 포함하지 않는다.

V2 피처는 보낸 계좌별 시점 이력 및 수취인 동등성에만 의존한다. 각 원본/V4 계좌 이력을
새로 계산한 뒤 전체 account block 단위로 결합했다. 쉐어드 legacy 수취인 키는 원래 문자열을
복원하고, 신규 V4 수취인은 별도 이름 공간으로 둔다. 원장 계좌번호와 CSV account_id 사이 매핑이
제공되지 않아 cross-account 소유자 그래프의 의미를 인증할 수는 없다.
membership Parquet은 요청 ID와 선택 플래그를 저장하며 원본/변형과 결합해 데이터셋을 복원할 수 있다.

{table(quality,["model","requested_percent","actual_percent","mixed_train_rows","mixed_anomalies",
                "selected_accounts","train_rows","anomalies","mixed_warmup_rows"])}
""",
        "data_quality_report.md":f"""# 정합성과 시점 검증

{table(quality,["model","replay_rows","internal_holdout_rows","shared_legacy_recipient_keys",
                "new_namespaced_recipient_keys","direct_within_source_links","new_direct_account_edges",
                "lost_direct_account_edges"])}

요청/계좌 매핑 1:1, split·라벨 일치, 계좌 내 원본 순서 유지, 처리 시각 유효성,
미선택 계좌의 수취인 문자열 보존을 확인했다. 혼합 이력에서 샘플 계좌를 잘라 미래 이벤트를 제거하고
미확정 결과 상태를 변경한 경우 피처가 일치했다. DEV는 Train과 계좌 및 요청 키가 분리됐다.
원본 Validation은 연구 기준으로서 원본 계좌의 가능한 시간상 후속 관측을 포함한다.
개입/시나리오·생성 시드·원시 식별자는 모델 피처로 사용하지 않았다.
독립 Test 라벨을 읽거나 평가하지 않았다. incident는 학습 원천으로 사용하지 않았다.
""",
        "initial_training_report.md":f"""# V5 1차 학습 결과

**연구 추천 {recommendation}**. 원본 Validation AP 기준 가장 높은 혼합 후보는
**{best_key}** (AP {best.ap:.6f}, TP {best.tp:.0f}, FP {best.fp:.0f}, FN {best.fn:.0f})였다.
저장 V2는 AP {benchmark.ap:.6f}, TP {benchmark.tp:.0f}, FP {benchmark.fp:.0f}다.
최소 TP 조건에서 V5의 최저 FP 후보는 {least.model}이고 TP {least.tp:.0f},
FP {least.fp:.0f}, AP {least.ap:.6f}였다.

## 원본 Validation 탐색 운영점
{table(exploration,compare_columns)}

## 원본 Validation에서 V1 FPR 상한 적용
{table(known.loc[known.policy.eq("exploratory_fpr") & known.model.isin(["V2-saved","MIX-00",best_key,*stable])],
       ["model","tp","fp","fn","recall","fpr","p95_ms","model_bytes"])}

## 내부 시간순 임계값 적용
모형별 Train의 공통 달력 분할 전 구간으로 학습하고 이후 구간에서 목표 Recall 409/450에
해당하는 최소 TP 및 V1의 FPR 상한을 각각 맞췄다. 동일 학습 모델과 임계값을 세 검증 데이터에 고정했다.
이 내부 구간의 성능은 임계값 선정용이다. 전체 210,000건을 적합한 모델에는 각 외부 검증 세트에서
별도 탐색한 임계값을 적용했다. V2의 기존 임계값은 historical_fixed로 표시했다.

{table(calibration,["model","threshold","tp","fp","fn","recall","fpr"])}

동일한 내부 임계값 선정 절차를 적용한 MIX-00과 최상 AP 혼합 모델을 비교한다.
{table(fair,["dataset",*compare_columns,"holding"])}

MIX-00도 희소하고 분포가 다른 외부 기간에서는 내부 Recall 목표를 유지하지 못할 수 있다.
임계값을 동결한 결과의 FP 감소는 그때의 TP·Recall과 함께 해석한다.

## 두 시드 재검증 및 이체·출금
상위 두 후보는 원본 Validation AP, 동률 시 오경보, 다음으로 두 DEV AP 순으로 골랐다.
확인 실험에서는 생성·계좌 표본·모델 시드를 77로 함께 바꿨으므로 분리된 효과는 추정하지 않는다.
{table(stable_table,["model","ap","tp","fp","fixed_legacy_fp","fixed_legacy_recall","dev_202_ap","dev_411_ap"])}

{table(legacy_types,["model","request_type","rows","anomalies","tp","fp","fn","recall","fn_amount","fp_amount"])}

두 시드에서 원본 AP/FP를 보존하고, 절차가 같은 MIX-00 대비 동결 결과에서 세 검증셋의
AP와 Recall 비하락 및 FP 비증가를 채택 기준으로 적용했다. 낮은 FP가 Recall 손실을 동반한 경우
단독 개선으로 채택하지 않았다. 전체 HOLDING은 경보 건수이며 실제 결재·고객 소명 정책은 변경하지 않았다.
추가 연구의 예산은 원본 AP와 동결 성능을 함께 보존하는지 확인하는 교차 시드 분석에 우선 배정한다.
가장 높은 AP만 얻은 후보는 진단 기준으로 유지하며, 혼합 비율 확장·하이퍼파라미터 최적화의
근거로 단독 사용하지 않는다.
기존 Validation과 두 DEV 모두 연구에 재사용한 검증 데이터다. 새로운 합성 환경과 실제 금융사기
일반화, 점수의 확률 보정, 데이터/모델 시드 효과 분리는 현재 결과의 범위를 벗어난다.

## 재현 및 재개
저장소 ai-server에서 기존 Python 가상환경과 설치된 NumPy, pandas, SciPy,
scikit-learn, LightGBM, PyArrow, Matplotlib을 사용한다.

```powershell
.venv/Scripts/python.exe -X utf8 -m fds_model.training.v5 --workspace '{work}' --run-name {out.name}_repro --threads {threads}
.venv/Scripts/python.exe -X utf8 -m fds_model.training.v5 --workspace '{work}' --run-name {out.name} --threads {threads} --resume
```

입력과 학습 코드 해시가 같을 때 완성된 모델·피처·실험 체크포인트를 재사용한다.
체크포인트 JSON은 모델별 학습·평가 완료를, dataset_manifest.json은 최종 결과 파일의 해시를 기록한다.
5%·10%·20%와 제한 확인 시드까지만 실행했다. 추가 비율 및 대규모 최적화, 독립 Test,
딥러닝 재학습, DB·운영 모델 변경은 실행하지 않았다.
""",
    }
    for name,body in docs.items():
        (out/"reports"/name).write_text(body,encoding="utf-8")
    (out/"reproduction_commands.md").write_text(docs["initial_training_report.md"].split("## 재현 및 재개",1)[1],
                                                encoding="utf-8")
