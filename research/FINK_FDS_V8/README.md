# FINK FDS V8 · Phase 1 근본 원인 분석

**연구 기준은 LightGBM V2 tuned_6로 유지한다.** Train에서는 이상거래가 들어 있는 묶음에서만 첫 요청을 생략했다. Validation에서는 이 규칙이 사라졌다. 직전 7일 요청 수 8건의 양성률이 90.91%에서 0%로 바뀌었다. 정상 말단 거래 4,050건에 V2 오경보 1,260건이 모두 집중됐다.

[근본 원인과 V8-04 이후 제안](reports/root_cause_report.md) · [재현 계약](CONTRACT.md) · [상태](research_status.json)

| 단계 | 상태 | 확인한 문제 |
|---|---|---|
| [V8-01 생성 감사](reports/V8_01_generation_audit.md) | WARN | 라벨·순번·묶음 길이의 결정적 관계와 기간별 규칙 차이 |
| [V8-02 누수와 분포](reports/V8_02_data_leakage_audit.md) | WARN | 59열 시점 재계산은 PASS. 계좌와 시나리오 재사용, 분포 변화, 검증 재사용 |
| [V8-03 공통 오류와 임계값](reports/V8_03_common_error_analysis.md) | WARN | 975건 재현은 PASS. 모델 버전과 임계값에 따라 교집합이 달라짐 |

## 기준 재현 · PASS

- V2 Validation 45,000건 중 정상 44,550건, 이상 450건. 임계값 0.6927625927972455에서 TP 409, FN 41, FP 1,260, TN 43,290. Recall 90.89%, Precision 24.51%, FPR 2.83%, AP 0.291513, ROC-AUC 0.985230. 양성 배율 1.3, seed 42.
- V1은 Downloads/FINK_FDS_Training.ipynb의 lgbm100_model 학습 셀과 backup/V1/config/model_config.json을 확인했다. V1 Optuna100의 양성 배율은 1.7616715932458737이다. V2 설정과 구별한다.
- V3 EXP-08·09 저장 모델 및 DL46 저장 판정 복원. V4 최종 보고서의 원본 최고 AP 0.284349, V5 2차 NOVEL-613에서 V2 TP 22/519(4.24%), FP 286, AP 0.035562. V6는 보류 기록만 확인됨. V7 본실험 원본 15개와 계좌 분리 5개에서 TP·FP·AP 대조 통과.
- 전체 기간을 사용한 피처 계산과 Train까지만 사용한 계산에서 저장값 불일치 0건. 이 결과로 모든 연구의 누수 부재를 보증할 수 없다.
- 고객 매핑이 없어 계좌 단위로 분석했다. 기존 연구와 운영 파일은 읽기만 했다. 독립 Test 조회, 학습, 새 합성 거래 생성, DB 작업, Git 커밋 및 푸시는 수행하지 않았다.

## 산출물 색인

| 경로 | 내용 |
|---|---|
| config/inputs.json · logs/verification.json | 입력 해시·환경, 검증 요약 |
| scripts/data.py · rebuild.py · drift.py | 분할 잠금, 시점 재계산, 생성 구조와 분포 |
| scripts/scores.py · held.py · plots.py · checks.py | 기존 점수 복원, 계좌 분리, 시각화, 검증 |
| results/population.csv · blocks.csv · rules.csv | 분할·클래스·묶음별 모집단과 양성률 |
| results/rebuild.csv · duplicates.csv · support.csv | 피처 대조, 중복, 양성 관측값 일치 |
| results/drift.csv · association.csv · correlation_{train,validation}_{0,1}.csv | 분포 차이, 라벨 연관성, 집단별 피처 상관 |
| results/gap.csv · gain_pilot.csv · gain_full.csv · terminal_scores.csv · novel.csv | AP 격차, 분할 이득, 말단 분석, 신규 환경 재현 |
| results/versions.csv · upset.csv · error_rates.csv · accounts.csv | 버전, 오류 조합, 분모별 비율, 익명 계좌 순위 |
| results/thresholds.csv · pr.csv.gz · held_thresholds.csv · held_pr.csv.gz | 원본 330개·계좌 분리 25개 평가 행과 전체 PR 좌표 |

### 그래프 12개

[금액 분포](figures/amount.png) · [시간 분포](figures/hour.png) · [생성 규칙](figures/rules.png) · [7일 이력](figures/history.png) · [피처별 KS](figures/shift.png) · [시간별 FP율](figures/rate_hour.png) · [금액별 FP율](figures/rate_amount_bin.png) · [유형별 FN율](figures/rate_request_type.png) · [오류 UpSet](figures/upset.png) · [PR 곡선](figures/pr.png) · [탐지 기준별 FP](figures/matched.png) · [계좌별 집중도](figures/accounts.png)
