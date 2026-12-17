# V8-07 · 데이터 계보와 행동 프로필 | WARN

## 확인한 구조

저장소 DDL과 동결 학습 파일을 확인했다. 실행 중인 DB의 내용이나 배포 버전의 동일성은 검증하지 않았다. [외부 DDL 833행](../../../../external-server/src/main/resources/db/init2.sql#L833)은 8번 transfer와 10번 incident를 명시한다.

| 자료 | 확인된 관계·시점 | 분석 사용 |
|---|---|---|
| 내부 member·account | [init.sql 49~86행](../../../../internal-server/src/main/resources/db/init.sql#L49) account.member_id → member.member_id FK. member_id 단독 고유 제약 없음 | 스키마상 회원별 복수 계좌 가능. 225~236행 초기화는 회원당 1건을 넣는 형태 |
| 외부 account | account_id PK, account_no 고유, member_id 필수. 내부 account를 읽는 초기화 SQL 존재 | 동일 시점 계좌 매핑 및 소유 이력 없이는 회원 단위 병합 금지 |
| 8번 transfer | request_id PK, request_no 고유, account_id FK, request_type, amount, to_account_no, created_at | 요청 시각·유형·금액·수취처 비교만 현재 사용. status, processed_at, result_tx_no는 현재 제외 |
| ledger·restriction | result_tx_no → ledger.tx_no, 원장 occurred_at·created_at, 제한 registered_at·created_at | 과거 요청과 연결 검증 후에만 별도 연구. 잔액·조치 결과를 현재 예측에서 제외 |
| 10번 incident | case_id PK, request_id FK, case_no 고유, detection_rule, risk_level, assignee_id, deadline, created_at | request_id 단독 UNIQUE 없음. 사건 발생을 사기 정답으로 쓰지 않음 |
| progress·explanation | case_id로 연결. stage와 created_at, 소명 신청자의 member_id·created_at | 소명도착과 오탐종결을 구분. 신청자 ID로 계좌 소유자를 역추론하지 않음 |
| verification·report·approver·approval | verification은 explanation_id와 verdict, 별도 검사 시각 없음. report는 버전·상태·조치, 결재는 line_id와 decision·created_at | 일치·승인·해제는 각각 검토 신호다. 단독 정답으로 승격하지 않음 |

V1 개발 파티션에서 account_id, request_id, created_at, processed_at, status, target, to_account_no 등을 확인했다. member_id, 확정 시각, 독립 검토 결과는 없다. V3 피처는 요청 ID로 연결한다. 향후 회원 단위로 확장하려면 유효기간이 있는 계좌 소유 관계와 거래 시점별 단일 소유자 검증, 미연결·중복률, 동일 회원의 역할 간 분리 검사가 먼저다. 현재 단위는 **계좌**다.

## 관찰 가능 범위

[집계 원본](../config/history.json)은 기존 Warm-up·Train·Validation만 포함한다. 10,000계좌 314,600건, 2026-03-02 02:00:40부터 2026-10-15 23:59:00까지다. 전체 폭은 227일 21시간 58분 20초, 동일 계좌 최장 폭은 227일 20시간 27분 59.758168초다. 계좌 최초 관측부터 해당 요청까지의 경과가 창 이상인 거래 수다. 중간 수집 공백이 없었다는 보증은 아니다.

| 창 | Train / 210,000 | Validation / 45,000 | 역할 |
|---|---:|---:|---|
| 5분·1시간·24시간·7일 각각 | 210,000 | 45,000 | 단기 속도·최근 활동 |
| 30일 | 209,605 | 45,000 | 중기 기준 |
| 90일 | 207,449 | 45,000 | 장기 기준 |
| 180일 | 535 | 44,506 | 기존 자료 민감도 분석만 |
| 365일 | 0 | 0 | BLOCKED |

새 실험은 180일 미만 관찰이므로 180·365일 완전 창을 만들지 않는다. Warm-up을 별도 정답 학습에 쓰지 않는다.

## 산식

시간 t, 창 W에서 동일 계좌의 [t−W,t) 요청을 조회한다. 동일 시각은 한 번에 점수화한 뒤 갱신한다. 요청 속도는 모든 과거 요청, 완료 금액·수취처는 완료 상태가 t 전에 관측된 요청으로 분리한다. 확정 정상 프로필은 별도 채널이다. 정보 도착 시각이 없다면 과거 연구의 처리 시각을 가용성 대용치로만 표시한다.

- 계좌×유형별 금액 평균·중앙값·표본 표준편차, MAD = median(|x−median(x)|), 강건 편차 = (현재 금액−중앙값)/(1.4826×MAD). 표본 5건 미만은 금액 통계 보류, 강건 통계는 10건 미만 또는 MAD 0에서 NA다. 백분위는 (작은 금액 수+동액 수/2)/n이다. 확정 정상 고액 거래의 횟수·최근 경과시간은 승인된 과거 결과에서만 계산한다.
- 시각은 실제 시·분에서 θ=2π×하루 경과초/86400을 구한다. 원형 평균은 atan2(Σsinθ,Σcosθ), 편차는 최단 각거리×12/π 시간이다. 평균 벡터가 소실되면 NA다. 시간 h 확률은 (n_h+1)/(n+24)로 추정하고 표본 수와 함께 쓴다. 이력이 없으면 NA다.
- 5분·1시간·24시간 건수와 직전 간격, 이체 수취처별 반복 횟수·마지막 간격·이체 중 비중을 둔다. 이체 외 수취처는 NA다. 창이 완전히 관찰됐을 때만 0건과 신규를 구분한다. 처음 보는 계좌는 관계 미상이다.
- 최근 7일과 앞선 83일의 일평균 건수 차이, 로그 금액 중앙값 차이, 시간·유형 분포의 Jensen–Shannon 거리(밑 2)를 비교한다. 90일 노출과 두 구간의 표본을 요구한다. 요청 수·관찰 일수·유효창·결측 사유를 병기하고 부족한 이력을 0이나 가상 거래로 채우지 않는다.
- V7의 activity_ratio_24h_7d, type_share, transaction_hour_deviation, amount_ratio_median, account_amount_std, recipient_familiarity, recipient_unseen, history_sufficient, account_amount_percentile을 별도 재평가군에 보존한다. 기존 V7 정의와 새 완료·확정 기준을 혼용하지 않는다. 확정 정상·이상 건수 및 마지막 확정 이후 시간은 피드백 가용군에서만 실험한다.
