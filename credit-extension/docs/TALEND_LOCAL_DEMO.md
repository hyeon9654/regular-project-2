# Talend API Tester — PHASE 04 로컬 직접 테스트

## PHASE 05 현재 직접 테스트 (아래 PHASE 04 안내보다 우선)

기존 CMD 기동·고객/직원 Basic·계정별 CSRF 쿠키/헤더·DPAPI OTP 확인 절차는 유지한다. `demo.py run`은 Spring 스케줄러를 켜며 127.0.0.1:18080만 바인딩한다. 기존 DB/Redis/SMS는 사용하지 않는다. 테스트를 다시 시작하려면 서버 종료 후 `setup --new-session`으로 새 UUID를 사용하고 기존 자료는 지우지 않는다.

**clear-priority 명령은 더 이상 공개 상환의 승인 근거가 아니다.** 최초 계약 당일에는 실제 청구 데이터가 없음을 확인하고 원금 전용 상환이 가능하다. 청구 채무가 생기면 PRINCIPAL 요청은 거절되며 다음 일반 상환 동의를 사용한다. 기존 300만 인출→100만 상환→200만 인출→400만 상환 흐름/키는 그대로 실행할 수 있다.

모든 URL 앞은 `http://127.0.0.1:18080/api/credit`이며 아래 UUID 문구를 실제 값으로 바꾼다. 변경 요청에는 기존 Basic·CSRF 쌍·JSON Content-Type을 넣고, 금융 지급에는 Idempotency-Key를 추가한다.

1. 고객 `GET /contracts/CONTRACT_UUID/finance`, `/rates`, `/daily-interest`, `/invoices`, `/payments`, `/transactions`, `/features`, `/interest-estimate`로 상태를 확인한다. 예상 이자는 현재 원금 기준 **일별 추정액**이며 확정 청구액이 아니다. 실제 청구는 다음 날 마감 및 지정 기일에 생성되며 테스트용 미래 날짜 조작 API는 없다.
2. 고객 `POST /contracts/CONTRACT_UUID/interest-credit-consent`: 아래 Body로 이자 납부용 한도 사용을 별도로 동의한다. enabled=false로 철회할 수도 있다. 기본값은 동의 없음이다.

```json
{"agree":true,"policyVersion":"INTEREST_CREDIT_V1","enabled":true}
```

3. 고객 `POST /contracts/CONTRACT_UUID/payment-preview`로 다음 충당을 예상하고, 동의하면 같은 Body로 `/payments`에 새 Idempotency-Key를 넣어 요청한다. amount는 실제 총 채무/사용 가능한 현금 이하로 정한다. GENERAL은 연체이자→정상 이자→원금, PRINCIPAL은 우선 채무가 있으면 422다. preview는 예약/확정 결과가 아니다.

```json
{"amount":1000,"mode":"GENERAL"}
```

4. 직원 `POST /staff/finance/jobs/run`은 현재 예정 시각까지 도래한 작업만 실제 실행한다. `GET /staff/finance/jobs`, `/staff/finance/notifications`로 SUCCEEDED/FAILED/BLOCKED·시도 수·실패 코드를 확인한다. AUTO는 09:00 이후이며 현금 부족은 가능한 범위 납부/미납이고 기술 실패와 다르다. 실제 FDS 연동이 없으므로 신청/차입/자금 사용 확인 전 `demo.py observe`로 명시적 fixture를 갱신해야 한다. 상태를 정상으로 자동 변경하지 않는다.
5. 직원 `POST /staff/contracts/CONTRACT_UUID/auto-payment`는 당일 같은 키의 AUTO를 사용하므로 중복 차감하지 않는다. 익일 미납 재시도는 새 실행일 키를 사용한다. 보호된 `.../jobs/requeue` Body는 `{"businessDate":"YYYY-MM-DD","jobType":"AUTO"}`이며 직원 검토 후 명시적으로만 사용한다.
6. 직원은 `/staff/contracts`, `/staff/contracts/CONTRACT_UUID/finance`, `/invoices`, `/payments`, `/rates`에서 고객 금융 현황을 확인한다. 지연 청구 검토는 `POST /staff/invoices/INVOICE_UUID/review`이며 미래 revisedDue와 사유가 필수다.

```json
{"revisedDue":"미래_YYYY-MM-DD","reason":"지연 확정 청구 검토 및 고객 안내"}
```

