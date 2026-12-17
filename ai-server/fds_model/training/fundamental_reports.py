"""Render evidence-backed research feasibility and source-code audit reports."""
import csv
import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
import pandas as pd

from fds_model.training.followup_docs import table


MATRIX = [
    ("transfer","request_type, amount, created_at","yes","request event; created_at must be captured before decision","current amount, calendar context","post-hoc timestamp substitution","confirm decision timestamp and timezone"),
    ("transfer","account_id","aggregation key","request source account","account history, cold start, gap and burst","identifier memorization","keys only; confirm scope and retention"),
    ("transfer","to_account_no","aggregation key","available for transfer; classify missing/nontransfer","recipient repetition and diversity","identity memorization; cross-bank coverage","pseudonymize; agree account-number normalization"),
    ("transfer","status, processed_at","history only","strictly earlier completion/rejection; require actual visibility time","historical outcome counts and completed history","current or delayed result leaks","confirm commit time, not only assigned processed_at"),
    ("transfer","request_id, request_no","identity only","request number available; row ID after persistence","alignment, retry deduplication","synthetic ordering and label leakage","exclude direct model input and define retries"),
    ("transfer","result_tx_no","no","current result after execution; prior link only","prior request-to-ledger reconciliation","current execution outcome","review identifier contract and availability timestamp"),
    ("account replica and core account","member_id, created_at, account_no","no full mapping in CSV","possible service/core lookup; live availability not checked","tenure, cross-account aggregate, bidirectional mapping","future account links and ownership changes","read-only contract, as-of owner history and access control"),
    ("core ledger","entry_type, amount, balance_after, counterparty_account_no, created_at","no","existing read APIs; predecision durable snapshot, latency unverified","inbound/outbound flow, spend-to-balance, transaction pairing","including current posting or future adjustments","map result link and timestamps through server1; no DB2 access by AI server"),
    ("device entity","member_id, device_uuid, timestamps","no","registration mapping exists; device-to-transaction binding not verified","device novelty only after observing request-time binding","current mapping applied retrospectively","confirm auth context, device history, consent and scope"),
    ("request log and audit entity","requestId, sourceIp, action, success","no","some context at ingress, audit outcome only after event","session context and historical auth changes","post-action logging, cross-service IDs and sensitive IP","verify available_at, session join and minimum logging"),
    ("incident and review tables","detection_rule, risk_level, assignee, outcomes","prohibited as direct predictors","created by detection/review process","possibly outcome provenance after independent adjudication","circular labels, staff decisions and post-treatment leakage","separate confirmed label source from FDS case creation"),
]


def plot(out,name,values,title):
    fig,ax=plt.subplots(figsize=(12,5))
    values.plot.bar(ax=ax,title=title)
    fig.tight_layout()
    fig.savefig(out/"graphs"/f"{name}.png",dpi=145)
    plt.close(fig)


