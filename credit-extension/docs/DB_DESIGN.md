# 신규 DB 설계 — C안 테스트 금융 원장

## PHASE 04 실제 V006~V008

이미 적용된 V001~V005는 변경하지 않았다. V006 신청/추천, V007 직원 결정, V008 동의/OTP/활성화를 순차 적용·검증했다. 신규 함수는 전용 DB/포트/역할/marker 보호, SECURITY DEFINER 고정 `search_path=pg_catalog,credit,pg_temp`, 스키마를 명시한 객체 참조와 PUBLIC 실행 권한 회수를 사용한다. 앱 계정의 신규 테이블 직접 쓰기는 회수했다. 기존 금융 보호·권한은 완화하지 않았다.

```mermaid
erDiagram
 TEST_MEMBER ||--o| DEMO_PRINCIPAL : identity
 TEST_MEMBER ||--o{ LOAN_APPLICATION : submits
 LOAN_APPLICATION ||--o| APPLICATION_REVIEW : decision
 LOAN_APPLICATION ||--o| APPLICATION_CONSENT : agrees
 AGREEMENT_TERMS ||--o{ APPLICATION_CONSENT : version
 APPLICATION_CONSENT ||--o{ AGREEMENT_OTP : authenticates
 LOAN_APPLICATION ||--o| LOAN_CONTRACT : activates
 LOAN_CONTRACT ||--|| CONTRACT_PAYOUT : test_account
 LOAN_CONTRACT ||--o{ DRAWDOWN_OPERATION : financial_results
```

| 실제 테이블 | 핵심 제약·의미 |
|---|---|
| demo_principal | test_member PK/FK, CUSTOMER/STAFF, can_approve는 STAFF만 가능. 실제 직원 DB 아님 |
| loan_application | UUID PK/member FK, 신청/추천/승인 한도 범위·10만원 단위, 금리 0~0.12, 납부일 1~28. SUBMITTED/APPROVED/AGREED 부분 unique로 회원당 열린 신청 1개. ACTIVE 계약도 submit 함수에서 차단 |
| application_review | 신청 UNIQUE FK로 결정 1회, 직원 FK·결정·사유·결정 조건·시각. UPDATE/DELETE 거부 트리거 |
| agreement_terms | 약관 버전 PK·교육용 본문·활성 여부. 현재 EDU-2026-01 |
| application_consent | 신청 PK/FK, 회원·조건 버전·약관 FK·승인 한도/금리/납부일 snapshot. 이력 변경/삭제 거부 |
| agreement_otp | challenge UUID PK, 신청/회원/약관 FK·조건 버전·목적, HMAC verifier, 발급/만료/검증/소비 시각, 실패 0~5. 앱은 verifier 열 SELECT도 불가 |

신청의 자격 통과 결과는 검증된 SUBMITTED 상태와 eligibility_observed_at, 추천 근거로 보존한다. 거절된 제출은 신청을 남기지 않고 요청 ID 기반 안전 오류 로그를 사용한다. 네 개 제한 상태가 모두 확인·CLEAR인 경우만 제출되며 실제 FDS 심사 결과를 저장한 것이 아니다.

주요 함수: submit_application → review_application → accept_terms → issue_agreement_otp / verify_agreement_otp → activate_application. 신청은 회원 행 잠금, 결정/동의/OTP는 신청 행 잠금, 활성화는 신청→OTP→회원→제한 관측 공유 잠금 순서다. 중복 신청 unique·ACTIVE 계약 unique가 최종 경합 방어다. 인출/상환 잠금 순서는 기존 그대로다. 교차 업무에 대해 완전한 분산 원자성을 주장하지 않는다.

OTP 실패는 상태를 반환하여 transaction commit 후 Java에서 거절한다. SQL 비교는 고정 길이 64문자를 모두 비교한다. 활성화는 조건 버전·검증/소비·최신 challenge·만료·자격·ACTIVE 슬롯을 확인하고, 동일 성공 challenge 재전송은 기존 계약만 반환한다. 새 계약/현금 계좌/대출채권·예금부채 계정/payout/소비를 일괄 저장한다. repayment_clearance를 자동으로 NONE으로 채우지 않는다.