7. 직원 금리 입력 `POST /staff/contracts/CONTRACT_UUID/rates`. effectiveDate는 계약일 기준 6개월 경계 또는 승인된 지연 재산정의 오늘 이후 날짜이며 이미 확정된 과거 이자는 바뀌지 않는다. 예시 날짜는 실제 계약에 맞게 치환한다.

```json
{"effectiveDate":"YYYY-MM-DD","baseRate":0.03,"spreadRate":0.03,"preferenceRate":0.01,"reason":"교육용 기준금리 재산정"}
```

8. 고객 `POST /contracts/CONTRACT_UUID/extensions` → 직원 `POST /staff/extensions/EXTENSION_UUID/decision`에 아래 조건 → 고객 `GET /contracts/CONTRACT_UUID/extensions`로 **승인 뒤 새 conditions_version** 확인 → 고객 `/extensions/EXTENSION_UUID/consent`, `/otp`, `/otp/verify`, `/activate` 순서다. 만기일 전만 가능하며 원래 OTP를 사용하지 않는다.

```json
{"approve":true,"annualRate":0.06,"reason":"교육용 연장 재심사"}
```

```json
{"agree":true,"conditionsVersion":"승인_조건_UUID"}
```

OTP 발급 응답의 challenge_id는 기존 `demo.py otp CHALLENGE_UUID`로 클립보드에만 복사한다. verify Body는 `{ "challengeId":"새_UUID", "code":"6자리" }`, activate Body는 `{ "challengeId":"새_UUID", "conditionsVersion":"승인_조건_UUID" }`다. 새 effective_maturity를 확인한다. 원 maturity_date는 감사 이력으로 보존된다.
9. 원금 0에서 고객 `POST /contracts/CONTRACT_UUID/closure`는 종료 정산 요청이다. 당일에는 REQUESTED이며 추가 인출이 422 CLOSING이다. 요청일 마감·다음 날 최종 청구·채무 정산 후 스케줄러가 CLOSED로 확정한다. 남은 이자는 GENERAL로 납부한다. `/closure` GET에서 결과와 discarded_fraction을 확인한다.

pgAdmin은 기존 승인된 전용 연결만 사용하고 다음 조회로 금융 관계를 확인한다. 기존 자료 초기화/삭제는 필요 없다.

```sql
SELECT * FROM credit.invoice_balance WHERE contract_id='CONTRACT_UUID'::uuid ORDER BY due_date;
SELECT payment_id,kind,status,normal_paid,overdue_paid,principal_paid,borrowed,principal_after,available_after,cash_after,journal_id,borrow_operation,principal_operation
FROM credit.finance_payment WHERE contract_id='CONTRACT_UUID'::uuid ORDER BY executed_at;
SELECT * FROM credit.delinquency_episode WHERE contract_id='CONTRACT_UUID'::uuid;
SELECT * FROM credit.contract_extension WHERE contract_id='CONTRACT_UUID'::uuid;
SELECT * FROM credit.contract_closure WHERE contract_id='CONTRACT_UUID'::uuid;
SELECT * FROM credit.finance_job WHERE contract_id='CONTRACT_UUID'::uuid ORDER BY business_date,job_type;
```

기존 Health 200/Readiness 503(Redis 미구성)는 유지된다. 아래 PHASE 04의 이자 엔진 미구현·상환 전 clear-priority 필수 설명은 과거 기록이며 현재 절이 우선한다. 실제 사용자 Talend UI 테스트/클립보드 조작은 사용자가 수행한다.

교육용 독립 원장만 사용한다. 실제 Fink 인증·FDS·계좌·SMS와 연결되지 않는다. 서버는 `local-demo` 프로파일과 `127.0.0.1`에서만 허용된다. 일반 프로파일은 금융 API를 제공하지 않는다. 이자 엔진이 없으므로 운영용 원금 상환을 제공하지 않는다.

## 1. Windows CMD에서 실행

저장소 루트에서 실행한다. 이미 설치된 database 전용 Python과 Java 17을 사용하며 추가 설치는 없다. 다음 명령은 기존 DB나 Redis를 기동하지 않는다.

