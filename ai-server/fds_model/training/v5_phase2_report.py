"""Reports for V5 phase 2, based only on predictions produced by the runner."""
from pathlib import Path
import json

import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
import numpy as np
import pandas as pd

from fds_model.training.followup_docs import table


def graph(root,name,values,title):
    fig,ax=plt.subplots(figsize=(11,5))
    values.plot.bar(ax=ax,title=title)
    fig.tight_layout()
    fig.savefig(root/"graphs"/f"{name}.png",dpi=135,bbox_inches="tight")
    plt.close(fig)


def cluster_deltas(labels, accounts, baseline_alert, candidate_alert, samples=1000):
    y=np.asarray(labels)==1
    delta=np.asarray(candidate_alert,dtype=int)-np.asarray(baseline_alert,dtype=int)
    grouped=pd.DataFrame({"account":np.asarray(accounts),"FP":delta*(~y),"FN":-delta*y}).groupby("account").sum()
    if not len(grouped):
        raise ValueError("No account clusters")
    actual=grouped.to_numpy()
    rng=np.random.default_rng(613)
    draws=np.stack([actual[rng.integers(0,len(actual),len(actual))].sum(axis=0) for _ in range(samples)])
    return pd.DataFrame({"metric":["FP","FN"],"delta":actual.sum(axis=0),
                         "p025":np.quantile(draws,.025,axis=0),"p975":np.quantile(draws,.975,axis=0)})