단일 연결 fixture/장애 트리거는 rollback하고 실제 동시 신청·활성화는 새 UUID 자료를 commit해 보존한다. 이전 검증 자료는 삭제하지 않았다. 다음 설계 표의 후속 테이블 이름은 과거 후보이며 실제 명칭은 위 표와 마이그레이션을 따른다.

## PHASE 03-03 V005 확장

기존 drawdown_operation을 거래 유형 DRAWDOWN/REPAYMENT로 확장하고 멱등 범위는 회원·유형·키를 유지한다. 동일 문자열 키는 서로 다른 업무에서 사용할 수 있고 동일 유형의 내용 변경은 충돌한다. 별도 멱등·현금 잔액 테이블은 만들지 않았다. 과거 명칭은 호환성을 위해 유지한다.

reserve_repayment/execute_repayment는 기존 역할·search_path·현재 xid8·계약/원장 연결 보호를 재사용한다. 차변 예금부채·대변 대출채권이며 원금 감소·한도 복원·성공 결과를 같은 트랜잭션으로 처리한다. 계좌/계정 잠금 후 확정 예금 잔액과 원금을 다시 확인한다. 앱의 직접 변경 차단, POSTED 및 성공 불변성, 지연 정합성 검사는 유지한다. 기존 인출 함수는 재작성하지 않았다.

repayment_clearance는 명시적 원금 전용 확인 경계다. 계약 PK/FK, priority_debt_state UNKNOWN/NONE/DUE, funding_state UNKNOWN/CLEAR/RESTRICTED, TEST_FIXTURE 출처만 있다. 앱은 SELECT만 허용하며 확인 자료가 없으면 거부한다. 이는 실제 이자 원장이나 감사 테이블이 아니며 이자 미구현을 NONE으로 대체하지 않는다. PHASE 05에서 실제 충당 엔진으로 연결해야 한다.

상태: PHASE 03-02에서 V004 인출 엔진을 승인된 신규 전용 DB에 적용·검증했다. V001/V002/V003과 기존 검증 레코드는 보존했다. demo_minimal.sql은 미실행이며 기존 DB1·DB2·DB3에는 접근하지 않는다.

신규 인스턴스 127.0.0.1:15432, DB `fink_credit_dev`, 업무 Schema `credit`, 보호 Schema `credit_guard`를 구성했다. 기존 DB 안에 Schema만 추가한 구성이 아니다. PostgreSQL 18.1 실행 파일을 사용하고 새 데이터 디렉터리는 database/runtime/pg18로 분리했다.

## ERD — 전체 목표, 현재 생성된 DB가 아님

```mermaid
erDiagram
    TEST_MEMBER ||--o{ CUSTOMER_ACCOUNT : owns
    CUSTOMER_ACCOUNT ||--o{ LEDGER_ACCOUNT : maps
    PRODUCT ||--o{ PRODUCT_POLICY : versions
    TEST_MEMBER ||--o{ LOAN_APPLICATION : submits
    PRODUCT_POLICY ||--o{ LOAN_APPLICATION : governs
    LOAN_APPLICATION ||--o{ UNDERWRITING_DECISION : reviewed
    LOAN_APPLICATION ||--o{ AGREEMENT_CONSENT : accepts
    AGREEMENT_CONSENT ||--o{ OTP_RECEIPT : verifies
    LOAN_APPLICATION ||--o| LOAN_CONTRACT : activates
    TEST_MEMBER ||--o{ LOAN_CONTRACT : borrower
    LOAN_CONTRACT ||--|| LOAN_POSITION : principal
    LOAN_CONTRACT ||--o{ RATE_HISTORY : effective
    LOAN_CONTRACT ||--o{ PRINCIPAL_SNAPSHOT : closes
    LOAN_CONTRACT ||--o{ INTEREST_ACCRUAL : accrues
    LOAN_CONTRACT ||--o{ INTEREST_INVOICE : bills
    INTEREST_INVOICE ||--o{ PAYMENT_ALLOCATION : settled
    PAYMENT ||--o{ PAYMENT_ALLOCATION : allocates
    PAYMENT ||--o{ JOURNAL : legs
    JOURNAL ||--|{ JOURNAL_LINE : contains
    LEDGER_ACCOUNT ||--o{ JOURNAL_LINE : posts
    LOAN_CONTRACT ||--o{ DELINQUENCY_EVENT : transitions
    LOAN_CONTRACT ||--o{ EXTENSION_REVIEW : extends
    LOAN_CONTRACT ||--o{ ELIGIBILITY_OBSERVATION : gates
    LOAN_CONTRACT ||--o{ RISK_PREDICTION : evaluates
    FEATURE_SNAPSHOT ||--o{ RISK_PREDICTION : inputs
    IDEMPOTENCY_RECORD ||--o{ JOURNAL : binds
    JOB_EXECUTION ||--o{ OUTBOX_EVENT : emits
```