```cmd
cd /d C:\Users\pjoo6\regular-project-2
credit-extension\database\.venv\Scripts\python.exe -B credit-extension\database\pg_runtime.py start
credit-extension\database\.venv\Scripts\python.exe -B credit-extension\database\pg_runtime.py status
credit-extension\database\.venv\Scripts\python.exe -B credit-extension\database\demo.py setup --new-session
credit-extension\database\.venv\Scripts\python.exe -B credit-extension\database\demo.py run
```

`setup --new-session`은 새 UUID 고객 2명과 승인 권한 직원 1명을 만든다. 기존 검증 데이터는 삭제하지 않는다. 이전 암호화 인증 파일은 `.local/demo-sessions/`에 보존한다. **새 세션 구성은 서버가 종료된 상태에서만 실행한다.** 같은 계정으로 이어서 실행하려면 `setup`만 사용하거나 해당 줄을 생략한다. 이미 ACTIVE 계약이 있는 고객은 새 신청이 거부된다.

기본 API 주소는 `http://127.0.0.1:18080`이다. 포트를 바꾸려면 서버 실행 전 CMD에서 `set CREDIT_API_PORT=18081`처럼 지정한다. 사용 중인 포트이면 실행 도구가 기동을 거부한다. Java jar는 이미 생성돼 있다. 새 소스를 사용해 다시 빌드할 때만 별도 빌드가 필요하다.

- `GET /health`: 200, `status=UP`, `service=credit-api`, `businessZone=Asia/Seoul`.
- `GET /health/ready`: 현재 503, `database=UP`, `redis=NOT_CONFIGURED`, `status=NOT_CONFIGURED`. 기존 공통 readiness는 DB와 Redis 모두를 요구한다. 이번 데모는 Redis를 사용하지 않으므로 이 응답을 숨기거나 200이라고 기록하지 않는다.
- 서버 로그는 Git 제외 경로 `.local/demo-server.log`에 기록한다. 요청 본문·OTP·비밀번호를 기록하지 않는다.

## 2. 고객·직원 인증과 필수 Headers

다른 CMD 창에서 필요한 비밀번호를 Windows 클립보드로 복사한다. 화면에는 실제 비밀번호가 표시되지 않는다.

```cmd
credit-extension\database\.venv\Scripts\python.exe -B credit-extension\database\demo.py credential customer
credit-extension\database\.venv\Scripts\python.exe -B credit-extension\database\demo.py credential staff
credit-extension\database\.venv\Scripts\python.exe -B credit-extension\database\demo.py credential other
```

한 번에 필요한 계정 명령 하나만 **대화형 Windows CMD**에서 실행하고 Talend의 **Basic Authentication** 비밀번호 칸에 붙여 넣는다. 클립보드 도구는 해당 콘솔의 유효한 Windows 창 핸들을 요구하며 비대화형 환경에서는 거부한다. 사용자명은 각각 `customer`, `staff`, `other`다. 계정별 비밀번호가 다르다. 비밀번호를 URL·CMD 명령 인자·공유할 요청 내보내기 파일에 넣지 않는다.

각 계정으로 `GET http://127.0.0.1:18080/api/credit/auth`를 호출한다. 200 응답의 `username`, `authority`, `csrfHeader`, `csrfToken`을 확인한다. 고객 권한은 `CREDIT_CUSTOMER`, 직원은 `CREDIT_APPROVER`다. 이 호출이 고객 인증 단계이며 JWT 발급 API는 없다.

모든 변경 요청에 해당 계정에서 받은 **같은 CSRF 값의 쿠키/헤더 쌍**을 명시적으로 넣는다.

```text
Authorization: Talend Basic Authentication에서 자동 구성
Content-Type: application/json
Cookie: XSRF-TOKEN=인증응답의_csrfToken
X-XSRF-TOKEN: 인증응답의_csrfToken
```

Basic 재인증 응답에서 쿠키가 만료될 수 있으므로 자동 쿠키 저장에만 의존하지 말고 위 두 항목을 요청마다 명시한다. 실패하면 같은 계정으로 `/auth`를 다시 호출해 새 쌍을 사용한다. 토큰을 빼면 403이다. CSRF를 비활성화한 우회 기능은 없다. 직원 요청은 직원 Basic 인증과 직원 CSRF 쌍을 사용한다. 고객 ID나 역할을 Body/임의 헤더로 전달해 권한을 얻을 수 없다.

