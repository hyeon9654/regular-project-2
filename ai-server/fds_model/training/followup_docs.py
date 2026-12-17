"""Render the follow-up dossier from measured, development-only outputs."""
import pandas as pd


def table(data, columns):
    rows = [["" if pd.isna(value) else f"{value:.6g}" if isinstance(value, float) else str(value)
             for value in row] for row in data[columns].itertuples(index=False, name=None)]
    return "\n".join(["| " + " | ".join(columns) + " |", "| " + " | ".join(["---"] * len(columns)) + " |",
                      *("| " + " | ".join(row) + " |" for row in rows)])


CHECKPOINTS = """# 공개 사전학습 체크포인트 검토

2026-12-11 기준 공식 저장소와 모델 문서를 확인했다. 실제 파일 목록이나 저장소의 배포
경로를 확인한 경우와 코드·논문만 확인한 경우를 구분했다. 이번 실행에서 가중치
다운로드·로딩, 라이선스 동의, 메모리 벤치마크와 파인튜닝은 진행하지 않았다.

## Prior Labs TabPFN

- 공식 TabPFN-3.5 모델 저장소는 safetensors 체크포인트를 공개한다. 로컬 기본 모델은
  첫 실행 때 다운로드하며 이 릴리스는 계정과 가중치 라이선스 동의가 필요하다.
  코드 Apache-2.0과 가중치 TABPFN-3.5 License v1.0을 구분한다. 상용 운영 조건은 라이선스 원문과 별도 확인한다.
- NumPy/Pandas 표형 행렬과 이진 라벨을 받는다. FINK는 현재 요청·개인화 벡터를 사용하고
  계좌키·거래키·이벤트 위치는 입력에서 제외한다. 일반 `.fit`은 문맥 제공 방식이고,
  공식 `FinetunedTabPFNClassifier`는 실제 가중치를 학습하는 별도 API다.
  구체적인 버전 지원은 체크포인트와 라이브러리 태그를 함께 고정한 뒤 확인한다.
- CPU 실행은 가능하고 GPU가 권장된다. 공개 기본 3.5의 지원 입력 규모와
  210,000행을 실제 GPU에 적재할 수 있는지는 별개다. VRAM·RAM은 문맥·쿼리·열 수·앙상블·정밀도에 따라
  달라져 FINK 전체 배치에 대한 확인된 최소값이 없다. 처음에는 시간·계좌를 보존한 작은
  Train 문맥으로 5k/10k/25k행과 추론 배치 크기별 peak RAM·VRAM을 실측한다.
  [릴리스 및 로컬 사용법](https://github.com/PriorLabs/TabPFN)
  [가중치 파일](https://huggingface.co/Prior-Labs/tabpfn_3_5/tree/main)
  [공식 가중치 파인튜닝](https://github.com/PriorLabs/TabPFN/blob/main/src/tabpfn/finetuning/finetuned_classifier.py)
  [모델별 문서](https://docs.priorlabs.ai/models)

## IBM TabFormer

- IBM 공식 저장소에서 Apache-2.0 연구 코드와 합성 카드 데이터, Tabular BERT/GPT 학습
  레시피를 확인했다. 해당 저장소·릴리스에서 일반 재사용할 수 있는 공식 금융 사전학습
  가중치는 확인하지 못했다. 데이터 LFS나 학습 뒤 생성되는 체크포인트를 공개 사전학습 가중치로 계산하지 않는다.
- 계정별 시계열의 이벤트를 다중 필드 토큰으로 표현한다. 다운스트림 이진분류에는
  별도 헤드·FINK 필드 매핑과 검증이 필요하다. 공개 체크포인트가 확인되기 전에는
  공식 가중치 파인튜닝 가능성을 검증할 수 없다. 현재 버전의 표준 GPU·RAM 최소값은
  공식 자료에서 확인하지 못했다. 구현 및 토큰화 참고 대상으로 유지한다.
  [IBM 공식 저장소](https://github.com/IBM/TabFormer) · [릴리스](https://github.com/IBM/TabFormer/releases)

## NVIDIA Transaction Foundation Model

- 공식 README는 `models/decoder-foundation-model/`에 약 56 MB Git LFS 사전학습
  체크포인트를 문서화한다. 공개 레시피와 별도로 배포된 가중치다. 노트북 03의 짧은
  데모 결과는 별도 경로이며 노트북 04–05는 배포 체크포인트를 사용한다.
- 약 29M 파라미터 decoder에서 거래 토큰 시퀀스를 처리한다. 레퍼런스는 임베딩과
  다운스트림 XGBoost를 제공한다. NeMo 사전학습 코드는 공개되어 있지만, 배포 파일을
  그대로 FINK 이진분류 가중치 파인튜닝에 사용하는 공식 end-to-end 예제와 토크나이저
  호환은 확인되지 않았다. frozen 임베딩부터 검증하고 직접 가중치 업데이트는 별도 검증한다.
- 공식 배포 예제 환경은 NVIDIA A100 80GB 또는 H100 1장, RAM 32GB, Ubuntu 22.04+,
  CUDA 12, NeMo 컨테이너다. 이는 문서의 재현 환경이다. 별도 표시가 없는 저장소 콘텐츠는
  Apache-2.0이며, 실제 LFS 파일 및 서드파티 구성요소를 내려받을 때 개별 사용 조건과 해시를 고정한다.
  [공식 README 및 체크포인트 안내](https://github.com/NVIDIA-AI-Blueprints/transaction-foundation-model/blob/main/README.md)
  [체크포인트 디렉터리](https://github.com/NVIDIA-AI-Blueprints/transaction-foundation-model/tree/main/models/decoder-foundation-model)
  [사전학습 구성](https://github.com/NVIDIA-AI-Blueprints/transaction-foundation-model/blob/main/configs/pretrain_financial_decoder.yaml)
"""