관계는 업무 설계 목표이며, ERD의 모든 테이블이 마이그레이션됐다는 의미가 아니다.

## 테이블별 설계

아래 이름은 credit Schema 기준이다. V001/V002 및 아래 V003 loan_contract 외에는 향후 설계 대상이다. UUID는 애플리케이션에서 부여하고 금융 ID에 실제 회원번호·전화번호를 인코딩하지 않는다.

| 단계·테이블 | PK / FK / 필수 값 | UNIQUE·CHECK·인덱스와 불변식 |
|---|---|---|
| V001 test_member | member_id UUID PK, display_name NOT NULL | external_member_ref UNIQUE nullable; is_test=true CHECK. 기존 회원 FK 없음 |
| V001 customer_account | account_id UUID PK, member_id FK NOT NULL | account_no UNIQUE CRTEST- 접두사; CASH/COUNTERPARTY; ACTIVE/FROZEN/CLOSED; KRW; member_id 인덱스 |
| V001 ledger_account | ledger_account_id UUID PK, customer_account_id 선택 FK | code UNIQUE, 계정 종류·정상 잔액 방향 CHECK, KRW, 고객 계좌 인덱스 |
| V002 journal | journal_id UUID PK, operation_id·leg·유형·업무일·시각 NOT NULL | UNIQUE(operation_id,operation_leg), DRAFT/POSTED, POSTED와 posted_at 일치, reversal_of 자기 FK·자기참조 금지 |
| V002 journal_line | PK(journal_id,line_no), journal·ledger_account FK | 양수 차변 또는 대변 한쪽만; 계정별 원장 인덱스; 확정 분개 차대 합계 일치 |
| 후속 product·product_policy | product_id·policy_id PK, 정책 FK | UNIQUE(product_id,version), 적용 기간·한도·금리 상한·정책 버전 보존 |
| 후속 reference_rate | rate_id PK, 직원·적용일·연이율 NOT NULL | UNIQUE(version), 적용 시점 인덱스; 소급 덮어쓰기 금지 |
| 후속 loan_application | application_id PK, member·policy FK | 요청액 500000~30000000, MOD(amount,100000)=0; 회원·상태·신청시각 인덱스 |
| 후속 underwriting_decision | decision_id PK, application FK | 직원·결정·추천 버전 필수; 승인 금리 <=0.12; 승인액·근거·결정 순서 이력 |
| 후속 agreement_consent·otp_receipt | consent_id·receipt_id PK, application·consent FK | 동의 버전·조건 지문·인증 목적·확정시각; 인증 소비 식별자 UNIQUE; OTP 원문 저장 금지 |
| V003 loan_contract | contract_id UUID PK, test_member FK, 전용 principal_ledger_account_id UNIQUE FK, 금액·상태·날짜·시각·version NOT NULL | 한도 50만~3000만·10만 단위, 원금 0~한도·원 단위, 정상금리 0~0.12·최대 소수 12자리, 납부일 1~28, 1년 만기, 회원당 ACTIVE 1개 부분 UNIQUE. application/policy FK는 해당 테이블이 없어 아직 없음 |
| 후속 member_credit_slot | member_id PK FK, contract_id UNIQUE FK | 동시 활성화 잠금 대상. 만기 미상환 계약까지 슬롯 유지할지는 추가 확정 |
| 후속 loan_position | 현재 사용 원금·version은 V003 계약 행에 통합 | 한도·원금을 같은 행 CHECK로 보장하고 가용 한도는 저장하지 않음. 예약·원금 위치 분리는 거래 엔진 도입 때 검토 |
| 후속 rate_history | rate_history_id PK, contract FK | UNIQUE(contract_id,effective_from), 구성 금리·최종 금리·효력·기록 시각; 겹치는 적용 구간 금지 |
| 후속 principal_snapshot | PK(contract_id,business_date,revision) | 마감 원금·원장 마지막 순번 필수; 원금>=0; 정정은 새 revision으로 기록 |
| 후속 interest_accrual | accrual_id PK, contract·rate·snapshot FK | UNIQUE(contract_id,business_date,interest_kind,revision), NUMERIC(30,12), 365/366 CHECK; 동일 원금·기간 정상/연체 중복 금지 |
| 후속 interest_invoice | invoice_id PK, contract FK | UNIQUE(contract_id,period_start,period_end,version), 정수 청구액·미납액·이월 소수 별도, 청구·기일 인덱스 |
| 후속 payment·payment_allocation | payment_id·allocation_id PK, 계약·청구·원장 FK | request key UNIQUE, 자금 출처·고객 의도·실제 충당액 구분, UNIQUE(payment_id,채무 종류,대상); 합계<=확정 납부액 |
| 후속 delinquency_event | event_id PK, contract FK | 전환일·원인 청구/만기·기준 version 필수, 계약·시각 인덱스; 계약 상태와 분리 |
| 후속 extension_review | extension_id PK, contract FK | 이전/신규 만기·직원 결정·동의 버전, 계약별 회차 UNIQUE; 1년 연장, 소급 해제 금지 |
| 후속 eligibility_observation | observation_id PK, member·contract FK | 원본 사건·제한·시각·오류·확인 기준 필수, Shadow 점수 차단 금지; 민감 원문 최소화 |
| 후속 idempotency_record | record_id PK, member/operation scope | UNIQUE(scope,key), 요청 지문·처리 상태·응답 참조; 같은 키 다른 조건 거부 |
| 후속 job_execution | job_id PK, 업무 대상·업무일·종류 | UNIQUE(contract_id,business_date,job_type), lease·attempt·version; 중복 납부 방지는 DB 원장과 함께 처리 |
| 후속 outbox_event | event_id PK, operation FK | 상태·발행 시각 인덱스, 소비자별 event_id 중복 제거. 실제 발송 기본 비활성 |
| 후속 feature_snapshot·risk_prediction | snapshot_id·prediction_id PK, contract FK | as_of·관측시각·특징/모델/정책 버전, UNIQUE(계약,as_of,모델 버전), 예측값 0~1 CHECK |
| 후속 source_snapshot | source_id PK, 원본 식별자·관측시각 | 출처·반입 승인·원본 시각, 기존 원장 사본과 신규 금융 원장을 혼합하지 않음 |

