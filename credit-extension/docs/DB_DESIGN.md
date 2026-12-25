# 신규 DB 설계 — C안 테스트 금융 원장

상태: 전체 업무는 설계이며 V001/V002만 신규 전용 DB에 승인 후 적용·검증했다. fixture는 미실행이다. PHASE 02-FIX에서는 DB 접속·스키마 변경을 하지 않으며 기존 DB1·DB2·DB3에는 접근하지 않는다.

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

아래 이름은 credit Schema 기준이다. V001·V002 외에는 향후 설계 대상이며 SQL을 생성하지 않았다. UUID는 애플리케이션에서 부여하고 금융 ID에 실제 회원번호·전화번호를 인코딩하지 않는다.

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
| 후속 loan_contract | contract_id PK, application UNIQUE FK, member·policy FK | 한도 범위, 납부일 1~28, 금리 <=0.12, 만기>개설; 회원당 ACTIVE 1개 부분 UNIQUE 제약 제안 |
| 후속 member_credit_slot | member_id PK FK, contract_id UNIQUE FK | 동시 활성화 잠금 대상. 만기 미상환 계약까지 슬롯 유지할지는 추가 확정 |
| 후속 loan_position | contract_id PK FK, 사용 원금·예약액·version NOT NULL | 원금·예약액>=0, 원금+예약액<=약정 한도는 계약 행 잠금과 동일 트랜잭션으로 검사. 단일 행 CHECK로 다른 테이블 한도 참조 불가 |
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
6. 후속 V003 상품/신청/심사, V004 약정/계약/원금/금리, V005 이자/청구/납부, V006 연체/만기/연장, V007 멱등성/작업/AI를 단계별 계획으로 둔다. 아직 해당 SQL 없음.

cleanDisabled=true, baselineOnMigrate=false, createSchemas=false로 제한한다. JPA ddl-auto=none, SQL init=never이며 현재 JPA Entity·자동 ORM도 없다. V001/V002의 실제 PostgreSQL 제약·권한·동시성 테스트 33건과 Flyway 적용·재실행을 검증했다. 후속 업무 테이블·서비스는 미구현이다. 이미 적용된 V001/V002는 수정하지 않고 향후 변경은 승인된 새 마이그레이션으로만 진행한다.


## 실제 제약·동시성 검증

분개 행 추가·변경은 부모 journal 행을 잠그고 revision을 증가시킨다. 잠금만 사용하는 경우 REPEATABLE READ의 오래된 스냅샷으로 확정 분개를 검사할 위험이 있어 revision 변경으로 충돌을 드러낸다. READ COMMITTED에서 확정과 행 추가의 양방향 경합 차단, REPEATABLE READ의 직렬화 실패 SQLSTATE 40001을 실제 신규 DB에서 검증했다. app 계정의 테이블·스키마 DDL, 트리거 비활성화, replication role 변경, marker·Flyway 이력 변경도 거부됨을 확인했다. 이는 원장 기초 제약 검증이며 향후 계약·현금·한도 업무 동시성까지 완성됐다는 의미는 아니다.