인출·상환에는 추가로 `Idempotency-Key`가 필수다. 아래 예시는 각 거래 키를 고정하므로 응답을 잃었을 때 **같은 키·같은 Body**로 확인할 수 있다. 새 거래는 새 키를 사용한다.

## 3. 신청 → 심사 → 동의

관측은 60초 **미만**만 유효하다. 실제 FDS를 읽지 않고 아래 명령으로 이 세션의 명시적 테스트 관측 시각만 갱신한다. 제한·미확인 상태를 정상으로 바꾸지 않는다. **신청·활성화·각 신규 인출 직전에** 실행한다.

```cmd
credit-extension\database\.venv\Scripts\python.exe -B credit-extension\database\demo.py observe
```

1. 고객 `POST /api/credit/applications`

```json
{"requestedLimit":5000000,"paymentDay":15}
```

실제 확인된 응답: 200, `application_id` UUID, `status="SUBMITTED"`, `requested_limit=5000000`, `recommended_limit=5000000`, `recommended_rate=0.05`, `eligibility_observed_at`, `recommendation_reason`. 추천은 설정 한도 500만원·금리 5% 기반 교육용이며 실제 소득·신용·DSR 평가가 아니다. `application_id`를 이후 URL의 `APPLICATION_UUID` 자리에 넣는다.

2. 직원 `GET /api/credit/staff/applications` 및 `GET /api/credit/staff/applications/APPLICATION_UUID`로 추천·신청을 확인한다. 고객은 직원 API 접근 시 403이다.

3. 직원 `POST /api/credit/staff/applications/APPLICATION_UUID/decision`

```json
{"approve":true,"approvedLimit":5000000,"annualRate":0.05,"reason":"교육용 테스트 조건을 확인하여 승인"}
```

응답 200, `status="APPROVED"`, `contract_id=null`, `conditions_version` UUID. **승인만으로 계약은 활성화되지 않는다.** `annualRate=0.05`는 연 5%를 뜻한다. 승인 한도는 신청액 이하·10만원 단위, 금리는 0~0.12다. 직원 거절은 별도의 새 신청에 `{"approve":false,"reason":"교육용 심사 거절"}`을 보낸다. 같은 신청에 두 번째 결정을 보내면 409다.

4. 고객 `GET /api/credit/applications/APPLICATION_UUID/conditions`, `GET /api/credit/terms`로 승인 조건과 약관을 확인한다. `conditions_version`과 `terms_version`을 그대로 사용한다. 현재 약관 버전은 `EDU-2026-01`이며 법적 은행 약관·인증서 서명을 대체하지 않는다.

5. 고객 `POST /api/credit/applications/APPLICATION_UUID/consent`

```json
{"conditionsVersion":"승인응답의_UUID","termsVersion":"EDU-2026-01","agree":true}
```

응답 200: 동의의 회원·조건 버전·약관 버전·승인 한도·금리·납부일·동의 시각. 다른 조건 버전은 422 `TERMS_CHANGED`, `agree=false`는 400이다.

## 4. 안전한 테스트 OTP와 활성화

고객 `POST /api/credit/applications/APPLICATION_UUID/otp`를 호출한다. Body는 비우거나 `{}`로 보낸다. 응답은 200, `challenge_id`, `expires_at` **두 필드뿐**이다. 실제 SMS는 전송하지 않는다. OTP는 5분 유효·재발급 간격 30초·challenge당 잘못된 인증 최대 5회·일회 소비이며 목적/회원/신청/조건/약관 버전에 묶인다. 이는 고정 운영 정책이 아니라 로컬 검증용 설정이다.

CMD에서 응답의 challenge UUID를 넣어 클립보드로만 확인한다.

```cmd
credit-extension\database\.venv\Scripts\python.exe -B credit-extension\database\demo.py otp CHALLENGE_UUID
```

고객 `POST /api/credit/applications/APPLICATION_UUID/otp/verify`

```json
{"challengeId":"발급응답의_UUID","code":"클립보드의_6자리_코드"}
```