DESIGN = """# 자체 거래 Transformer 개발 계획

1. 별도 Python 3.12 환경에서 아래 준비 명세로 NumPy 배치를 생성한다. CPU 스모크 후
   승인된 CUDA 빌드의 PyTorch를 별도 환경에 설치하고 라이브러리·드라이버·시드를 기록한다.
2. 입력은 거래 유형 embedding, 연속값 projection, 상대 위치 embedding을 합친다.
   시간의 순환값과 경과 시간은 loader 출력 그대로 사용한다. Encoder의 history 토큰에는
   관측 마스크를 전달하고, 마지막에 항상 관측 가능한 현재 요청 토큰을 추가해 이진 head에 연결한다.
   과거만 제공하는 문맥의 padding에는 손실을 부여하지 않는다.
3. 자기지도 초기안은 Train 이력에서 무작위 마스킹한 과거 금액 구간·거래 유형 복원이다.
   mask 토큰은 padding/unknown과 구분한다. 금액 구간·정규화는 학습 구간에만 적합한다.
   대조안은 causal mask로 다음 요청 유형과 log 금액을 예측한다. 예측 대상 이벤트에
   파생된 시간·금액·수취인 특징을 문맥에 섞지 않는다. 사후 결과와 라벨은 자기지도 입력에서 제외한다.
4. 이진 과제는 같은 encoder 크기·분할·시드·학습 최대 스텝으로 Random Initialization
   (전체 학습), Pretrained Encoder Frozen (head만), Partial Fine-tuning (마지막 블록과 head),
   Full Fine-tuning (전체 가중치)을 비교한다. 외부 모델이 평가되지 않아도 이 네 조건을 실행할 수 있다.
5. 8/16/32/64는 별도 후보로 두고 기본 시작 길이는 16이다. 외부 Validation 이전의
   시간순 검증으로 길이와 파라미터를 선택한다. MLP와 표형 모델은 현재 요청·개인화만 쓰고,
   GRU는 마스크를 반영해 실제 길이로 처리한다. 모든 후보에 공통 평가지표를 적용한다.
6. 체크포인트에는 가중치 해시, 모델/입력 설정, 내재된 전처리, 층별 freeze 범위, GPU·RAM,
   학습 데이터 해시, 시드, 추론 시간과 파일 크기를 남긴다. 자기지도·파인튜닝 학습은 이번에 실행하지 않았다.
"""