FK의 계약·회원·계좌 소유 일치 여부는 필요한 복합 UNIQUE/FK(예: contract_id,member_id)로 강화한다. 교차 계약 payment/invoice 연결을 단순 단일 ID FK만으로 허용하지 않는다. 세부 컬럼 DDL은 해당 단계에서 작성한다. 금리 하한·미납 계약의 활성 슬롯 등 미확정 규칙은 현재 CHECK에 임의 반영하지 않는다.

## 복식 원장과 동시성

- 서비스 운영자 장부 관점이다. 대출 원금·이자 미수는 자산, 고객 현금은 부채, 이자 수익은 수익이다.
- 원장 금액은 KRW 정수 NUMERIC(20,0), 이자 정밀도는 후속 발생/이월 테이블의 NUMERIC(30,12)다.
- header와 line의 합계는 SQL 행 CHECK만으로 보장할 수 없다. 적용된 V002는 POSTED 차대 합계·최소 2줄·동일 통화를 지연 제약 트리거로 검사한다.
- line 편집과 POSTED 전환은 같은 journal 부모 행을 FOR UPDATE로 잠가 경합을 조정한다. 확정 원장·분개는 수정·삭제하지 않고 반대 분개와 새 원장으로 정정한다.
- 계정 정의의 변경 권한·사용 후 계정 메타데이터 불변성, 가용 현금·원금 한도 검증은 후속 업무 구현에서 추가 검증한다. 현재 원장만으로 인출 안전성이 완성됐다고 주장하지 않는다.
- 예약금 차감·원금·현금·청구액 갱신과 각 분개는 하나의 신규 DB 트랜잭션에서 확정한다. 계약·현금 계좌 잠금 순서를 일정하게 정하고 교착 재시도도 동일 멱등키로 처리한다.
- 이자용 추가 인출과 이자 납부는 서로 다른 journal 및 leg를 갖되 operation_id를 공유하고 한 트랜잭션으로 commit한다. DB 제약만으로 두 journal의 필수 존재까지 자동 보장하는 것은 아니므로 PHASE 03 거래 서비스와 승인 후 통합 테스트가 필요하다.
- Redis 작업 전달 성공이 DB commit 성공을 대신하지 않는다. 기존 FDS 상태와 신규 인출은 분산된 원자성 미해결 항목이다.