정상 응답은 200 `{"status":"VERIFIED"}`다. 잘못된 코드는 422 `OTP_INVALID`이며 실패 횟수는 롤백되지 않고 누적된다. 만료 `OTP_EXPIRED`, 한도 초과 `OTP_LOCKED`, 너무 빠른 재발급 `OTP_RESEND_LIMIT`도 422다. 새 challenge 발급 후 옛 challenge는 사용할 수 없다. OTP 원문은 HTTP 응답·일반 로그·DB에 저장하지 않으며 `.local/demo-otp/`의 DPAPI 암호문은 같은 Windows 사용자만 복호화한다.

`demo.py observe` 실행 직후 고객 `POST /api/credit/applications/APPLICATION_UUID/activate`

```json
{"challengeId":"검증한_UUID","conditionsVersion":"승인응답의_UUID"}
```

응답 200, `status="ACTIVATED"`, `contract_id` UUID. 계약/독립 CASH 계좌/전용 원금·예금부채 계정/OTP 소비가 같은 DB 트랜잭션으로 저장된다. 시작일은 서울 활성화일, 만기는 1년 뒤다. 이 단계에서 자격 제한이 생기면 거부하고 OTP를 소비하지 않는다. 동일 성공 활성화 요청은 같은 계약을 반환한다. `contract_id`를 아래 `CONTRACT_UUID`에 넣는다.

## 5. 인출·원금 상환 통합 시나리오

각 요청은 고객 인증과 CSRF Headers를 사용한다. 한도 조회 값은 **명목 가용 한도**이며 현재 FDS·연체·만기 자격의 승인을 뜻하지 않는다. 모든 신규 인출 직전 `demo.py observe`를 실행한다.

| 순서 | Method / URL | Idempotency-Key | Body | 실제 확인된 주요 응답 |
|---|---|---|---|---|
| 1 | POST /api/credit/contracts/CONTRACT_UUID/drawdowns | talend-draw-1 | `{"amount":3000000}` | 200, principalAfter=3000000, availableAfter=2000000, depositBalanceAfter=3000000 |
| 2 | POST /api/credit/contracts/CONTRACT_UUID/repayments | talend-repay-1 | `{"amount":1000000}` | 아래 명시적 확인 후 200, principalAfter=2000000, availableAfter=3000000, depositBalanceAfter=2000000 |
| 3 | POST /api/credit/contracts/CONTRACT_UUID/drawdowns | talend-draw-2 | `{"amount":2000000}` | 200, principalAfter=4000000, availableAfter=1000000, depositBalanceAfter=4000000 |
| 4 | POST /api/credit/contracts/CONTRACT_UUID/repayments | talend-repay-2 | `{"amount":4000000}` | 200, principalAfter=0, availableAfter=5000000, depositBalanceAfter=0 |
| 5 | GET /api/credit/contracts/CONTRACT_UUID | 없음 | 없음 | 200, status=ACTIVE, used_principal=0, available_limit=5000000 |

**2번 상환 전에** 테스트 고객의 미납 우선 채무가 없고 재원 사용이 허용된다는 fixture를 명시적으로 구성한다. 이 명령은 현재 세션 고객의 PHASE 04 활성화 계약만 허용하고 기존 확인 상태를 덮어쓰지 않는다.

```cmd
credit-extension\database\.venv\Scripts\python.exe -B credit-extension\database\demo.py clear-priority CONTRACT_UUID --confirm-no-priority-debt
```

이 확인 전에는 422 `REPAYMENT_CLEARANCE_REQUIRED`다. 이자 미구현을 미납 없음으로 추정하지 않는다. 이 명령은 교육용 독립 테스트 데이터에 대한 명시적 확인이며 실제 운영 채무 조회가 아니다.

성공 금융 응답은 `operationId`, `journalId`, `contractId`, `payoutAccountId`, `amount`, `principalAfter`, `availableAfter`, `depositBalanceAfter`, `contractVersion`, `executedAt`을 포함한다. 상환의 `payoutAccountId`는 재원 계좌 ID다. 신청/계약 SQL 조회 응답은 snake_case, 금융 결과 DTO는 camelCase다.

## 6. 조회·실패·중복 검증