TEST = """# 독립 Test 실행 전 잠금 절차

현재 결과는 모두 Validation이다. 이 단계의 도구는 독립 Test 라벨이나 성능을 읽지 않았다.

1. 책임자가 V1, V2, V3 및 향후 DL 후보와 거래 유형별 미탐·업무량 허용 기준을 승인한다.
   전체 임계값, 유형별 예외, 고위험 임계값, 보정 여부, 데이터 및 코드 해시, 운영점 동률 처리,
   추론 환경과 리포팅 항목을 변경 불가능한 실험 매니페스트로 고정한다.
2. 마지막 조정 및 확률 보정은 Train 내부 시계열 구간으로 분리한다. 반복 Validation
   비교에 쓰인 모델이므로 그 수치를 미관측 성능으로 해석하지 않는다.
3. 승인 후 독립 담당자가 별도 실행 환경에서 Test 요청 이력을 시점별로 구성한다.
   현재/동시/미래와 사후 결과 누수 검증, 동등성 검증을 통과한 모델에 대해 라벨 공개 전에
   예측을 봉인하고 Validation에서 이미 확정한 임계값을 적용한다.
4. 고정 임계값의 전체·유형별 AP/ROC-AUC 및 혼동행렬, 금액 합계, 업무량과 추론 성능을 1회 보고한다.
   Test 점수로 ROC 임계값·모델·보정기를 재조정하지 않는다. 탐색형 재개 시 새로운 독립 평가 자료를 확보한다.
5. 운영 전환에는 별도 승인, 온라인/오프라인 피처 동등성, 종단간 지연, 권한과 롤백 정책이 필요하다.
"""

EVALUATION = """# 공통 Validation 평가 규격

- `validation_manifest.csv`의 request_id 문자열 45,000개와 label 450개를 정답 기준으로 고정한다.
  모델은 `request_id,probability` 2열을 출력한다. ID 중복·누락·추가나 [0,1] 외 값은 거부한다.
  행 순서는 각 실행에서 달라도 되며 ID로 결합한다. 입력 텐서에서 request_id와 target을 제외한다.
- 동일 Recall은 TP 409 이상인 최저 FPR 지점이다. 동률이면 409에 더 가까운 TP를 우선한다.
  동일 FPR은 V1의 실측 1437/44550을 상한으로 최대 TP 지점을 찾는다. 점수 동률은 하나로 처리하므로
  모델이 정해진 수치에 정확히 도달하지 않으면 실측 TP/FPR을 함께 보고한다.
- 전체 및 유형별 AP, ROC-AUC, Precision, Recall, F1, Brier, TP/TN/FP/FN, 오탐·미탐 거래금액 합계를 출력한다.
  단일 클래스인 유형의 AP·ROC-AUC, 분모가 없는 비율은 공란으로 표시한다.
  금액 합계는 해당 요청의 금액이며 실손 또는 고객 영향 추정치로 해석할 수 없다.
- 유형별 임계값 탐색은 V1의 유형별 탐지 건수를 각각 맞추는 민감도 비교다.
  기준 탐지 건수가 0인 유형은 무경보를 가정했다. 고위험은 기존 비교 정책 기준선을 유지하되
  해당 유형의 저위험 임계값보다 낮아지지 않게 설정한다. HOLDING은 모든 탐지, 직원 검토는
  저위험, 자동 소명은 고위험이라는 오프라인 가정이다.
- 추론시간은 하드웨어·스레드·배치·워밍업·반복·포함 범위를 명시하고 파일 크기는 직렬화 파일 기준으로 잰다.
  공통 CLI는 실제 측정한 inference-ms와 모델 파일을 받는다. 기존 벤치마크 P50/P95/P99는
  피처 준비 이후 단일 행의 Python 호출이고 DB·네트워크를 제외한다.
- 모델 개발에는 Train에서 base 142,800건 / 내부 조정 31,500건 / 결합 18,900건 /
  보정 16,800건으로 구분한 시간순 후보 구간을 참고한다. 독립 Test 시점에는
  이 Validation용 운영점 탐색 함수를 호출하지 않는다.
  평가 CLI는 함께 발행한 manifest_sha256.json과 정답 파일의 해시 일치를 요구한다.

```powershell
.venv/Scripts/python.exe -m fds_model.training.followup_eval --reference "<후속 폴더>/validation_manifest.csv" --predictions "<예측>.csv" --output "<평가>.csv" --model-file "<모델 체크포인트>" --inference-ms <측정한 ms>
```
"""