def report(work,out,sep,collisions,nearest,aux,difficulty,drift):
    phase=work/"FINK_FDS_V5/phase2_20261211"
    phase2=pd.read_csv(phase/"results/new_generalization_results.csv")
    novelty=phase2.loc[phase2.model.eq("V2-saved") & phase2.policy.eq("historical_recall")].iloc[0]
    v4=pd.read_csv(work/"FINK_FDS_V4/results/model_comparison.csv")
    v4=v4.loc[v4.policy.eq("match_409") & v4.model.isin(["EXP-V4-00","EXP-V4-01-42","EXP-V4-02-42","EXP-V4-03-42"])]
    v3=pd.read_csv(work/"FINK_FDS_V3/results/model_comparison.csv").set_index("model")
    v5=pd.read_csv(work/"FINK_FDS_V5/results/model_comparison.csv")
    v5=v5.loc[v5.policy.eq("exploratory_recall") & v5.model.isin(["V2-saved","MIX-00","B-MIX-10-G42","B-MIX-10-G77","C-MIX-10-G42"])]
    phase_stability=pd.read_csv(phase/"results/feature_stability_analysis.csv")
    personal=phase_stability.loc[phase_stability.model.isin(["V2-add-recipient","V2-add-time_rarity","V2-add-flow",
            "V2-smooth-typed","V2-add-time_rarity-seed77"]) & phase_stability.dataset.ne("NOVEL-613")]
    shap=pd.read_csv(work/"FINK_FDS_V3/results/feature_importance.csv")
    shap_rec=shap.loc[shap.model.eq("REC-05_combined")].nlargest(10,"mean_abs_shap")
    cal=pd.read_csv(work/"FINK_FDS_Followup_20261211_v1/calibration_diagnostics.csv")
    cal=cal.loc[cal.stage.eq("validation")]
    best_single=sep.sort_values("ap",ascending=False).groupby("dataset",sort=False).head(5)
    exact=collisions.loc[collisions.signature.eq("V2_exact")]
    novel_conf=exact.loc[exact.dataset.eq("NOVEL-613")].iloc[0]
    segments=difficulty.loc[difficulty.dataset.ne("Train")]
    plot(out,"feature_ap",sep.pivot(index="feature",columns="dataset",values="ap"),
         "Single feature AP | direction and category rates fixed in Train")
    plot(out,"class_overlap",sep.pivot(index="feature",columns="dataset",values="binned_overlap"),
         "Class histogram overlap | Train-fixed bins and missing category")
    plot(out,"domain_conditional_ks",drift.pivot(index="feature",columns="target",values="ks"),
         "Legacy Validation vs NOVEL-613 | label-conditional KS")
    with (out/"feature_availability_matrix.csv").open("w",encoding="utf-8",newline="") as stream:
        writer=csv.writer(stream)
        writer.writerow(["source","fields","csv","point_in_time","potential","leakage","coordination"])
        writer.writerows(MATRIX)

    docs={
    "overall_research_summary.md":f"""# V1~V5 2차 연구 재검토

실제 V1 경로는 `backup/V1`이다. 별도 FINK_FDS_V1 디렉터리는 확인하지 않았다.
원본 합성 분할은 Warm-up 59,600 / Train 210,000 / Validation 45,000이며 기존 독립 Test는 잠금 유지다.

| 버전 | 피처 및 학습 | 평가 조건 | 확인된 성과와 미해결 |
| --- | --- | --- | --- |
| V1 | 17개 기존 피처, LightGBM 13트리, scale_pos_weight 1.7617 | 저장 Validation 임계값 | 복원 오차 0, 이체 미탐 0. 저장 빈도 피처의 시점 정의 불일치 |
| V2 | 17개 시점 재계산 및 10개 후보, A 그룹, 13트리, 가중치 1.3 | Validation Recall/고정 FPR 탐색 | 동일 409 TP에서 FP 감소. 이체 미탐과 후기 분포 이식 문제 |
| V3 | 계좌별 금액·시간·흐름·수취인, LightGBM/XGBoost/CatBoost, 별도 시계열 튜닝·결합·보정 | Validation 동일 TP, Train 내부 Optuna | REC-05의 FP 감소와 AP 하락. 흐름 피처 내부 AP 1.0의 외부 일반화 실패 |
| 후속 | 고정 모델 재채점, 동일 ID, 타입별·고정 FPR, 시퀀스 자료 준비 | 동일 TP 또는 V1 FPR 상한 탐색 | 운영점에 따라 이체 미탐 차이 변화. 시나리오 ID 부재 |
| V4 | 정상·이상 슬롯 각각 또는 양쪽 수정, 동일 210k 및 가중치 통제 | Legacy Validation 및 별도 DEV에서 동결 임계값 | 합성 DEV 일부 AP 상승, 원본 점수·업무량 악화 |
| V5 1차 | 계좌별 5/10/20% 혼합, 같은 V2 파라미터, 시드 재검증 | 전체 Train 외부 탐색과 내부 학습/동결을 분리 | 일부 시드 FP 감소, 동결 또는 DEV 일반화 개선 동시 달성 실패 |
| V5 2차 | 개인화·가중치·평활화 20회. 후반 Train에서 운영점 동결 | 재사용 Validation/DEV 및 신규 NOVEL-613 고정 | 수취처 피처 잠재성, 시간대 희소성 결과 비재현, 신규 환경 저성능 |

V4의 최소 409 TP 탐색 결과
{table(v4,["model","ap","tp","fp","fn"])}

V5 전체 Train 재학습의 원본 Validation 탐색 결과
{table(v5,["model","ap","tp","fp","fn"])}

저장 V2의 신규 합성 환경은 기존 연구 임계값을 동결하여 AP {novelty.ap:.6f}, TP {novelty.tp:.0f},
FP {novelty.fp:.0f}, FN {novelty.fn:.0f}였다. 이 결과의 분할 및 임계값 정책은 위 표와 다르다.
""",
    "data_generation_audit.md":"""# 생성 구조 감사

- `external-server/src/main/resources/db/init2.sql`은 분할마다 블록·기간·이상 블록 빈도를 정한다.
  Train 11개 블록 중 10개와 Validation 10개 중 1개가 이상 블록이고, 이상은 해당 블록의 마지막
  요청에 배정된다. Train 이상 블록 앞 요청 한 건을 생략한다. 시나리오 번호는 분할마다 회전한다.
  원본 분석에 포함한 CSV/Parquet에 scenario_id는 없으므로 SQL과 행 단위로 연결할 수 없다.
- 원본 정상·이상 요청은 계좌별 반복 이력과 유형·금액·수취인·기간으로 구성된다. 이상 시나리오는
  짧은 간격, 특정 시각과 금액, 신규 혹은 반복 수취인을 함께 바꾼다. 합성 라벨과 신호가 동시에
  만들어져 규칙·슬롯의 대리 변수를 학습할 가능성이 있다. SQL 자체가 결함이라는 결론은 내리지 않았다.
- `fds/synthetic_v4.py`는 정상 A, 이상 B, 결합 C에서 계좌 슬롯·라벨·표본 수와 Warm-up을 보존한다.
  정상은 계좌별 규모·선호 시각·수취인 풀을 적용하고, 이상은 가상 사건별 관측치를 바꾼다.
  상대적 요청 순서를 보존하므로 원래 이력 구조가 일부 남으며, V4 DEV는 별도 씨앗/계좌로 생성한다.
- `fds/robust_v5.py`의 NOVEL-613은 새 시점과 계좌에서 라벨과 독립적으로 활동을 생성한 뒤,
  계좌별 후보 슬롯에 이상 사건을 배정한다. 수취인 회전, 야간 활동, 거래금액 단계 변화는 일부
  관측 특성만 바꾸며 정상과 겹칠 수 있다. 현장 라벨을 재현했다는 근거는 없다.
""",
    "synthetic_label_validity_report.md":f"""# 합성 라벨의 관측 가능성

{table(exact,["dataset","rows","positive_rows","mixed_signatures","rows_in_mixed","positives_in_mixed",
              "minority_rows","mixed_row_fraction"])}

NOVEL-613에서 V2의 저장 피처가 정확히 일치하면서 양쪽 라벨이 존재하는 서명은
{novel_conf.mixed_signatures:.0f}개이며, 그런 서명에 속한 양성은 {novel_conf.positives_in_mixed:.0f}건이다.
수치와 문자열 및 결측 상태가 일치하는 저장 모델 피처 공간의 충돌이다.
모델 입력에 포함되지 않은 개인화·타임스탬프 세부·거래 시퀀스·실제 행동 의도가 같다는 뜻은 아니다.

라벨은 규칙 적중이나 incident 결과와 구분했다. 일부 합성 사건에서 정상과 유사한 관측치를 의도적으로
허용하므로 사건 정의와 관측 가능성이 다를 수 있다. 원본 scenario_id 및 생성 매니페스트가 없어
어떤 사례가 관측 불가능한 의도를 나타내는지 확정할 수 없다. 시나리오 ID와 이벤트 생성 시점·관측 가능 신호를
향후 감사용 메타데이터로 남기는 것이 필요하며, 이를 모델 입력에 넣어서는 안 된다.
""",
    "feature_overlap_analysis.md":f"""# 피처 분리 가능성과 충돌

숫자 피처의 점수 방향과 거래 유형별 점수는 Train에서 고정했다. 결측은 AP 계산에서 Train
중앙값으로 대체했고, 히스토그램 중복 및 MI 계산에서는 결측을 별도 구간으로 처리했다.
각 AP를 해당 분할의 양성 비율과 함께 읽는다. 피처별 KS 및 Wasserstein은 정상·이상 관측값의 분포 거리다.

{table(best_single,["dataset","feature","prevalence","ap","roc_auc","binned_overlap","mutual_information_nats"])}

{table(collisions,["dataset","signature","mixed_signatures","rows_in_mixed","positives_in_mixed","mixed_row_fraction"])}

조합 비교는 Train 고정 분위수 구간과 실제 혼합 라벨의 빈도이며 재학습한 분류 성능이 아니다.
양성·정상 각각 최대 2,000건을 고른 자료에서 가장 가까운 다른 행의 라벨을 확인했다.
표본 라벨 비율을 함께 공개하며, 같은 거리의 이웃은 검색 결과 순서에 영향을 받을 수 있다.

{table(nearest,["dataset","sampled","sample_prevalence","normal_opposite_neighbor","positive_opposite_neighbor","median_distance"])}

PCA는 Train으로 적합한 탐색 그림이다. 충돌과 시각적 중복은 모델의 절대 성능 한계가 아니다.
거래 유형 및 이력량별 AP·AUC는 difficulty_by_segment.csv에 있다. Train 점수는 적합 자료의
기술적 관측이며, 미래 성능이 아니다.

{table(segments,["dataset","group","bucket","rows","positives","ap","auc"])}

원본 Validation의 양성 450건은 모두 이전 이력 32건 이상 구간에 있었다.
NOVEL-613에는 이력이 없는 양성과 양성 입금이 포함되어 원본에서 검증할 수 없던 사례가 생겼다.
""",
    "personalization_effectiveness_report.md":f"""# 계좌 단위 행동 학습 확인

V3 REC-05의 원본 Validation TreeSHAP 상위 피처와 V5의 시간순 고정 평가 피처 변화다.
이는 고객 단위 분석이 아니다. 요청·계좌·수취인 ID는 직접 입력하지 않았으며 계좌 이력 집계 키다.
학습과 기존 Validation에 계좌가 반복되고 행동 패턴을 간접 대리할 가능성은 남는다.

{table(shap_rec,["feature","mean_abs_shap","native_importance"])}

{table(personal,["model","dataset","delta_ap","delta_fp","delta_fn"])}

개인화 금액·시간·수취인 신호의 활용은 확인되지만, 중요도는 인과나 고정 임계값 개선을 의미하지 않는다.
수취처 친숙도는 3개 재사용 환경에서 AP 방향이 일치했으나 신규 환경에는 해당 단독 모델을 고정하지 않았다.
시간 희소성은 시드 77과 NOVEL-613에서 원본 이점을 재현하지 못했다. 업무 결정 전에는
이력량별 표본·누락과 용량을 비교해야 한다.
""",
    "generalization_root_cause_analysis.md":f"""# 일반화 실패 원인 행렬

| 가설 | 확인된 근거 | 반대 근거 또는 한계 | 추가 검증 및 현재 해결 여지 |
| --- | --- | --- | --- |
| A 과적합 | V3 흐름 포함 Optuna 내부 AP 1.0, 외부 LightGBM AP 0.0542 | V2 등 얕은 모델도 신규 환경에서 약함 | 생성기·시나리오 홀드아웃이 필요. 모델 용량만으로 해결 근거 부족 |
| B 생성 규칙 의존 | 슬롯·거래 간격과 라벨을 동시 생성. 흐름 그룹 제거 시 일부 회복 | 원본에 사건 ID 없음. 생성 규칙 암기 비율은 미확인 | 시나리오 분리 및 라벨-관측 신호 변화 비교 가능 |
| C 조건부 분포 변화 | 라벨별 KS 차이와 금액·수취인 변화 | 분포 차이와 모델 오류 간 인과는 미확인 | 동일 시나리오 및 동일 비율의 교차 실험 필요 |
| D 클래스 비율 변화 | 원본 Train 10%, Validation 1%. 과거 7일 건수 재가중 AP 0.8333→0.3125 | 실제 Validation AP 0.1000으로 추가 차이가 남음 | 동일 조건부 분포의 재가중 분석은 가능. 보정만으로 부족 |
| E 특성 중복 | 정확/양자화 서명 충돌, 최근접 이웃의 서로 다른 라벨 | 다른 미관측 피처로 구분할 수 있고 샘플·양자화에 민감 | 새 관측 피처·시퀀스의 증분 효과 검증 가능 |
| F 관측 정보 부족 | 현재 데이터는 요청과 계좌 이력 중심, 원장 잔액·기기 세션 없음 | 미사용 정보의 예측 기여는 아직 측정하지 않음 | 원장·인증 점검의 사전 가용성과 승인 필요 |
| G 라벨 한계 | 합성 사건 의도와 실제 관측이 다를 수 있음. incident는 탐지 선택의 결과 | 실제 장부의 확인 라벨 또는 반례가 없음 | 시나리오/근거/관측 시각 메타데이터와 독립 확인이 필요 |
| H 임계값 이식 | NOVEL-613 V2 Recall {novelty.recall:.2%}. V5 시드에서 FP 증가 | AP도 낮아져 임계값만의 문제가 아님 | 범위·부하를 별도로 검증하고 실제 비용·라벨 확보 후 기준 설정 |

{table(drift.nlargest(12,"ks"),["feature","target","legacy_median","novel_median","ks"])}

과거 저장 확률 보정의 외부 Validation 제곱오차
{table(cal,["method","prevalence","brier","normal_mse","positive_mse"])}

현재 확인 가능한 설명은 분포·관측 신호·운영점의 복합 변화다. 가설마다 인과 또는 기여도를 확정하지 않았다.
""",
    "unsupervised_learning_review.md":f"""# 비지도 및 기존 룰의 보완 가치

V3의 저장 Isolation Forest와 repo의 오프라인 SQL 대응 룰을 동일한 Legacy Validation 요청에 적용했다.
Isolation Forest는 당시 전체 Train core에 적합됐고, 정상 전용 학습은 실행되지 않았다.
룰 점수는 당시 재계산한 입력 기반의 오프라인 근사이며 실제 운영 룰 로그가 아니다.
두 정책은 Validation 탐색이다. Rule 점수 동률로 정확한 409건이 불가능할 수 있다.

{table(aux,["model","policy","ap","tp","fp","fn","unique_detection_vs_v2","unique_fp_vs_v2","shared_fn_vs_v2","shared_fp_vs_v2"])}

V2 기준에서 놓친 양성을 추가로 찾는 건수와 신규 오경보를 함께 기록했다.
보완 건수의 기준은 V2 409 TP 점이다. V2 자체를 V1 FPR 상한으로 탐색하면 이 Validation에서는
450건을 모두 찾았으므로, 보완 건수는 동일 FPR에서 새 이점이 있다는 뜻이 아니다.
정상 전용 Isolation Forest/Autoencoder는 라벨이 약한 구간의 후보 점수로 검토할 수 있다.
확정 정상의 오염, 계좌·기간 간 정상 변화, 기존 모델 대비 신규 오경보를 별도로 검증해야 한다.
이번 감사에서 비지도 및 Autoencoder를 새로 학습하지 않았다.
""",
    "existing_db_information_audit.md":"""# 서비스 정보와 시점 가용성 감사

`external-server/src/main/resources/db/init2.sql`의 transfer 및 incident와
`external/transfer/TransferEntity.java`, TransferController, TransferRepository, TransferExecution,
`internal-server/LEDGER-API.md`, `internal/ledger/LedgerController.java`를 읽었다.

- **transfer 단독.** 요청 유형·금액·요청시각, 송신 계좌와 이체 수취처, 과거 확정 상태로
  장기 빈도·반복/신규 수취인·거절·입금  후 이체를 계산할 수 있다. 기존 인덱스는 account_id와
  created_at/processed_at에 있다. 조회 범위와 실제 결과 가용 시각을 서비스에서 검증해야 한다.
- **계좌·원장 연계.** DB1 계좌 사본 및 DB2 계좌에서 member_id와 계좌 개설 정보를 확인했다.
  송신·수취 원장에는 방향·금액·잔액·상대방·시각이 있다. 서버1의 거래 API에는 잔액과
  내역 라우트가 있으며, 서버2 내부 API와 연결되지만 AI Server에 업무 DB 직접 권한은 없다.
  계좌 ID와 계좌번호의 as-of 매핑, 잔액 스냅샷의 커밋 시점, 요청-원장 연결을 팀과 합의해야 한다.
- **기기·로그.** DeviceEntity의 앱 UUID 및 회원 연결은 등록 상태다. 요청별 기기 귀속,
  변경 이력, 동의와 보관 범위는 확인이 필요하다. AuditLogEntity의 행위 성공과
  오류 코드는 현재 거래에 대해 사후 값이다. request_log·인증 컨텍스트의 고정 join 키와
  접근 시점이 승인되면 과거 세션 요약의 가치를 검증할 수 있다.
- **incident·설명·검토.** 사후 탐지와 운영 플로우를 기록한다. 모델의 정답은 독립 확정
  증거 및 라벨 가용일을 별도로 확정해야 하며 처리 상태나 incident 존재를 현재 입력으로 쓰지 않는다.

운영 DB나 개인정보를 조회하거나 테이블을 실제 결합하지 않았다. 예상 기여도와 시점 제약은
feature_availability_matrix.csv에 표시했다. 팀과 이벤트 시각·결과 가용 시각, 소유권 및
기기 연결 이력, 원장 접근 계약, 개인정보 최소화, 확정 라벨 및 시나리오 보존을 협의해야 한다.
""",
    "model_learning_feasibility_report.md":"""# 모델 학습 가능성

| 방법 | 학습 가능한 정보 | 현재의 검증 우선순위 및 한계 |
| --- | --- | --- |
| LightGBM | 표형 요약의 비선형 조합 | 저장 V2를 기준 유지. 같은 입력의 추가 튜닝보다 시나리오 점검이 우선 |
| XGBoost, CatBoost | 다른 트리 구조와 인코딩 편향 | V3 저장 비교에서 새 환경 장점이 확인되지 않았다. 달라진 데이터 가설이 생길 때 비교 |
| MLP, FT-Transformer | 표형 변수 상호작용 | 현재 입력에 없는 증거를 생성할 수 없다. 동일량·동일 split에 1회 기본선부터 |
| Isolation Forest | 명시 라벨 대신 밀도·희소 패턴 | 현재 저장 실험의 운영점을 기준. 정상 전용 및 오염 민감도는 이후 연구 가능 |
| Autoencoder, Denoising Autoencoder | 기존 정상 행동 재구성과 노이즈 강건 표현 | 희귀 정상과 사기를 구분하지 못할 수 있다. 정상 확인과 전이 검증 필요 |
| GRU, LSTM, Sequence Transformer | 요약에서 소실된 순서·간격·이벤트 조합 | 계좌별 시점 가용 이력에서 추가 정보 검증. 얕은 순서 대조와 동일 정책 사용 |
| 자기지도와 파인튜닝 | 라벨 없는 과거 이벤트 표현 | 관측 신호가 있고 분포가 유지될 때 활용. 생성 라벨의 동치 충돌이나 누락된 행위를 복원할 근거는 없음 |

신규 분류·이상탐지 모델 적합은 0회다. PCA/표준화와 이웃 검색은 표현 중복 진단이다.
AP·오탐·미탐 동시 개선 근거가 부족하므로 추가 대규모 Optuna와 V6 정책 변경은 보류한다.
""",
    "deep_learning_research_direction.md":"""# 딥러닝 및 자기지도 연구 방향

V3의 공통 로더와 Train/Validation 시퀀스, 별도 NOVEL-613을 사용하되 독립 Test는 잠근다.
현재와 과거를 분리하고 동일시각, 최종 상태, 처리 결과, 원시 ID, 사후 incident를 입력에서 제외한다.
길이와 사전학습 통계는 Train에서만 선정한다.

1. LightGBM 요약 기준과 같은 피처의 MLP/FT-Transformer 기준선을 구분한다.
2. 최근 순서·상대시간·요청 유형·금액·수취 관계를 담은 GRU 또는 작은 Transformer를 사용한다.
   순서를 섞은 대조와 정순 모델의 차이로 새 정보 기여를 시험한다. V3의 고정 시퀀스 분할을 보존한다.
3. Masked Transaction Modeling은 과거 필드 복원으로 시작한다. 무작위·사전학습 동결·부분·전체 적합의
   4조건을 같은 이진 헤드와 분할로 비교한다. 사전학습에 Legacy Validation/NOVEL/Test를 사용하지 않는다.
4. 생성기와 시나리오 단위 holdout, 동일 FPR·고정 cutoff, 원본과 신규의 FP/FN 비용을 함께 보고한다.
   재구성 손실을 사기 확률로 변환하여 사용하지 않는다.

순서·맥락에서 새 정보를 찾는 연구 가치는 있다. 일반화에 유효한 신호와 확정 라벨이 확보되어야
사전학습의 이득과 생성 규칙 암기를 구별할 수 있다. 기존 Colab 및 모델 환경은 바꾸지 않았다.
""",
    "final_audit_report.md":f"""# FINK FDS 근본 원인 감사 결론

**V2 tuned_6을 현재 연구 기준으로 보존하고, V6 비용 민감형 연구와 모델 교체는 보류한다.**
원본 환경은 현재 요청·계좌 이력으로 일부 분리가 가능하다. 신규 합성 환경에서 저장 V2는
양성 {novelty.tp+novelty.fn:.0f}건 중 {novelty.tp:.0f}건을 탐지했고 AP {novelty.ap:.6f},
Recall {novelty.recall:.2%}를 기록했다. 업무 수준의 일반화를 확인한 상태는 아니다.

- 확인된 사실은 분할별 양성 비율·조건부 분포가 다르고, 같은 피처 또는 동결 임계값에서 오류가 달라진다는 점이다.
  원본과 신규 환경의 거래 유형·이력 난이도, 고정 폭 구간 중복과 실제 충돌을 별도로 계산했다.
- 과거 흐름 피처의 AP 급락과 SQL의 슬롯 구조는 생성 규칙 의존과 양립한다. 실제 기여도는 확인 불가다.
  수취처·상대 금액·시간 프로파일은 일부 조건에서 유효했으며 계좌 ID 자체를 입력하지 않았다.
- 신규 환경에서 야간 플래그 단독 순위가 저장 V2보다 높았다. 신규 생성기에는 야간 활동 사건이
  포함되어 있으므로 이 결과를 야간 규칙의 독립 일반화 근거로 쓰기 어렵다.
- 정상 중심 점수는 보조 후보로 시험할 가치가 있으나, 관측된 동일 요청 보완 건수·오경보를 근거로 검토한다.
  시퀀스와 자기지도는 요약에서 소실된 순서 정보가 있는지 평가하는 데 가치를 둔다.
- 기존 transfer 이력을 개선하고, 필요할 경우 원장 스냅샷·요청 전 인증/기기 및 계좌 연결을 팀과 검토한다.
  반드시 시점 계약과 독립 확인 라벨을 우선한다. 사후 incident·직원 조치를 현재 예측에 쓰지 않는다.
- 다음 결정의 전제는 시나리오별 라벨 근거와 데이터 계보, 정책 전에 볼 수 있는 정보 및 비용 자료의 확보다.
  신규 분류·비지도 모델 학습과 대규모 최적화는 이번에 실행하지 않았다.

ID가 잠긴 기존 Train·Validation과 NOVEL-613만 사용했다. 독립 Test, DB 변경 및 운영 배포 작업은 실행하지 않았다.
""",
    "reproduction_commands.md":f"""# 재현 및 재개

저장소 ai-server의 기존 Python 가상환경을 사용한다. pandas, PyArrow, NumPy, SciPy,
scikit-learn, LightGBM, joblib, Matplotlib가 필요하다. DB 또는 네트워크 접속은 필요 없다.

```powershell
.venv/Scripts/python.exe -X utf8 -m fds_model.training.fundamental_audit --workspace '{work}' --output '{out}_repro'
.venv/Scripts/python.exe -X utf8 -m fds_model.training.fundamental_audit --workspace '{work}' --output '{out}' --resume
```

입력과 분석 소스 SHA-256 확인 후 통계 CSV가 완료돼 있으면 보고서 출력 단계부터 재개한다.
""",
    }
    for name,body in docs.items():
        (out/name).write_text(body,encoding="utf-8")
