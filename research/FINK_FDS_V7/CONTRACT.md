# V7 재현 및 DL 공통 계약

저장소 루트 PowerShell에서 기존 ai-server 가상환경을 사용한다. 연구 파일은 사용자 홈 FINK_FDS_Research 아래에 둔다. 재실행하면 이 폴더의 results만 갱신된다. 오류 분석에는 신뢰된 로컬 V3 joblib과 기존 Downloads DL46 압축본이 필요하다.

```powershell
$p = 'ai-server/.venv/Scripts/python.exe'
foreach ($step in 'audit','study','errors','controls','finalists') {
    & $p -X utf8 -u "research/FINK_FDS_V7/$step.py"
    if ($LASTEXITCODE -ne 0) { throw $step }
}
```

refresh.py는 저장 모델로 비율 평가만 다시 수행한다. 초기 2,250건 탐색은 비율 반올림 때문에 2,200건으로 교정했다. 현재 study.py에서 바로 2,200건을 사용한다. 원본 기록과 모델은 V7 폴더 밖에 쓰지 않는다.

## 분할과 시점

- V3 data/personal_features.parquet의 request_id는 문자열이다. train 210,000건(양성 21,000), validation 45,000건(450). split으로 필터한 후 FINK_FDS_Followup_20261211_v1/validation_manifest.csv의 ID 순서로 평가를 맞춘다. audit.py는 ID 중복·교차 0, 시각 역전 없음, target·금액·유형·분할 일치를 검증한다. results/contract.json에 해시와 경계를 기록했다.
- 내부 경계 2026-08-13 10:03:30.645483 미만에서만 학습한다. common.sample은 parquet 순서에서 양성·음성별 pandas sample(random_state=42, replace=False)을 적용한 후 기존 순서를 유지한다. 비율 학습은 전체 Train에서, mix는 Validation에서만 뽑는다. 이력은 표본 추출 전 전체 관측 스트림 기준이다.
- development_identity.csv의 event_position과 sequence_queries를 대조하고 sequence_events의 시각 일치 및 history_stop 직전이 현재보다 과거임을 확인했다. 같은 시각은 searchsorted 왼쪽 경계로 제외한다. 계좌 분리에서는 account_start % 5 == 0 계좌를 학습에서 제외하고 해당 계좌만 검증한다. 해당 계좌 자체의 이전 이력은 허용한다. ID와 위치는 입력 금지다. 과거 V2 integrity.json은 동시각 4,710행, 미래 변형 접두 1,939행, 직접 라벨 경고 0을 기록했다. V7에서 모든 파생변수를 원시 이벤트로 독립 재구축하지는 않았다.
- NOVEL-613_features.parquet의 validation만 사용하고 NOVEL-613_scenarios는 사후 집계만 한다. stress_hour는 원본 0~5시, stress_amount는 100만원 초과다. 실제 분포를 바꿔 재생성한 자료와 구분한다. Test 접근 없음.

## 피처와 가중치

results/contract.json의 spec.features 순서가 기본 20열이다. request_type 범주는 입금·출금·이체 순서, 결측은 LightGBM 기본 처리, 스케일링 없음. DL 변환이 필요하면 학습 부분에서만 대체값과 정규화 계수를 적합한다. 추가 열 목록은 결과의 extra와 모델 feature_name을 사용한다.

- audit.features는 저장 시각 그대로 hour, minute, band=floor(hour/3), week_hour=요일(월 0)×24+시, type_hour=유형 코드×24+시를 만든다. hour_sin/cos는 자정 이후 하루 경과 비율×2π의 사인·코사인이다. transaction_hour_deviation은 과거 3개월 원형평균과 최단 시차다.
- ai-server/fds/personal.py의 직전 최대 64건에서 동일 시각대 건수, (건수+1)/(이력수+24), 그 음의 자연로그를 각각 hour_frequency, hour_probability, time_rarity로 사용한다. 최근 동일 유형 금액 중앙값 대비 비율, 표준편차, 백분위, 5건 이상 플래그와 수취처 과거 비중·신규 여부를 사용한다. 활동비는 7×24시간 건수/7일 건수, type_share는 7일 동일 유형 건수/max(7일 건수,1)이다.
- 기본 양성 배율 1.3. 표본 가중 시 양성 배율 1, class_weight 없음. ML10_account는 1/√(1+과거건수), ML10_hour는 시간 희소성, pair는 두 가중치 평균이다. ML11은 유형 건수의 역제곱근 또는 log(1+금액)이다. 각각 fit 평균으로 나누고 [0.6,1.6]에 제한한다. 후속 ML10_clock은 시간 빈도의 역제곱근이다. ML04/05는 학습 중앙값 이하 양성 또는 95백분위 초과 정상만 1.6배다. ML13_combo는 희소성 가중과 편차·계좌 8열을 결합한다. 고객·시간별 라벨 위험률을 인코딩하지 않았다.

## 결과 해석

scores.csv와 segments.csv는 내부 실험·비율 교차, final.csv와 final_segments.csv는 본실험, controls.csv 및 control_segments.csv는 후속 검증이다. 모델 txt의 이름은 name과 같다. saved는 기존 파일을 참조한다. seconds는 fit 시간, rows_s는 한 번의 배치 예측 처리량, size는 직렬화 바이트다. 재사용 모델의 학습 시간은 비워 두었다.

판정은 score ≥ V2 고정값이다. AP는 sklearn average_precision_score의 Recall 증가량 가중 Precision 합, PR-AUC는 precision_recall_curve에 대한 사다리꼴 적분이다. matched_cut은 해당 평가 양성 중 ceil(양성수×409/450)번째 높은 점수다. 동점은 전부 포함하고 실제 matched_tp를 함께 기록한다. 각 부분집합에서 따로 계산한 사후 진단용 값이며 배포 임계값으로 쓰지 않는다. 분모가 없거나 단일 클래스라 순위 비교가 불가능한 지표는 비워 둔다.