def write_reports(root, out, summary, stats, cal, coverage, cross):
    typed, drift, ap, shared, train_accounts, val_accounts = stats
    overall = summary.loc[summary.request_type.eq("ALL")]
    match = overall.loc[overall.policy.eq("match_409")]
    cap = overall.loc[overall.policy.eq("fixed_fpr")]
    simulated = overall.loc[overall.policy.eq("type_match_v1")]
    typed_match = summary.loc[summary.policy.eq("match_409") & summary.request_type.ne("ALL")]
    benchmark = match.sort_values("p95_ms")
    bs = pd.read_csv(out / "validation_paired_bootstrap.csv")
    relevant = cross.loc[cross.request_type.eq("\uc774\uccb4") & cross.target.eq(1)]
    flow = pd.read_csv(root / "FINK_FDS_V3/results/model_comparison.csv").set_index("model")
    cal_sizes = pd.read_csv(out / "sequence_coverage.csv")
    docs = {
        "pretrained_checkpoint_review.md": CHECKPOINTS,
        "fine_tuning_development_plan.md": DESIGN,
        "final_test_protocol.md": TEST,
        "common_evaluation_spec.md": EVALUATION,
        "ml_final_candidate_report.md": f"""# 머신러닝 후보 검토

Validation 추천은 **V2 tuned_6**으로 유지한다. V3 REC-05는 동일 Recall에서 정상 경보를
최소화하는 비교 후보다. V1은 이체 이상거래 225건 모두 탐지한 유형별 비교 기준이다.
새 학습, 독립 Test 평가, 운영 배포는 진행하지 않았다.

## 같은 409건 탐지 지점
{table(match, ['model','ap','roc_auc','recall','precision','fpr','tp','tn','fp','fn','brier'])}

## V1과 동일 FPR 상한
{table(cap, ['model','fpr','tp','fp','recall'])}

## 유형별 탐지
{table(typed_match, ['model','request_type','rows','anomalies','tp','fn','fp','recall','ap','fn_amount','fp_amount'])}

V3는 전체 이체 탐지에서 V1에 미치지 못하며 V2와 비교해 이체 미탐이 늘고 출금 미탐은 줄었다.
이체 이상 점수와 금액 차이는 아래 관측치로 제한한다. 동일 Recall에서 전체 TN·FN을 집계할 때
거래 유형별 손실 비용은 반영하지 않았다.
동일 FPR 상한에서는 V2와 V3가 각각 이체 225건을 모두 탐지했다. 동일 Recall 운영점에서
이체 미탐이 늘어난 것은 이번 표본에서 선택한 전체 임계값과 유형별 점수 배치에 민감하다는 증거다.
모델이나 피처의 인과 효과는 이 비교만으로 확인할 수 없다.

{table(relevant, ['model','alert','rows','amount_median','amount_sum','score_median'])}

## 업무량 민감도
{table(match, ['model','policy','holding','staff_review','automatic_explanation'])}

{table(simulated, ['model','policy','holding','staff_review','automatic_explanation','tp','fp','fn'])}

유형별 정책은 Validation에서 탐색한 수치이며, 운영 목표·비용·임계값 승인으로 해석할 수 없다.

## 추론과 안정성
{table(benchmark, ['model','p50_ms','p95_ms','p99_ms','model_bytes'])}

P95 기준 최저는 {benchmark.iloc[0].model}이다. 하드웨어·호출 범위가 다른 운영 추론으로
일반화하려면 별도 실측이 필요하다. 공통 시드 재학습 결과가 세 최종 후보에 모두 없으므로
학습 안정성의 우승 모델은 지정하지 않는다. 아래는 같은 Validation 계좌를 짝지은
1,000회 부트스트랩의 기술적 구간이며 임계값 고정 조건이다. 모델 재학습·시드 변동과 구분한다.

{table(bs, ['candidate','reference','metric','observed_delta','p025','p975'])}

V1~V3 원본 아티팩트는 별도 디렉터리에 유지했다. 연구 디렉터리에서 재현하려면
저장소 ai-server에서 다음 명령을 실행한다. 이전 출력 경로는 새 경로로 바꾼다.

```powershell
.venv/Scripts/python.exe -X utf8 -m fds_model.training.followup --workspace "{root}" --csv "C:/Users/Public/Documents/fink_fds_full.csv" --output "{out}_repro"
```
""",
        "distribution_shift_analysis.md": f"""# 데이터 분포 변화

Train 21,000/210,000(10%), Validation 450/45,000(1%)이다. SQL의 합성 블록 설계는
Train에서 11개 블록 중 10개, Validation에서 10개 중 1개를 이상 블록으로 정하고,
이상 블록 마지막 거래를 라벨링한다. Train 이상 블록의 첫 행을 생략하고 분할별로 시나리오
번호를 회전한다. SQL의 의도와 실측 라벨 비율이 일치한다. CSV에 시나리오 ID·생성 매니페스트가
없으므로 개별 거래가 어느 블록/시나리오로 생성됐는지 확정할 수 없다.

관측 계좌는 Train {train_accounts:,}개, Validation {val_accounts:,}개,
교집합 {shared:,}개다. 계좌별 요청 수, 이상 비율, 거래금액 중앙값 분위수는
account_distribution_quantiles.csv에 있다. 기간과 표본량이 달라 원시 활동량 차이로만 해석하지 않는다.

{table(typed, ['split','request_type','target','rows','amount_median','amount_sum'])}

## 라벨 조건부 차이
{table(drift, ['feature','label','train_median','validation_median','ks'])}

KS는 두 표본 거리다. 라벨별 분포 차이는 클래스 비율 변화만으로 설명할 수 없다.
월별 발생률은 monthly_prevalence.csv에 저장했다. 거래 유형·시점 구성과 합성 규칙의
영향을 분리하려면 생성 이력이나 독립 시나리오 holdout이 필요하다.
""",
        "flow_feature_failure_analysis.md": f"""# 거래 흐름 피처 성능 급락

Optuna 결과에서 시간순 Train 내부 AP 1.0이 관측되었고, 외부 Validation에서
LightGBM {flow.loc['EXP-07_lightgbm','ap']:.6f}, XGBoost {flow.loc['EXP-08_xgboost','ap']:.6f},
CatBoost {flow.loc['EXP-09_catboost','ap']:.6f}로 떨어졌다.
통합 고정 모델 AP는 {flow.loc['EXP-05_integrated','ap']:.6f}, 흐름 그룹 제거 후
{flow.loc['EXP-06_without_flow','ap']:.6f}였다. 제거 결과는 그룹과 저하의 관련성을 보여준다.

7일 거래 건수 단일 점수의 Train AP는 {ap[0]:.6f}다. Train 클래스 비율만 Validation
1%로 재가중하면 {ap[1]:.6f}, 실제 Validation에서는 {ap[2]:.6f}다.
재가중은 금액·이력과 라벨 간 조건부 관계를 바꾸지 않으므로 두 결과의 차이를 통해
클래스 사전확률만으로 설명되지 않는 부분을 확인할 수 있다.

- 직접 누수 점검은 요청 ID·라벨을 입력에서 제외하고, 계좌 경계와 현재·동시·미래 이력 제외를
  확인했다. 이전 V3 결과에서는 확정 전 과거 거래 상태를 바꾼 23개 Validation 요청의 피처가 동일했다.
  현재 점검으로 모든 과거 연구 코드의 누수 부재를 포괄적으로 증명할 수는 없다.
- 생성 규칙 암기는 합성 SQL이 타이밍·유형·수취인과 라벨을 시나리오별로 함께 만드는 구조와
  부합하는 가설이다. 원본 CSV의 개별 시나리오 ID가 없어 직접 입증되지 않았다.
- 과적합은 내부 탐색 결과와 독립 시간 구간 Validation 간 격차로 관찰된다. 내부 시간 구간도
  같은 생성 체계를 공유할 수 있다. 외부 Validation은 후속 피처 실험에도 사용되었다.
- 조건부 분포 변화는 conditional_drift.csv로 계량했다. 클래스 비율 재가중 결과와 함께
  읽어야 하며 한 원인으로 단정할 근거는 부족하다.
""",
        "calibration_failure_analysis.md": f"""# 확률 보정 성능 저하

저장된 base / Platt / Isotonic을 다시 로드하여 동일 점수를 평가했다. 새 보정기는 적합하지 않았다.

{table(cal, ['stage','method','rows','prevalence','mean_score','unique_scores','brier','normal_mse','positive_mse','ap'])}

Train 내부 보정 구간과 외부 Validation의 발생률 차이는 평균 예측점수 및 정상 MSE와 함께
확인할 수 있다. Brier는 정상과 이상 MSE를 각 비율로 가중한 값이다. 이 자료에서 정상
거래가 99%인 Validation에서는 정상 점수의 제곱오차가 지배적이다.
Platt는 단조 변환이라 순위를 유지하더라도 점수 위치가 이동하면 Brier가 나빠질 수 있다.
Isotonic은 고유 점수 수와 AP를 함께 보면 구간 평탄화에 따른 순위 동률을 구분할 수 있다.
calibration_diagnostics.csv에 fit 범위 밖 비율도 저장했다. 관찰된 발생률·점수 차이만으로
모든 악화의 원인이 사전확률 이동이라고 확정할 수 없다.

새 보정 검토는 목표 기간을 대표하는 라벨이 확보된 별도 시간 구간에서 수행하고,
무보정과 먼저 비교한다. 보정의 기준 결정에 독립 Test를 사용하지 않는다.
""",
        "deep_learning_dataset_validation.md": f"""# 딥러닝 입력 검증 및 인수인계

V3의 이벤트 314,600개, Train/Validation 요청 255,000개를 읽었다. CSV에서는 라벨과 사후
필드를 투영에서 제외했다. 이벤트의 유형·금액·시각·분할을 원본과 대조하고, 계좌 시작,
strict history stop, 간격 및 수취인 링크의 방향과 실제 동일 수취인·계좌를 확인했다.
Query ID는 원래 생성 코드와 동일한 정렬로 복원해 모델용 피처 Parquet의 분할·라벨·개인화 값과 대조했다.
길이별 전체 개발 요청에 로더를 실행하여 관측 개수와 padding을 확인했다.

{table(cal_sizes, ['split','length','rows','no_history','full_fraction','observed_fraction','median','p90','maximum'])}

초기 기본 16은 관측 이력량과 패딩 비용을 고려한 출발점이다. 8은 짧은 문맥과 메모리 기준선,
32/64는 긴 이력이 드문 상황에서의 대조군으로 유지한다. 길이별 모델 성능은 아직 측정되지 않았다.

- 입력 경로 `{root / 'FINK_FDS_V3/data'}`와 `{out / 'development_identity.csv'}`.
  해시와 Validation ID/라벨은 manifest_sha256.json 및 validation_manifest.csv에 있다.
  매니페스트에는 원본 계좌번호·수취인 번호가 없으며 파일은 로컬 연구용이다.
- `current_continuous[B,9]`, `current_type[B]`, `history_continuous[B,L,9]`,
  `history_type[B,L]`, `observed_mask[B,L]`, `personal[B,90]`과 보조 label·ID.
  마지막 차원 이름은 `fds.deep_data.CONTINUOUS`와 `PERSONAL`을 사용한다.
  연속값은 log 금액의 Train z-score, 시간·요일 순환값, log 간격과 결측 표시,
  현재 슬라이스 내부의 동일 수취인 관계와 log 간격이다. 개인화 값은 Train 평균·표준편차를
  사용하고 결측 입력은 0과 별도 결측 표시로 변환한다. 유형 코드는 0 padding, 1 unknown,
  2부터 Train에서 관측한 유형이다. 패딩 행은 0이고 관측 마스크는 True가 유효값이다.
  Train 내부 시간순 비교 시 `fit_before`에 내부 검증 시작 시각을 지정해 이후 행을 전처리 적합에서 제외한다.
- 로더는 Python 3.12, NumPy, pandas, PyArrow를 사용한다. 공통 평가에는 scikit-learn,
  이번 연구 재현에는 기존 SciPy, LightGBM, joblib가 추가로 필요하다.
  별도 환경을 생성한 뒤 해당 환경에서 아래 예제를 실행한다. 기존 ML 환경의 패키지는 변경하지 않았다.

```python
from fds_model.deep_data import FdsDataset
d = FdsDataset(r"{root / 'FINK_FDS_V3/data'}", r"{out / 'development_identity.csv'}")
batch = d.batch(d.rows("train")[:32], length=16)
model_inputs = {{k: v for k, v in batch.items() if k not in ("request_id", "target")}}
# PyTorch Transformer key_padding_mask uses the inverse of observed_mask.
```
""",
    }
    for name, contents in docs.items():
        (out / name).write_text(contents, encoding="utf-8")