## 분개 예시 — 미구현 교육용 설계

| 사건 | 차변 | 대변 |
|---|---|---|
| 테스트 현금 100,000원 유입 | 테스트 결제 자산 100,000 | 고객 현금 부채 100,000 |
| 대출 40,000원 사용 후 현금 계정 입금 | 대출 원금 채권 40,000 | 고객 현금 부채 40,000 |
| 고객 현금 20,000원을 테스트 상대 계좌로 이체 | 송신 고객 현금 부채 20,000 | 수취 고객 현금 부채 20,000 |
| 일반 이자 청구 12,000원 확정 | 일반 이자 미수 12,000 | 일반 이자 수익 12,000 |
| 현금으로 이자 5,000원 납부 | 고객 현금 부채 5,000 | 일반 이자 미수 5,000 |
| 이자용 추가 대출 4,000원 | 대출 원금 채권 4,000 | 고객 현금 부채 4,000 |
| 위 4,000원 이자 납부 | 고객 현금 부채 4,000 | 일반 이자 미수 4,000 |
| 이자 미납 잔액 3,000원 유지 | 새 원금 분개 없음 | 청구 잔액에서 별도 관리 |
| 원금 상환에 실제 충당된 금액 10,000원 | 고객 현금 부채 10,000 | 대출 원금 채권 10,000 |
| 만기 후 원금의 연체이자 청구 | 연체이자 미수 | 연체이자 수익 |

일별 발생은 정밀도 보조부에서 보존하고 정수 청구를 장부에 인식하는 초기 설계다. 일별 발생 시 이미 수익을 인식하는 방식과 중복 적용하지 않는다. 인식 시점은 PHASE 03 설계 검토 항목이다. 연체이자·미납 일반이자가 있으면 고객의 원금 상환 의도보다 우선 충당하며 실제 배분을 응답한다. 원금 전용 요청의 거부 방식은 정책 보완 참조다.

## Flyway 순서와 권한

1. 별도 승인 후 신규 클러스터·DB·역할·credit/credit_guard Schema를 수동 provisioning한다.
2. marker는 credit_owner 소유로 생성하고 app/migrator는 SELECT만 갖는다.
3. 애플리케이션의 마이그레이션 승인을 명시하고, 정확한 DB URL·migrator 역할·marker를 검증한다.
4. V001은 테스트 회원·고객 계좌·장부 계정을, V002는 journal·line·관련 제약을 생성한다.
5. fixture는 별도 승인 후 수동 실행하며 Flyway나 jar에 포함하지 않는다.
6. V003은 실제 계약 도메인 기반으로 먼저 적용했다. 과거 V003 상품/신청 순서안은 재번호가 필요하며 이후 버전은 현재 이력 뒤에서 새로 정한다. 이미 적용된 파일을 고치거나 예상 번호의 미구현 기능을 완료로 기록하지 않는다.

cleanDisabled=true, baselineOnMigrate=false, createSchemas=false로 제한한다. JPA ddl-auto=none, SQL init=never이며 현재 JPA Entity·자동 ORM도 없다. V001/V002의 실제 PostgreSQL 제약·권한·동시성 테스트 33건과 Flyway 적용·재실행을 검증했다. 후속 업무 테이블·서비스는 미구현이다. 이미 적용된 V001/V002는 수정하지 않고 향후 변경은 승인된 새 마이그레이션으로만 진행한다.

