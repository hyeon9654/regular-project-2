# P3.1 / P3.2 · ML·DL 공통 계약

## 읽기 순서와 역할

1. data/warmup, data/development/base, data/validation에서 transactions, split, features, audit, feedback, labels, confirmed_history Parquet를 파일별로 세로 연결한다. request로 일대일 정합성을 확인한다. labels는 확정된 행만 포함한다. role이 warmup인 행은 관찰 전용이다. update는 별도 시간순 재학습 전용이다.
2. 장기 분기는 data/long/prehistory.parquet를 기존 거래 앞에 붙이고 data/long/split.parquet 및 features.parquet로 기존 분할과 피처를 **대체**한다. extended는 라벨·검토·확정이 없는 관측 전용이다. 기존 확정 이력은 그대로 사용한다. data/long/trajectory_audit는 사후 진단으로 격리한다.
3. 합성 시각은 fit 시작 기준 초다. 음수는 과거이며 실제 고객 날짜가 아니다. 계좌별 time 오름차순으로 처리한다. 기본 역할은 [0,60) fit, [60,90) tune, [90,120) calibration, [120,180) comparison이다. 기준 이력만 이용한 학습 비율 실험은 development/rate_1, rate_3, rate_5에서 fit을 하나씩 교체한다. 다른 비율의 학습 행과 중복 집계하지 않는다. 교체 후 비교는 공통 기준 이력에서 초기화한다. 대체 fit에 기본·long의 계산 피처를 붙이지 않는다.
4. data/validation의 paired_no_change 및 delay_branches는 동일 키의 반사실·지연 분기다. 기본 분모 밖에서 비교한다. data/stress는 step=15, scenario!=U가 기준 행이다. U는 branches의 양쪽이 같은 거래를 공유한다. data/F8은 audit.role=anchor만 평가한다. 맥락·분기 키·정답은 학습에 유입시키지 않는다.
5. ML과 DL은 같은 요청 목록·라벨·평가 조건을 사용한다. LSTM·GRU·Transformer의 과거 시퀀스는 해당 계좌에서 시각이 엄격히 작은 요청만 정렬해 사용한다. 패딩·마스크·길이 한도를 사전 등록하고 양쪽의 요약·정규화·결측 대체는 fit에서만 적합한다.

## 데이터 사전과 시점

- transactions의 request, account, recipient는 연결 키다. recipient=-1은 비이체다. 금액은 원, kind는 입금·출금·이체다. 시간 원값은 순서용이다. 공개 가능 열은 [허용 목록](config/model_inputs.json)으로 한정한다.
- prior_count, prior_mean은 과거 전체 요청 수와 금액 평균, gap_s는 직전 요청과 초 차이, recipient_prior는 같은 수취처의 과거 요청 수다. hour·minute·weekday는 합성 시각의 24시간·분·7일 순환 좌표, sin_time·cos_time은 하루 원형 좌표다.
- n_Wm은 과거 W분 창의 계좌 요청 수다. 실제 노출 폭이 창보다 짧으면 NA다. 장기 mean_Dd는 직전 D일 동안 과거 요청 5건 이상이고 전 기간 노출 시에만 계산한다. 모든 창은 [t−W,t)이고 거절·정상 확정만의 통계가 아니다. 미확정 오염에 민감한 일반 행동 요약과 확정 정상 채널을 별개로 둔다. 365일은 입력 금지다.
- feedback.transaction·selected·appealed·reviewed·confirmed·available·disputed_at은 발생·선정·소명·검토·확정·수신·분쟁 시각이다. 최종 state와 alerted를 현재 입력에서 제외한다. confirmed_history의 세 건수는 available < t인 결과만 합산한다. normal_high_count는 500만원 초과다. 결과가 같거나 늦으면 제외한다. 실시간 재학습에서는 거래와 available 모두 마감 이전인 fit·update만 허용한다.
- audit.target은 합성 시뮬레이션의 평가 정답이며 정적 지도학습에서만 fit의 y로 사용할 수 있다. 피드백 기반 실험의 y는 확정·수신된 labels로 제한한다. 감사 열, 시나리오, 미래 확정 상태, 이벤트 순번, 계좌 ID를 예측 입력으로 주지 않는다. 특성 미관측을 실제 값 0과 구분한다.

표준 지표는 Recall, Precision, FPR, F1, AP, ROC-AUC, 1% 양성률 표준화 AP, 동일 Recall의 FP와 동일 FPR의 Recall이다. 500만원 초과 정상, 5만원 이하 이상, 미관측 계좌·사건, 행동 변화, 지연 조건을 나누고 계좌별 쌍체 재표집으로 불확실성을 보고한다. 기존 V2 임계값은 0.6927625927972455로 보존한다. 신규 입력과 기존 V2의 20열은 자동 호환되지 않는다.