- 고객: `GET /api/credit/applications`, `GET /api/credit/applications/APPLICATION_UUID`, `GET /api/credit/contracts`, `GET /api/credit/contracts/CONTRACT_UUID/available-limit`, `GET /api/credit/operations/OPERATION_UUID`.
- 직원 이력: `GET /api/credit/staff/applications/APPLICATION_UUID/reviews`.
- 1번 인출을 같은 키·Body로 다시 전송하면 **원래** operationId/잔액 snapshot이 그대로 반환되며 재지급되지 않는다. 이후 현재 잔액 조회와 원래 snapshot은 다를 수 있다.
- 성공 키에 다른 금액을 보내면 409 `IDEMPOTENCY_CONFLICT`다. 키 범위는 회원·거래 유형·키이며 인출/상환은 구분된다.
- 잘못된 금액(0·음수·소수)은 400, 한도 부족·원금 초과·현금 부족은 422다. 실패 및 확정 롤백은 키를 점유하지 않는다. 업무 거절을 무조건 자동 재시도하지 않는다.
- `other` 계정으로 위 고객 계약 GET/인출을 시도하면 403이다. 직원 API에 고객 인증을 보내도 403이며 임의 `X-Role: STAFF`는 권한이 되지 않는다.
- 인증 없는 보호 GET은 401, 유효한 인증·CSRF 없는 변경 요청은 필터 순서에 따라 403이다. 공통 오류는 `{ "code":"...", "message":"..." }`, 추적 ID는 `X-Request-Id` 응답 헤더다.
- 관측이 60초 이상이면 신규 신청/활성화/인출은 422 `ELIGIBILITY_EXPIRED`다. 실제 FDS와 분산 원자성이 해결된 것은 아니다. 서울 만기일 00:00부터 신규 인출이 제한된다.

## 7. pgAdmin 읽기 전용 확인

연결은 기존 승인된 **127.0.0.1:15432 / fink_credit_dev** 전용 계정만 사용한다. 비밀번호를 문서나 쿼리에 복사하지 않는다. 아래 `CONTRACT_UUID`를 실제 값으로 치환하며 INSERT/UPDATE/DELETE나 초기화는 필요 없다.

```sql
SELECT application_id,member_id,status,requested_limit,recommended_limit,
       approved_limit,approved_rate,conditions_version,contract_id
FROM credit.loan_application WHERE contract_id='CONTRACT_UUID'::uuid;

SELECT contract_id,status,agreed_limit,used_principal,
       agreed_limit-used_principal AS available_limit,start_date,maturity_date,version
FROM credit.loan_contract WHERE contract_id='CONTRACT_UUID'::uuid;

SELECT operation_id,operation_kind,status,amount,principal_after,available_after,
       deposit_balance_after,journal_id
FROM credit.drawdown_operation WHERE contract_id='CONTRACT_UUID'::uuid ORDER BY executed_at;

SELECT j.journal_id,j.status,sum(l.debit) AS debit,sum(l.credit) AS credit
FROM credit.drawdown_operation o JOIN credit.journal j USING(journal_id)
JOIN credit.journal_line l USING(journal_id)
WHERE o.contract_id='CONTRACT_UUID'::uuid GROUP BY j.journal_id,j.status;

SELECT c.used_principal,
 (SELECT coalesce(sum(l.debit-l.credit),0) FROM credit.journal_line l
  JOIN credit.journal j USING(journal_id)
  WHERE l.ledger_account_id=c.principal_ledger_account_id AND j.status='POSTED') AS ledger_principal,
 (SELECT coalesce(sum(l.credit-l.debit),0) FROM credit.journal_line l
  JOIN credit.journal j USING(journal_id)
  WHERE l.ledger_account_id=p.deposit_ledger_account_id AND j.status='POSTED') AS test_cash
FROM credit.loan_contract c JOIN credit.contract_payout p USING(contract_id)
WHERE c.contract_id='CONTRACT_UUID'::uuid;
```

## 8. 종료

`demo.py run`을 실행한 CMD에서 Ctrl+C로 해당 서버만 종료한다. 테스트 자료와 암호화 기록은 보존한다. 클립보드는 다음 명령으로 비운다.

```cmd
credit-extension\database\.venv\Scripts\python.exe -B credit-extension\database\demo.py clear-clipboard
```

전용 PostgreSQL까지 종료하려는 경우에만 별도로 실행한다. 기존 PostgreSQL 서비스에는 영향을 주지 않는다.

```cmd
credit-extension\database\.venv\Scripts\python.exe -B credit-extension\database\pg_runtime.py stop
```

PHASE 05 이자·연체·만기 자동 처리, 실제 인증/FDS/SMS/Redis, AI 및 화면은 미구현이다.