def report(root,work,rows,typed,cold,history,scenario,scores,novel,events,chosen,best,threads):
    legacy="legacy_validation"
    novel_name="NOVEL-613"
    fixed=rows.loc[rows.policy.str.startswith(("internal_fixed","historical"))].copy()
    final=rows.loc[rows.dataset.eq(legacy) & rows.policy.isin(
                   ["exploratory_recall","exploratory_fpr","internal_fixed_recall","internal_fixed_fpr"])].copy()
    archived=pd.read_csv(work/"FINK_FDS_V5/results/model_comparison.csv")
    archived=archived.loc[archived.policy.isin(["exploratory_recall","exploratory_fpr"]) &
                          archived.model.isin(["V2-saved","MIX-00","B-MIX-10-G42","B-MIX-10-G77","C-MIX-10-G42"])]
    final=pd.concat([final.assign(fit_scope=np.where(final.model.isin(["V2-saved","V3-REC05"]),
        "archived_full","internal_early")),archived.assign(fit_scope="phase1_full")],ignore_index=True)
    selected_policy=fixed.loc[fixed.policy.eq("internal_fixed_recall")].copy()
    ref=selected_policy.loc[selected_policy.model.eq("MIX-00"),["dataset","ap","fp","fn","recall"]]
    compare=selected_policy.merge(ref,on="dataset",suffixes=("","_control"),validate="many_to_one")
    for k in ("ap","fp","fn","recall"):
        compare[f"delta_{k}"]=compare[k]-compare[f"{k}_control"]
    stability=compare.loc[compare.model.str.startswith(("V2-","B10-"))].copy()
    b_control=selected_policy.loc[selected_policy.model.eq("B-MIX-10-G42")].set_index("dataset")
    for metric in ("ap","fp","fn","recall"):
        is_b=stability.model.str.startswith("B10-")
        stability.loc[is_b,f"delta_{metric}"]=stability.loc[is_b,metric]-stability.loc[is_b,"dataset"].map(b_control[metric])
    stability["control"]=np.where(stability.model.str.startswith("B10-"),"B-MIX-10-G42","MIX-00")

    # Fixed-model and fixed-threshold paired comparison using the same held-out requests.
    frozen=json.loads((root/"checkpoints/novel_freeze.json").read_text(encoding="utf-8"))
    legacy_rows=pd.read_csv(work/"FINK_FDS_Followup_20261211_v1/validation_manifest.csv",
                            dtype={"request_id":"string"}).set_index("request_id")
    accounts=pd.read_parquet(work/"backup/V1/data/fds_prepared.parquet",columns=["request_id","account_id"],
                             filters=[("split","=","validation")]).astype("string").set_index("request_id")
    transitions=[]
    boot=[]
    for data_name,data,keys in ((legacy,legacy_rows,accounts.loc[legacy_rows.index,"account_id"]),
                                (novel_name,novel,events.loc[novel.index,"account_id"])):
        baseline_score=scores[("MIX-00",data_name)]
        base=baseline_score>=frozen["models"]["MIX-00"]["thresholds"][0]
        for name in dict.fromkeys([best,best+"-seed77","B10-smooth-typed","B-MIX-10-G42","C-MIX-10-G42"]):
            candidate=scores[(name,data_name)]>=frozen["models"][name]["thresholds"][0]
            boot.append(cluster_deltas(data.target,keys,base,candidate).assign(model=name,dataset=data_name))
            grouped=data.assign(change=np.select([base & ~candidate,~base & candidate],["cleared","new"],default="same")).groupby(
                ["target","request_type","change"],observed=True).amount.agg(rows="size",amount_sum="sum").reset_index()
            transitions.append(grouped.assign(model=name,dataset=data_name))
    bootstrap=pd.concat(boot,ignore_index=True)
    novel_table=fixed.loc[fixed.dataset.eq(novel_name)]
    weight_names=["MIX-00","B-MIX-10-G42"]
    weights=rows.loc[rows.model.str.contains("-weight-") | rows.model.isin(weight_names)]
    ablation=rows.loc[rows.model.str.startswith("V2-") & rows.model.ne("V2-saved") | rows.model.str.startswith("B10-")]
    seeds=rows.loc[rows.model.isin([best,best+"-seed77","B-MIX-10-G42","B-MIX-10-G77"])]
    outputs={"feature_stability_analysis":stability,"feature_ablation_results":ablation,
             "class_weight_comparison":weights,"transaction_type_comparison":typed,
             "fixed_threshold_evaluation":fixed,"new_generalization_results":novel_table,
             "seed_stability_results":seeds,"final_model_comparison":final,"experiment_history":history,
             "history_bucket_metrics":cold,"paired_bootstrap":bootstrap,"error_transitions":pd.concat(transitions),
             "novel_scenario_metrics":scenario,"all_metrics":rows}
    for name,frame in outputs.items():
        frame.to_csv(root/"results"/f"{name}.csv",index=False)
    cohort_order=["legacy_validation","DEV-202","DEV-411","NOVEL-613"]
    graph(root,"personal_ap_by_cohort",stability.pivot(index="model",columns="dataset",values="delta_ap"),
          "V5 phase 2 | AP change vs same training cohort control")
    graph(root,"novel_frozen_points",novel_table.loc[novel_table.policy.str.endswith("_recall")].set_index("model")[
          ["recall","fpr","precision"]],"NOVEL-613 | frozen recall-oriented policies")
    err=typed.loc[typed.dataset.eq(novel_name) & typed.policy.str.endswith("_recall") &
        typed.model.isin(["MIX-00",best,best+"-seed77","B-MIX-10-G42","C-MIX-10-G42"])].copy()
    err["request_type"]=err.request_type.replace({"\uc785\uae08":"Deposit","\ucd9c\uae08":"Withdrawal","\uc774\uccb4":"Transfer"})
    graph(root,"novel_type_false_negatives",err.pivot(index="model",columns="request_type",values="fn"),
          "NOVEL-613 | FN by transaction type at frozen thresholds")
    hist=history.loc[history.source.eq("phase2 training")]
    cnt=int(len(hist))
    span=json.loads((root/"checkpoints/novel_integrity.json").read_text(encoding="utf-8"))
    novel_recall=novel_table.loc[novel_table.policy.str.endswith("_recall")]
    focus=selected_policy.loc[selected_policy.model.isin(["MIX-00","V2-smooth-global","V2-smooth-typed",
        "B-MIX-10-G42","B10-native","B10-smooth-typed",best,best+"-seed77"])]
    slices=cold.loc[cold.model.isin(["MIX-00","V2-smooth-global","V2-smooth-typed",best,"B10-smooth-typed"]) &
                    cold.policy.eq("internal_fixed_recall")]
    available=(stability.loc[stability.dataset.ne(novel_name)].groupby("model")
               .agg(observed_cohorts=("dataset","nunique"),ap_increases=("delta_ap",lambda x:int(x.gt(0).sum())),
                    min_delta_ap=("delta_ap","min"),max_delta_ap=("delta_ap","max")).reset_index())
    all_better=available.loc[available.ap_increases.eq(3),"model"].tolist()
    changed=novel_recall.loc[novel_recall.model.eq(best)].iloc[0]
    base=novel_recall.loc[novel_recall.model.eq("MIX-00")].iloc[0]
    historically=novel_recall.loc[novel_recall.model.eq("V2-saved")].iloc[0]
    phase1_calibration=pd.read_csv(work/"FINK_FDS_Followup_20261211_v1/calibration_diagnostics.csv")
    phase1_calibration=phase1_calibration.loc[phase1_calibration.stage.eq("validation")]
    limitations="""NOVEL-613은 V4 재시드가 아니다. 별도 생성기로 새 기간·계좌를 만들고 라벨과
무관한 희소/주기 활동에 수취인 회전, 야간 거래, 금액 단계 변화를 섞었다. 신규 환경의 점수는
모델·학습 범위·임계값·해시를 기록한 뒤 한 번 평가했다. 재생성한 시뮬레이션의 AP는
실제 사기 확률이나 독립 운영 성능을 의미하지 않는다. 시나리오의 각 관측값은 정상과 중첩될 수 있다."""
    docs={
      "personalized_feature_reliability.md":f"""# 개인화 피처의 안정성
그룹별 단독 추가, 비흐름 그룹 통합, 상대금액 제거, 흐름 단독 대조를 실행했다.
원본 계좌와 B 10% 계좌의 입력·라벨은 따로 유지하고 계좌 단위로 집계했다.
거래빈도·간격 추가에서는 V2에 이미 있는 10분 건수와 24시간 건수의 중복을 제거했다.
전체·유형별 prior는 내부 기준 시각보다 앞선 적합 데이터에서만 산정했다.
3개월 동일 유형 완료 수와 금액 평균에 강도 8을 사용해 전역 또는 유형별 금액 중앙값 쪽으로 평활화했다.
시간대 빈도는 시작 이전 64개 이하 관측과 Train 사전분포를 결합했다.
평활화의 강도는 실험 고정값이며 새로운 Validation 최적화 파라미터가 아니다.

{table(available,["model","observed_cohorts","ap_increases","min_delta_ap","max_delta_ap"])}

세 재사용 검증셋 모두에서 AP가 높았던 조건은 {', '.join(all_better) if all_better else '없음'}이다.
AP 개선과 고정 임계값의 FP·FN 비증가는 별도 조건이다. 신규 시나리오에는 동결한 일부 조건만 적용했다.
{table(focus,["model","dataset","ap","recall","fpr","tp","fp","fn"])}
""",
      "cold_start_analysis.md":f"""# 이력량 및 냉시작 분석
현재 요청 전에 같은 계좌에서 관측한 건수를 0 / 1–4 / 5–15 / 16–31 / 32+로 구분했다.
원본 Validation과 DEV의 이력량 구성을 신규 환경에서의 낮은 이력량 집단과 구별한다.
입금처럼 양성이 없는 거래 유형의 Recall, AP와 ROC-AUC는 공란이다.
표본이 작은 구간의 재현율이 높거나 낮아도 일반화 근거로 단독 사용하지 않는다.

{table(slices.loc[slices.dataset.isin([legacy,novel_name])],
 ["model","dataset","history","rows","anomalies","recall","fp","fn"])}
""",
      "error_analysis.md":f"""# 거래 유형별 오류와 계좌 단위 신뢰구간
미탐 거래금액은 해당 요청 금액의 총합이다. 실제 피해 규모는 관측하지 않았다.
원본 Validation에는 최소 409 TP, V1 FPR 상한, 내부 고정 임계값을 모두 저장했다.
V1 FPR 상한의 모델별 지점은 탐색이며 신규 환경에서는 고정 임계값만 적용했다.

{table(typed.loc[typed.dataset.eq(legacy) & typed.model.isin(["V2-saved","MIX-00",best]) &
 typed.policy.isin(["exploratory_recall","exploratory_fpr","internal_fixed_recall"])],
 ["model","policy","request_type","tp","fp","fn","recall","precision","fn_amount"])}

{table(bootstrap,["dataset","model","metric","delta","p025","p975"])}

1,000회 동일 계좌 짝지은 부트스트랩으로 관측 모델·임계값을 고정한 FP·FN 건수 차이를 계산했다.
계좌 내 상관은 유지되며, 생성기 또는 모델 재학습 변동을 포함하는 신뢰구간은 아니다.
""",
      "final_model_report.md":f"""# FINK V5 2차 연구 보고서

**연구 추천은 V2 tuned_6 유지**다. {cnt}회 새 학습을 실행했고 V2·V3 저장 모델 및
V5 1차 내부 모델 4개를 재사용했다. 개발 자료 중 원본 Validation AP를 기준으로
원본 계좌 개인화 실험의 재검증 후보를 {best}로 선택했다.
이 기준은 신규 평가 이후 변경하지 않았고 비용 기반 종합 점수를 사용하지 않았다.

## 임계값과 비교 범위
V2 저장 모델은 전체 Train으로 적합했다. V3도 저장 모델의 기존 Validation 운영점을 적용했다.
MIX-00 및 B/C 고정 모델과 새 실험은 공통 내부 조정 기준 시각 전 거래로 학습하고
그 뒤 Train 구간에서 임계값을 정했다. 고정 평가는 같은 모델 파일을 사용했고 전체 Train
재적합 모형으로 임계값을 이식하지 않았다. 1차 전체 Train의 탐색 결과를 별도 fit_scope로 보존했다.
기존 Validation·DEV-202·DEV-411은 재사용 검증 자료다.

## 신규 합성 검증
{limitations}

총 이벤트 {span['rows']:,}개, 계좌 {span['account_count']:,}개, 평가 요청 {span['validation_rows']:,}개,
양성 {span['positives']:,}개. 미래 삭제·가용 시점 샘플 재계산 {span['replay_rows']}건을 확인했다.

{table(novel_recall,["model","policy","ap","roc_auc","recall","precision","fpr","tp","tn","fp","fn","fn_amount",
                    "holding","holding_rate","p95_ms","model_bytes"])}

{best}의 신규 AP는 {changed.ap:.6f}, FP/FN은 {changed.fp:.0f}/{changed.fn:.0f}이다.
같은 시간순 절차 MIX-00은 AP {base.ap:.6f}, FP/FN {base.fp:.0f}/{base.fn:.0f}이다.
저장 V2를 기존 Validation에서 선정한 임계값으로 평가하면 AP {historically.ap:.6f},
FP/FN {historically.fp:.0f}/{historically.fn:.0f}이다. V2 저장 모델과 내부 모델은 학습 범위가 다르다.

## 불균형 대응과 후속 범위
가중치 없음 · Balanced · scale_pos_weight 2.0을 같은 원본 또는 B10 자료 안에서 비교했다.
V2의 1.3 기준과 각 후보의 FP·FN, AP, 고정 지점은 class_weight_comparison.csv에 있다.
앞선 보정 실패는 내부 구간과 외부 Validation 발생률 및 라벨 조건부 점수의 차이가 함께 관찰된 결과다.
저장 실험에서 Validation Brier는 다음과 같다.

{table(phase1_calibration,["method","prevalence","brier","normal_mse","positive_mse"])}

이번 모델 점수는 실사기 확률로 해석하지 않는다. 새 비율이나 Optuna 탐색을 넓히기보다
V6에서 이체·출금 미탐의 상대 비용, 허용 가능한 직원 검토량, 고정 임계값을 정하는 절차를 설계할 수 있다.
실제 비용·피해·확정 라벨이 없어 비용 최적 운영점 및 배포 준비를 확정할 수 없다.
독립 Test 평가, 운영 임계값·DB·기존 Colab 변경, 배포는 수행하지 않았다.
""",
      "reproduction_commands.md":f"""# V5 2차 재현과 체크포인트
저장소 ai-server에서 기존 Python 가상환경을 사용한다. NumPy, pandas, PyArrow,
scikit-learn, LightGBM, joblib, matplotlib를 사용했고 패키지를 추가 설치하지 않았다.

```powershell
.venv/Scripts/python.exe -X utf8 -m unittest discover -s tests
.venv/Scripts/python.exe -X utf8 -m fds_model.training.v5_phase2 --workspace '{work}' --run-name {root.name}_repro --threads {threads}
.venv/Scripts/python.exe -X utf8 -m fds_model.training.v5_phase2 --workspace '{work}' --run-name {root.name} --threads {threads} --resume
```

--resume은 같은 코드·입력 설정의 피처·적합 체크포인트를 다시 사용한다.
신규 평가의 모델·임계값은 checkpoints/novel_freeze.json과 모델 파일의 SHA-256으로 확인한다.
""",
    }
    for name,body in docs.items():
        (root/"reports"/name).write_text(body,encoding="utf-8")