## V003 계약·원장 정합성 — 기반 설계, 임시 차단은 V004로 확장

```mermaid
erDiagram
    TEST_MEMBER ||--o{ LOAN_CONTRACT : test_borrower
    LEDGER_ACCOUNT ||--o| LOAN_CONTRACT : dedicated_principal_asset
    LEDGER_ACCOUNT ||--o{ JOURNAL_LINE : records
    JOURNAL ||--|{ JOURNAL_LINE : contains
```

- loan_contract는 테스트 회원만 참조한다. 실제 Fink 회원 FK·조회·자금 연동이 없고 공개 계약 생성 API도 없다.
- agreed_limit·used_principal은 NUMERIC 및 정수 CHECK다. NUMERIC(p,0)의 자동 반올림으로 잘못된 소수 원화가 저장되는 것을 피한다. NaN·분수·음수·초과 원금도 실제 DB에서 거부했다.
- available_limit 컬럼은 없다. Java와 SELECT에서 약정 한도 - 원금으로 계산한다. 실제 인출 허가는 별도다.
- AGREEMENT_PENDING→ACTIVE→CLOSED는 구조적 전이 그래프다. 역전·건너뛰기·삭제·약정조건 직접 변경은 거부한다. CLOSED 및 대기 상태는 원금 0이어야 한다. SQL 그래프는 심사·OTP·미납 이자 정산 승인을 뜻하지 않고 Service는 해당 워크플로가 없어 모두 거부한다.
- 만기일이 지나도 자동 상태 전환하지 않는다. 현재 ACTIVE 행은 자동 삭제·종료·슬롯 해제되지 않으며 만기 미상환 계약의 별도 상태/슬롯 정책은 후속 확정 대상이다.
- version은 UPDATE 때 정확히 1 증가해야 하며 변경 시각이 이전 값보다 빠를 수 없다. ID·회원·원금 계정·약정조건·생성 시각은 불변이다. 계약 행 잠금과 version 조건을 함께 사용한다.
- 전용 원금 계정은 고객 현금 계정과 구분한 ASSET/DEBIT/KRW 계정이며 계약 간 공유할 수 없다. 확정 분개의 차변-대변 합계와 used_principal을 지연 제약으로 대조한다.
- 이번 단계는 원금 변경 엔진이 없으므로 계약 원금 직접 변경과 연결 원금 계정에 대한 새 분개·확정을 차단한다. 가입 전 합성 원장과 계약을 함께 구성하는 것은 테스트 fixture에서만 검증했다. 이후 실제 거래 엔진은 새 마이그레이션에서 이 임시 차단을 대체하고 단일 트랜잭션 정합성·잠금·멱등성을 확장해야 한다.
- 원금 계정 메타데이터 변경도 막는다. 계약 바인딩과 원장 쓰기는 계정 행에 실제 no-op UPDATE를 수행해 READ COMMITTED 직렬화와 REPEATABLE READ의 오래된 스냅샷 충돌 감지를 준비한다. 기존 원장 순서인 journal→계정 잠금을 유지한다. 새 바인딩 경합의 모든 격리수준을 테스트했다고 주장하지 않는다.
- app은 SELECT/INSERT/UPDATE만 갖고 DDL·TRIGGER·TRUNCATE·DELETE는 없다. migrator와 분리하며 V001/V002·기존 기록은 수정하지 않았다.

## V004 인출 구조와 보호

