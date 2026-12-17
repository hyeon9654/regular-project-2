# 재현 계약

저장소 루트의 PowerShell에서 다음을 실행한다. 기존 가상환경과 로컬 백업이 필요하다. 새 학습, SQL 실행, 외부 다운로드는 없다. 결과는 이 폴더에만 다시 쓴다. Python -B로 기존 모듈의 캐시 쓰기를 방지하며 검증문을 비활성화하는 -O 옵션은 사용하지 않는다.

```powershell
$p = 'ai-server/.venv/Scripts/python.exe'
foreach ($step in 'rebuild','drift','scores','held','plots','checks') {
    & $p -B -X utf8 -u "research/FINK_FDS_V8/scripts/$step.py"
    if ($LASTEXITCODE -ne 0) { throw $step }
}
```

## 입력 계보

- 홈 FINK_FDS_Research 아래 backup/V1/data/fds_prepared.parquet는 warmup·train·validation 조건으로만 읽는다. 필터 후의 데이터 해시를 기록했다. V3 personal_features와 V5 NOVEL-613은 기존 감사 해시가 잠긴 개발용 파일이다. 독립 Test 입력이나 DB를 사용하지 않는다.
- V2 config/model_config.json, models/tuned_6.txt 및 training/run.py의 6번 후보를 확인했다. 20열, scale_pos_weight 1.3, class_weight 없음, 별도 표본 가중치 없음, seed 42다. V1 결과와 V3 실험표, V4 생성 감사 및 최종 보고서, V5 2차 결과·학습 코드, 근본 감사와 HANDOFF.md, V7 scripts에 해당하는 study.py·common.py·finalists.py·errors.py와 결과를 대조했다. V6는 보류 기록만 확인했다. V1 원 학습 노트북 전체나 V6 완료본을 검증했다고 간주하지 않는다.
- V3 model_comparison 및 experiment_history, EXP-08/09의 로컬 joblib, 홈 Downloads의 FINK_FT_V1_DL46_Backup_20261211_233952.zip을 사용했다. 신뢰된 기존 모델만 로드한다. 관련 파일 경로·SHA-256·패키지는 config/inputs.json에 있다. 계좌 분리 분석은 기존 Followup의 manifest_sha256.json과 event_position·시각을 대조했다.
- Train 내부 검증은 V7과 같은 시간순 168,000번째 이후 구간(0부터 인덱스 168000, 2026-08-13 10시 03분 30.645483 이상)이다. 전체 재학습본과 파일럿은 별도 파일이다. _613은 계좌 위치 account_start mod 5 = 0인 기존 검증 부분집합 전용이다. ML01_refit은 저장 V2와 점수가 동일한 기존 재현본으로 중복 집계하지 않았다.

## 검사와 해석

- 저장된 확률이 없으면 기존 모델의 predict 또는 predict_proba로 복구한다. 기존 8개는 각자 역사적 임계값, V7은 V2의 0.6927625927972455를 fixed로 사용한다. 모든 동점은 ≥ 판정한다. R90과 R409는 최소 Recall 0.90과 409/450, FP1260은 FPR ≤ 1260/44550이다. best_F1은 관측 임계값 중 F1 최대이고 동점이면 낮은 쪽을 쓴다. AP는 sklearn average_precision_score, ROC-AUC는 roc_auc_score다. PR 곡선 마지막 점은 대응 임계값이 없다. 독립 검증이나 실제 비용 최적화를 뜻하지 않는다.
- target 0의 errors는 FP, 1은 FN이다. rr은 같은 대상의 전체 오류율 대비 배수이며 수취처 조건은 이체에 한정한다. 같은 수취처 건수는 V2의 완료 이력 기준이다. upset 마스크 순서는 V2, X3, C3, mlp, ft다. 1은 오판이다. 마스크는 문자열로 읽는다. accounts는 모델·라벨별 내림차순 순위이며 실제 계좌 키는 저장하지 않는다.
- KS·Wasserstein·SMD는 관측값만 사용한다. SMD는 검증 평균에서 학습 평균을 뺀 뒤 두 표본분산 평균의 제곱근으로 나눈다. 빈 분모는 결측이다. PSI는 Train 10분위 경계(고유값 20개 이하는 고유값 경계)와 별도 결측 칸에서 Σ(f−g) ln((f+10⁻⁶)/(g+10⁻⁶))이다. f,g는 각 클래스 내 Train, Validation 비중이다. MI는 같은 구간의 자연로그 단위다. correlation 파일은 클래스별 Pearson 상관이다. request_type은 입금·출금·이체 순 코드라 거리와 상관의 크기에는 임의성이 있다. 시간도 선형 거리의 자정 경계에 주의한다.
- V2·V3 피처 대조는 결측끼리 동일, 상대오차 1e-7 및 절대오차 1e-8이다. 동일 키는 pandas 64비트 해시 교차로 확인했다. 유사 거래는 날짜를 제외하되 구간 경계 양쪽의 가까운 값은 다르게 셀 수 있다.
- PASS는 해당 대조 통과, WARN은 분석 완료 후 해석 위험, FAIL은 재현 불일치, BLOCKED는 접근 제한 또는 필수 정보 부재다. 단계 판정과 개별 검증 상태를 구분한다.