| 객체 | 제약·역할 |
|---|---|
| contract_payout | 계약 PK/FK, 고객 현금 계좌 FK, 예금부채 계정 FK. 같은 고객·CASH/KRW·LIABILITY/CREDIT 연결만 허용. 앱은 SELECT만 가능하고 연결 변경/삭제 불가 |
| drawdown_eligibility | 회원 PK/FK, FDS·동결·소명·연체 각각 CLEAR/RESTRICTED/UNKNOWN, 확인 여부·관측시각·TEST_FIXTURE 출처. 앱 SELECT만 허용. 일반 실행의 양성 제공자는 없음 |
| drawdown_operation | 거래 UUID PK, 회원/계약 FK, UNIQUE(회원,DRAWDOWN,키), 원화 정수, 현재 xid8, 원금 전후/버전·잔여 한도·지급 잔액·시각·분개 FK. 성공 결과 불변 |
| reserve_drawdown | 권한 제한 SECURITY DEFINER. 키 확보/행 잠금 후 정규화 요청 비교. 성공 재전송은 원래 결과를 반환할 준비만 하고 새 자격을 요구하지 않음 |
| execute_drawdown | 현재 트랜잭션의 PENDING만 실행. 계약·관측·지급/원장 계정 잠금과 최신 검증, 분개/원금/성공 결과를 단일 트랜잭션에서 변경 |

계약 FK를 INITIALLY DEFERRED로 두어 멱등 확보 시 계약 KEY SHARE를 먼저 잡고 나중에 FOR UPDATE로 승격하면서 생길 교착 경로를 피한다. PENDING/EXECUTING은 트랜잭션 내부 상태이며 지연 제약이 SUCCEEDED가 아닌 커밋을 거부한다. 업무 거절과 확정 롤백은 키까지 사라진다. 성공 레코드 삭제·수정은 테이블 소유자의 일반 DML도 거부한다.

기존 journal/journal_line을 재사용한다. 은행 관점으로 차변 대출채권·대변 고객 예금부채, 정확히 두 행·각 금액 일치·POSTED·거래/계약/지급 연결을 검사한다. 지급 잔액은 확정 원장의 credit-debit 합계로 파생하고 별도 현금 잔액 테이블은 없다. 멱등 결과의 deposit_balance_after는 당시 결과 복원용 값이며 현재 잔액의 원천이 아니다.

V003의 원금/계정 차단을 무조건 제거하지 않았다. 현재 역할=migrator, 현재 xid8·EXECUTING 요청·계약·원금 전후·버전·연결 분개가 맞는 함수 내부 DML만 허용한다. 일반 앱의 원금 UPDATE·연결 계정 단독 기장·결과 INSERT/UPDATE는 거부한다. GUC 플래그로 이 조건을 충족시킬 수 없다. V002의 균형·POSTED 불변성은 유지한다. V003의 원금 잔액 검사는 최신 계약 행을 확인하도록 새 버전에서 확장해 한 트랜잭션 내 여러 인출도 검증한다.

SECURITY DEFINER 함수 소유자는 기존 migrator이며 안전한 search_path와 정적 SQL을 사용한다. PUBLIC 실행 권한을 회수하고 앱에는 진입 함수 2개의 EXECUTE와 새 테이블 SELECT만 부여한다. 내부 검사 함수는 앱이 직접 호출할 수 없다. DB 함수는 JWT 검증기가 아니며 앱 DB 역할은 신뢰된 서버 경계다. 실제 고객 인증/관측을 연결하기 전 공개 API로 노출할 수 없다.

지연 검사는 결과 없는 인출 분개, 분개 없는 성공 결과, 불균형/잘못된 두 계정·금액, 원금 불일치와 미완료 요청의 커밋을 거부한다. 이전 일반 합성 분개는 기존 V001/V002 규칙을 유지하며 인출 경로의 보호를 전체 미래 금융 업무의 완성으로 확대하지 않는다.


## 실제 제약·동시성 검증

분개 행 추가·변경은 부모 journal 행을 잠그고 revision을 증가시킨다. 잠금만 사용하는 경우 REPEATABLE READ의 오래된 스냅샷으로 확정 분개를 검사할 위험이 있어 revision 변경으로 충돌을 드러낸다. READ COMMITTED에서 확정과 행 추가의 양방향 경합 차단, REPEATABLE READ의 직렬화 실패 SQLSTATE 40001을 실제 신규 DB에서 검증했다. app 계정의 테이블·스키마 DDL, 트리거 비활성화, replication role 변경, marker·Flyway 이력 변경도 거부됨을 확인했다. 이는 원장 기초 제약 검증이며 향후 계약·현금·한도 업무 동시성까지 완성됐다는 의미는 아니다.
