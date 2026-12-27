# API 명세 — 독립 여신 서비스

## PHASE 09-5 FINAL — 기존 Fink 화면 연결

고객은 기존 `front/member-app` 로그인/JWT/Session을, 직원은 기존 `front/staff-web` 쿠키와 CSRF를 사용한다. 브라우저의 `/api` 요청은 기존 서버1 HTTP8080으로 전달하며 내부 mTLS API를 직접 호출하지 않는다. 별도 Basic 로그인이나 local-demo API를 사용하지 않는다.

추가 조회 계약:

| Method / 서버1 URL | 반환 / 사용처 |
|---|---|
| GET `/api/customer/credit/contracts/{id}` | 기존 계약 필드 + `external_account_id`, `applied_annual_rate`, `calculated_interest_total`, `effective_maturity`, `closure_status`. 계산 이력 없는 누적 이자는 null. 누적 계산 이자는 이미 납부한 금액을 포함하며 청구액/현재 채무와 다름 |
| GET `/api/customer/credit/contracts/{id}/mandates` | `[{mandate_id,state,ceiling,starts_at,ends_at}]`. PENDING은 등록 완료가 아니며 같은 mandateId로 재확인 |
| GET `/api/customer/credit/contracts/{id}/interest-credit-consent` | `{enabled:boolean}`. 자동 출금 약정과 별개인 추가 차입 동의 |
| GET `/api/staff/credit/contracts/{id}` | 실제 FINK 계약 상세. 서버가 현재 직원 권한 검증 |
| GET `/api/staff/credit/contracts/{id}/{section}` | section은 invoices/payments/transactions/rates/extensions 고정 허용 목록 |

고객 금융 화면은 POST drawdowns 또는 payments의 `{amount,requestKey,mode:"GENERAL"}` 응답 중 `intent`, `command`, `booking`을 사용한다. 인출에는 mode를 보내지 않는다. PIN 입력 전에 PREPARED command.payload의 overdue/normal/principal 충당 내역을 표시하고 funding-authorizations에 `{request:command,password}`를 전달한다. command를 재생성하거나 충당 비율을 클라이언트에서 계산하지 않는다.

최초 금융 요청 전 회원별 SharedPreferences에 contract/kind/amount/requestKey를 저장하고 응답 후 operationId를 추가한다. PIN/JWT/OTP/서명 command는 저장하지 않는다. operationId가 없으면 같은 본문·키로 요청을 복구하고, 있으면 GET funding만 수행한다. UNKNOWN/REVIEW_REQUIRED는 새 키로 대체하거나 삭제하지 않는다. CREDIT_COMMITTED는 금융 반영 완료·대사 중, RECONCILED는 대사 완료다. 둘 다 booking 증거가 있어야 완료 확인 후 복구 기록을 지울 수 있다. 회원 변경 시 기존 화면을 가리고 지연 응답을 폐기한다. 서버 예약·권한 검증은 클라이언트 저장소와 독립적으로 유지된다.

GET 분석 이력의 result는 JSON 문자열, job 상세의 result는 JSON 객체일 수 있다. 고객 앱이 둘을 해석하며 null/INSUFFICIENT/현재 연체는 위험 점수 0으로 표시하지 않는다. 실제 모델 기여도와 규칙 기반 안내를 분리한다. 확정 차기 청구가 없으면 차기 청구액은 미확정이다.

화면 분기: 신청/계약 조회 → ACTIVE 계약 대시보드 / SUBMITTED 심사 대기 / APPROVED·AGREED 약정 / REJECTED 결과·재신청 안내 / 미신청 상품 소개. CLOSED 계약은 이력으로 보존한다. 만기·미납·동결 등 실제 거래 허용 여부는 실행 시 서버가 재검증하며 UI의 ACTIVE 표시만으로 허용하지 않는다.

## PHASE 09-5 FINK 분석 및 로컬 통신 경계

기존 고객 JWT 경계에서 POST `/api/customer/credit/contracts/{contractId}/analyses`를 제공한다. Body는 `{"asOf":"YYYY-MM-DD","requestKey":"customer-analysis-1"}`이며 회원ID/특징/정상 상태를 받지 않는다. 서버1 고정 허용 목록과 mTLS로 `/internal/fink/credit/customer/contracts/{id}/analyses`에 전달한다. GET `/api/customer/credit/analyses/{jobId}` 및 기존 GET `/api/customer/credit/contracts/{id}/analyses`로 본인 결과/이력을 조회한다. 타인 결과는403, 잘못된 계약/날짜/요청키는 거부한다. 동일 키의 같은 요청은 기존 job_id를 사용한다.

응답은 기존 분석 job 형식(job_id,contract_id,as_of,status,result,error_code 등)을 재사용한다. SUCCEEDED이더라도 result.band=INSUFFICIENT/CURRENT_OVERDUE와 score=null이면 정상 위험0%가 아니다. 모델 버전과 summary의 관측 기간/데이터 충분성/개인화 설명을 함께 표시한다. 모델 서버 장애는 FAILED/result=null/error_code=ANALYSIS_SERVICE_UNAVAILABLE이며 금융 원장/예약/금리/승인을 변경하지 않는다. FINK는 현재 명시적 `CREDIT_ANALYSIS_TRANSPORT=direct-local`만 지원하며 미구성은503이다. Basic/로컬 demo principal을 운영 인증으로 사용하지 않는다.

V028은 analysis_job의 회원FK를 공통 party로 확장하고 FINK 확정 booking의 실제 인출·상환 건수/금액·이자 납부/미납과 기간별 연체를 조회한다. 기존 TEST snapshot은 보존한다. 실제 은행 전체 입출금 이력은 snapshot에 없으므로 cash_in/out을 null로 남기고 scope=FINK_EXTERNAL_ACCOUNT_FLOWS_UNAVAILABLE로 표시한다. 이를0원 소득이나 독립 테스트 예금으로 대체하지 않는다. 기존 모델의 결측 중앙값 처리·특징 순서·60일 기준을 그대로 사용하며 재학습하지 않았다. 신규 고객은 실제 모델 응답의 이력 부족·null 점수를 저장한다. V028 개발 DB 적용은 아직 승인되지 않아 미적용이며, 개발 DB에서 새 FINK 분석을 쓰기 전에 별도 승인이 필요하다.

서버1의 opt-in `credit.local-http.enabled=true`는 기본 HTTPS/mTLS 리스너와 별도 루프백 HTTP8080을 구성한다. 기본 리스너는 예:18443, `server.address=127.0.0.1`, SSL bundle/`client-auth=need`, forward-headers-strategy=none이 필수다. HTTP 내부 `/internal/credit-platform/**`는 인증서 속성이 있어도401이며 브라우저의 기존 JWT·직원 쿠키/CSRF 경계는 유지한다. credit.platform.url은 이 HTTPS 포트로 향하고, 브라우저 프록시는 기존 HTTP8080을 사용한다. 운영 설정이나 인증서 검증을 해제하는 옵션이 아니다.

## PHASE 09-4G-2/G-3/H 최신 금융 연결 (아래 과거 기록보다 우선)

현재 FINK 경로는 서버1의 기존 고객 JWT/직원 쿠키·CSRF → 서버1 고정 허용 목록 → 실제 mTLS credit API → 영속 승인/예약 → 서버1 → 은행 mTLS 경로다. local-demo의 Basic·테스트 예금·TEST_FIXTURE로 실제 고객을 대체하지 않는다. 새 개발 DB migration과 은행 SQL의 실제 DB2 적용은 별도 승인 전이며, 기본 설정은 비활성이다. 아래 이전 단계의 “활성화/Bank/Booking/자동 납부 미구현” 문장은 당시 이력이다.

고객 경로의 접두사는 `/api/customer/credit`, 직원은 `/api/staff/credit`다. 고객이 회원·계좌·직급을 임의 지정하는 인증 API는 없다. 아래 UUID는 서버 응답에서 받은 본인 식별자다.

| Method·경로 | 요청/결과와 보호 |
|---|---|
| POST `/contracts/{id}/activate` | `{challengeId,conditionsVersion}`. 실제 회원/소유 계좌/ACTIVE lifecycle/credential/최신 제한·연락처 proof/직원 승인/약관/목적 OTP를 검사하고 실제 시작일·금융 계정을 같은 credit 트랜잭션으로 확정 |
| POST `/contracts/{id}/drawdowns` | `{amount,requestKey}`. 정수 원화·최신 자격·남은 한도 예약. 즉시 지급 성공이 아니라 `intent`, 서명된 `command`, `bankStatus`, `booking`을 반환 |
| POST `/contracts/{id}/payments` | `{amount,requestKey,mode:"GENERAL"}`. 연체이자→일반이자→원금의 영속 충당 예약. PRINCIPAL 등 다른 mode/kind는422 `GENERAL_REPAYMENT_CONSENT_REQUIRED`. 원금 충당만 한도 복원 |
| POST `/contracts/{id}/funding-authorizations` | `{request: 반환된 command,password: 계좌 비밀번호}`. 실제 은행의 기존 PIN 검증에 요청 전체/credential/5분 이내 위임을 결합. 성공 후 credit auth_ready 확인. 비밀번호 저장·재생 없음 |
| GET `/funding/{operationId}` | 소유권 확인 후 영속 상태·원 요청번호·은행 상태·확정 충당/분개 조회. HTTP200/은행 성공만으로 금융 완료를 판단하지 않음 |
| GET `/contracts/{id}/transactions`, `/payments`, `/invoices`, `/rates`, `/daily-interest` | 실제 FINK intent/booking/청구 잔액/금리/일별 이자. TEST 거래 표나 독립 예금 잔액을 실제 계좌로 표시하지 않음 |
| POST `/contracts/{id}/mandates` | `{mandateId,ceiling,password}`. 계약 이자만의 출금 약정. 계약 기간/고객 상한/조건 버전/credential 및 실제 은행 계좌 인증에 결합 |
| POST `/contracts/{id}/mandates/{mandateId}/revoke` | credit에서 신규 실행을 먼저 차단하고 서명된 은행 철회 요청. 이미 확정된 결과의 조회·복구는 유지 |
| POST `/contracts/{id}/interest-credit-consent` | `{agree:true 또는 false}`. 출금 약정과 별개인 INTEREST_CREDIT_V1 추가 차입 동의 이력 |
| GET·POST `/contracts/{id}/extensions`, GET `/extensions/{id}` | 실제 소유 계약의 연장 조회/신청/상세. 기존 채무·만기·제한·진행 중 금융 예약 확인 |
| POST `/extensions/{id}/consents` | `{conditionsVersion,agree:true}`. 승인 금리/기존·새 만기/CV 고정 |
| POST `/extensions/{id}/otp/challenges`, `/otp/verify` | 발급 body 없음, 검증 `{challengeId,code}`. FINK_CREDIT_EXTENSION 목적/현재 연락처/5분/실패5회/재발송30초/일회성. 실제 SMS 미구성 시503, 번호를 응답·로그에 노출하지 않음 |
| POST `/extensions/{id}/apply` | `{conditionsVersion,challengeId}`. 기존 이력을 보존하고 미래 적용 금리/연장 이력 추가. 기존 출금 약정을 해제하므로 새 기간·조건에 재동의/계좌 인증 필요 |
| POST `/contracts/{id}/closure` | 종료 요청. 원금0만으로 종료하지 않고 최종 업무일 이자·청구·모든 채무 및 미확정 금융 의무를 정산한 뒤 CLOSED |
| POST 직원 `/extensions/{id}/decision` | `{approve,annualRate,reason}`. 서버1 현재 DB의 팀장 권한·체험 계정 차단 유지 |
| POST 직원 `/funding/{operationId}/recover` | `{reason}`. 팀장만 은행 결과를 **조회**하여 확인된 성공의 로컬 복구·대사. 고객 전달 proof/새 은행 POST/예약 강제 해제 없음. 미확정은503 유지 |

은행 `/lookup`은 NOT_FOUND(미등록), NOT_EXECUTED(승인/인증만 등록·실행 없음), UNKNOWN(실행 중 또는 미확정), SUCCEEDED를 구분한다. PREPARED만 NOT_FOUND/NOT_EXECUTED 확인 후 REMOTE_UNKNOWN을 먼저 커밋하고 최초 POST할 수 있다. REMOTE_UNKNOWN은 NOT_EXECUTED라도 맹목 재전송하지 않는다. 은행 실행 응답의 proof=null은 미커밋 결과이므로 commit 이후 lookup의 BANK_RESULT 서명 증거만 Booking에 사용한다. CREDIT_APPROVAL/BANK_AUTH/BANK_RESULT 키를 분리하며 서버1 mTLS 자체를 지급 승인 원본으로 취급하지 않는다.

V024~V027은 immutable command·충당 snapshot·원장/예약 연결·내부 fencing·정확한 OLD/NEW transaction context·완료 분개 제약을 추가한다. Booking은 서명/approvalHash/소유권/금액/입출금 leg/current lease를 재확인한 **한 credit 트랜잭션**에서 영수증·별도 대출/납부 분개·원금·청구 충당·예약 소비·CREDIT_COMMITTED를 확정한다. 후속 은행 조회/대사로 RECONCILED가 된다. DB2와 credit commit은 분리되며 응답 유실/로컬 rollback 시 영속 요청번호와 HELD 예약을 유지한다. 3회 처리·대사 상한을 넘으면 REVIEW_REQUIRED이며, 확인된 은행 성공만 팀장 복구할 수 있다.

FinanceJobs는 TEST 경로를 보존하고 FINK는 실제 은행 어댑터로 분기한다. 누락 날짜를 순서대로 복구한 뒤00:10 청구·09:00 현금 우선 납부/매일 재시도·미납/만기·금리 재검토 알림을 처리한다. 동일 계약의 수동/자동 납부는 공통 채무 예약을 사용한다. 이전 UNKNOWN/HELD가 있으면 새 출금 및 과거 일 마감을 보류한다. 부분 납부와 기술적 미확정은 구분한다. 추가 차입에는 별도 동의·최신 인출 자격·한도 예약이 필요하다. 동결 자금·기한이 지난 약정은 사용하지 않는다.

기동 조건: credit의 `fink-bridge`, `credit.funding.enabled`, `credit.platform.enabled` 및 실제 mTLS bundle/고정 서버1 URL. 자동 worker/job은 별도 `credit.funding.worker-enabled=true`다. 은행은 `fink.ledger.credit.enabled`와 별도 BANK_AUTH 키 설정, credit/은행 DB에는 제한된 승인·결과 검증 키 provisioning이 필요하다. 연락처 HMAC·OTP pepper는 별도 비밀이다. 키·비밀번호는 코드/명령 예시/Git에 넣지 않는다. 실제 SMS는 여전히 별도 승인 전 비활성이다.

검증 상태와 한계의 최신 수치는 [PROGRESS.md](PROGRESS.md)를 따른다. 실제 세 Spring/mTLS/양쪽 임시 DB와 JVM 재시작 검증은 실제 운영 회원 로그인·직원 DB·FDS 원본·Redis/PIN·SMS·운영 인증서 검증과 다르다. DB1 제한 관측→DB2 실행 사이 분산 경쟁은 남으며60초/mTLS만으로 해결됐다고 보지 않는다.

## PHASE 09-4G 초기 부분 구현 경계 — 과거 기록

서버1의 기존 회원·직원 인증/계약 조회·약정 및 SMS 중계는 이미 구현돼 있다. 이번 변경은 은행 자금 전용 경로를 추가한다. 기본 설정은 비활성이며 기존 Fink 서비스 기동에 필수 의존성을 추가하지 않는다. 다음 경로의 격리 검증 성공은 실제 고객 계약의 전체 자금 통합 완료를 뜻하지 않는다.

| 경계 | Method·URL | 검증 및 현재 상태 |
|---|---|---|
| 고객 → 서버1 | POST `/api/customer/credit/contracts/{id}/funding-authorizations` | 기존 고객 JWT, credit identity·계약 소유권, 서명된 요청, 계좌 비밀번호 검증 위임. Body `request`와 `password`; 비밀번호는 저장·로그 출력하지 않음 |
| credit → 서버1 | POST `/internal/credit-platform/funding/execute`, `/lookup` | 기존 credit 전용 X509/mTLS 경계. 범용 URL 프록시 아님 |
| 서버1 → 은행 | POST `/internal/ledger/credit/execute`, `/lookup`, `/authorizations` | 기존 서버1 인증서와 서버 신원 검증, 별도 credit 승인 HMAC·은행 인증 위임. 설정 `fink.ledger.credit.enabled=true`가 필요 |
| 서버1 → 은행 | GET `/internal/ledger/credit/accounts/{member}/{account}/state` | 소유자·현재 회원 상태 확인. lifecycle/credential UUID 조회이며 계좌 존재로 ACTIVE 추정하지 않음 |
| 서버1 → 은행 | POST `/internal/ledger/credit/mandates`, `/mandates/revoke` | 계약 이자만의 출금 약정·원본 서명·계좌 인증 및 철회. **서버1 고객용 약정/철회 경로는 아직 미구현** |

자금 승인 wire body는 `payload`(문자열 필드 Map), `signatureBase64`, `keyId`다. canonical 순서는 operationId/contractId/partyId/memberId/accountId/requestNo/kind/amount/overdue/normal/principal/borrowLimit/expiresEpoch/conditionsVersion/reservationVersion/observedEpoch/mandateId이며 `FINK-FUNDING-V1` 접두사와 `|` 구분자를 사용한다. 신뢰 키는 별도 provisioning 대상이며 브라우저가 임의 승인 본문을 만들 수 있다는 뜻이 아니다. 실제 credit 예약을 원본으로 하는 명령 생성은 아직 연결 전이다.

은행 결과는 operationId/contractId/partyId/memberId/accountId/requestNo/kind/status/cashUsed/borrowed/paid/balanceAfter/occurredAt/legs와 proof다. legs는 CREDIT/DEBIT별 영속 request_no·tx_no·amount다. `occurredAt`은 결과 기록 시각이며 양 DB의 분산 commit 시각이 아니다. `/lookup`은 NOT_FOUND, UNKNOWN, SUCCEEDED와 result를 반환한다. 확정 거래가 없는 업무 오류/통신 오류를 성공으로 반환하지 않는다.

proof는 원본 payload 문자열·signatureBase64·keyId이며 은행의 **별도 BANK_RESULT 키**로 서명한다. 원본 결과 INSERT와 같은 트랜잭션에는 proof=null, commit 이후 재조회에서만 발급된다. 실행 응답만으로 credit 기장을 확정해서는 안 된다. 신규 V023은 서명·회원/계좌/금액/방향/하위 원장 참조·현재 lease를 검증해 증거만 불변 보관하고 HELD 예약을 유지한다. V023 자체는 금융 기장·채무 충당·성공 처리를 하지 않는다. 현재 V021의 DRAW/원금 전용 REPAY만 수신 가능하며, 은행의 AUTO_INTEREST/이자 포함 일반 상환을 기존 REPAY로 오용하지 않는다. 승인 원본 예약/충당과 receipt.approvalHash의 결합은 후속 Booking 구현에 남아 있다.

V022 연락처 바인딩과 V023 결과 보관은 새 임시 PostgreSQL에서만 검증했고 개발 DB에는 적용하지 않았다. 실제 FINK ACTIVE 전환, credit Bank/Booking, 일반 상환의 이자 우선 충당, FinanceJobs FINK 자동 출금 및 양쪽 원장 대사는 아직 미완료이므로 기존 차단을 유지한다. TEST 재원과 테스트 OTP를 실제 고객에 연결하지 않는다.

## PHASE 09-4C 내부 약정 경계와 미구성 기능

새 fink-bridge 내부 약정 API는 `/internal/fink/credit/customer/applications/{id}` 아래 GET `/terms`, POST `/consents` (conditionsVersion/termsVersion/agree), POST `/otp/challenges`, POST `/otp/verify` (challengeId/code)다. 기존 mTLS·인증 문맥·본인 소유권을 유지한다. 인증번호는 응답하지 않는다. 검증 실패는 422, 소유권 거절은 403, 전송/설정 미구성은 503이며 오류는 `{code,message}`다. 서버1의 현재 허용 목록에는 새 경로를 아직 추가하지 않았으므로 기존 배포에서 호출 가능하다고 표현하지 않는다.

예정 서버1 backchannel은 GET `/internal/credit-platform/customers/{memberSubject}`, POST `/internal/credit-platform/agreements/sms` 두 고정 경로다. 실제 서버1 endpoint는 미구현·승인 대기이며 현재 client는 기본 비활성이다. 실제 SMS·계약 활성화·자금 실행 API를 열지 않았다. V020/V021은 임시 DB에서만 검증했다. 자금 Worker는 내부 프로토콜이며 공개 실행 API가 아니다. 자세한 요청 경계·검증/모의 구분은 [PHASE094CD_UI.md](PHASE094CD_UI.md)를 따른다.

## PHASE 09-4B 기존 인증 기반 경로

서버1 `/api/customer/credit`, `/api/staff/credit`의 허용 목록 금융 프록시, `/platform` snapshot, 실제 회원용 신청·조회·팀장 심사·AGREEMENT_PENDING 계약 경로는 [PHASE094B_INTEGRATION.md](PHASE094B_INTEGRATION.md)의 API 표를 따른다. 내부는 직접 mTLS `/internal/fink/credit`다. 실제 계좌 lifecycle 미확인/SMS·자금 미구성 시 차단하며 V018/V019 개발 DB 미적용이다. 이는 아래 local-demo API를 운영에 개방한 것이 아니다. 잠정 날짜는 dates_provisional=true이며 실제 약정 시작일로 표시하지 않는다.

## PHASE 06·07 현재 분석 API (이하 부분 구현 기록보다 우선)

분석은 기존 local-demo Basic·CSRF·{code,message}·X-Request-Id를 유지한다. 모델 서비스는 내부 Bearer, Worker callback은 별도 CREDIT_ANALYSIS_WORKER 역할이다. 고객/직원은 worker 권한을 얻을 수 없고 worker는 금융 고객 경로에 접근할 수 없다. 요청에 고객ID/특징/위험 정상 플래그를 받지 않고 검증된 주체와 SQL snapshot을 사용한다. 금융 transaction과 분석 HTTP/작업 transaction은 분리한다.

| 주체 | Method·URL (앞에 /api/credit) | 의미 |
|---|---|---|
| 고객 | POST /contracts/{id}/analyses | Body asOf + Idempotency-Key. 실제 source snapshot으로 생성/직접 처리 |
| 고객 | GET /contracts/{id}/analyses | 최근100개 요청/결과 이력 |
| 고객 | GET /analyses/{id} | 본인 작업 상태/결과 |
| 고객 | POST /analyses/{id}/retry | frozen snapshot으로 최대3회 재시도/queue 재발행 |
| 고객 | GET /contracts/{id}/analysis/latest | 생성 순 최신 요청과 cutoff 순 최신 성공을 별도 반환 |
| 고객 | GET /contracts/{id}/report | 위 최신 정보의 리포트 경계 |
| 직원 | POST /staff/contracts/{id}/analyses | 해당 고객 요청, asOf/Idempotency-Key 필요 |
| 직원 | GET /staff/contracts/{id}/analyses | 해당 고객 이력/설명/데이터 충분성 |
| 직원 | GET /staff/analyses?band=HIGH | 활성 계약의 최신 성공만 band로 필터. band 생략 시 최근200개 모든 작업 상태 |
| 직원 | GET /staff/analysis/model | 교육용 모델 버전/전체 평가 지표 |
| 내부 Worker | POST /analysis-worker/jobs/{id}/claim | 토큰·최소 금융 snapshot. 고객/직원은403 |
| 내부 Worker | POST /analysis-worker/jobs/{id}/complete | leaseToken/result 또는 errorCode. 저장 후만ACK |

요청 예: `POST http://127.0.0.1:18080/api/credit/contracts/CONTRACT_UUID/analyses`, Headers는 기존 고객 Basic 및 CSRF 쌍, `Idempotency-Key: analysis-demo-1`, Body `{"asOf":"YYYY-MM-DD"}`(계약 관측일~오늘). 직원은 직원 Basic/CSRF로 staff 경로를 사용한다. 미래 날짜400, 같은 키의 다른 계약/기준일409, 타인403이다. 같은 키·같은 기준일은 같은 frozen snapshot/작업을 반환한다. 현재 금융 데이터로 갱신하려면 새 키를 사용한다. 미래에 들어온 거래/검토/연장 정보를 기존 작업 retry에 섞지 않는다.

작업 응답 필드: job_id, member_id, contract_id, as_of, cutoff, status(PENDING/RUNNING/SUCCEEDED/FAILED), attempts, model_version, band, error_code, created_at/completed_at, result. snapshot/lease_token은 고객·직원 응답에서 제외한다. direct-local도 요청이 접수되면200 작업 상태를 반환할 수 있으므로 **200만으로 분석 성공을 판단하지 말고 SUCCEEDED/result를 확인**한다. 모델 장애는 FAILED/result=null이며 금융 기능을 막지 않는다.

result 필드: analysis_id(작업ID), contract_id, as_of, model_version, observed_days, score, band, scope, features, summary, report, created_at. report.daily에는 원금/한도/소진율·실제 거래 건수·현금/이자, report.monthly에는 원금 평균/말잔액·소진율 평균/최대·기간 합계가 있다. gross_cash_*는 총원장 흐름, cash_*는 알려진 대출/상환을 제외한 미분류 흐름이다. report.context에는 당시 알려진 예정 납부일/관측 cutoff·확정 미납 총액을 표시하며 차기 미확정 금액은 null이다. 현재 원금/소진율·기간 통계는 features에서도 조회한다.

summary.guidance는 실제 관측 규칙 안내, risk_factors는 개인 표준화 특징×회귀계수의 signed log-odds 기여도다. direction으로 증가/감소를 구분하며 계수 자체/SHAP/인과라고 표시하지 않는다. summary.data_sufficiency/feature_coverage와 모델의 합성 전용 scope를 화면에서 함께 표시한다. 60일 미만은 INSUFFICIENT/score=null, 현재 연체는 CURRENT_OVERDUE/score=null이다. LOW/MEDIUM/HIGH는 교육용 구간이며 실고객 연체 확률이 아니다.

latest/report 응답은 `{latest_request: 작업 또는 null, latest_success: 작업 또는 null}`이다. 과거 기준일의 백테스트를 나중에 요청해도 더 최신 금융 cutoff의 성공 결과를 덮어 표시하지 않는다. 새 요청 실패 시 이전 성공은 별도로 남아 있으므로 기준일·모델 버전·최신 요청 실패를 함께 표시해야 한다. 요청 이력/모델 참고정보를 Flutter·React 화면에 연결할 수 있지만 이번 단계에서 화면은 만들지 않았다.

실행 및 모델 재현은 ML_DESIGN.md의 CMD 절을 따른다. FastAPI는127.0.0.1:18000의 /v1/model, /v1/analyze이며 최소32자 서비스 Bearer/명시적 로컬 direct 설정이 없으면 거부한다. Python에는 DB 계정이 없다. 실제 Redis는 미검증이며 default는 direct-local이다.

FastAPI 분석 Body는 contract_id/as_of/maturity/current_overdue/최대90개 일별 records 및 선택 context다. 미래 행·중복일·금액/유형/범위 오류를 거부하며 일반 고객이 내부 모델 인증값을 갖도록 하지 않는다. 로컬 고객/직원 인증·CSRF·계약 생성 절차는 [TALEND_LOCAL_DEMO.md](TALEND_LOCAL_DEMO.md)를 재사용하고 두 서버 기동은 [ML_DESIGN.md](ML_DESIGN.md)의 analysis_demo.py run을 사용한다. 모델 파일은 별도 재생성해야 한다.

## PHASE 05 현재 확장 (local-demo 전용)

현재 기준은 V009~V015 금융 엔진이다. 아래 PHASE 04 표는 유지되는 경로의 이력이며 다음 변경이 우선한다. 운영 JWT/FDS/SMS/Redis 연동은 여전히 없고 일반 프로파일은 거부한다. 같은 Basic·고객/직원 분리·CSRF 쌍·{code,message}·X-Request-Id를 사용한다.

- 기존 `GET /contracts/{id}`와 `/available-limit`는 실제 청구 채무·금리·연체 이력을 포함한다. `maturity_date`·`annual_rate`는 원 계약값, `effective_maturity`·`current_rate`는 연장/변경을 반영한 값이다. 한도는 명목 값이다.
- 기존 `POST /contracts/{id}/repayments`는 실제 독립 이자 채무를 검사하는 PRINCIPAL 경로다. `demo.py clear-priority`는 필요 없고 승인 근거로 사용하지 않는다. 우선 채무가 있으면 422 PRIORITY_DEBT_PRESENT로 거절하고 GENERAL 재동의를 요구한다. 원래 성공 키 재조회 및 과거 PHASE 04 성공 키도 복구한다.
- 새 `POST /contracts/{id}/payments`: `{amount: 정수, mode: GENERAL 또는 PRINCIPAL}`와 Idempotency-Key. 정상/연체 이자 충당·원금 충당·남은 원금/한도/현금이 snapshot으로 반환된다. 새 응답은 finance_payment의 snake_case이며 기존 repayments는 principalAfter/availableAfter/depositBalanceAfter/operationId 별칭도 유지한다. GET /operations/{id}는 두 종류 성공 결과를 소유 확인 후 조회한다.
- `POST /contracts/{id}/payment-preview`는 같은 Body로 우선 충당 예상값과 binding=false를 반환한다. 실제 잠금 후 조건이 달라질 수 있다.
- 조회/요청 직전 누락 마감·청구를 복구할 수 있으나 조회는 현금을 차감하지 않는다. 불완전 복구는 RECOVERY_REQUIRED/BILLING_BLOCKED로 제한한다. 목록/특징은 최대 200/400건의 경계이며 무제한 추출 API가 아니다.
- 분개/충당/원금 변경은 한 transaction이며 업무 거절/롤백은 금융 키를 점유하지 않는다. AUTO는 계약·실행일 키로 하루 한 번(09:00 이후) 처리하며 재고갈/무채무의 NO_FUNDS는 금융 차감 실패가 아니라 0원 실행 결과다. 다음 날 새 업무로 재확인한다.
- 지연 청구는 LATE_BILLING_REVIEW로 자동 징수/연체 판정을 보류하고 추가 인출도 검토 전 제한한다. 직원 검토 후 revisedDue는 미래 날짜다. 새 에러 CLOSING/DELINQUENT/BILLING_REVIEW_REQUIRED/BILLING_BLOCKED/CLOSURE_OBLIGATIONS/EXTENSION_NOT_ELIGIBLE는 422이며 SQL 상세는 반환하지 않는다.

다음 표의 경로 앞에는 모두 `/api/credit`가 붙는다. 고객 경로는 CREDIT_CUSTOMER, `/staff`는 CREDIT_APPROVER이며 금리/결정/검토 함수는 DB 직원 권한도 확인한다.

<!-- PHASE05_ROUTES_BEGIN -->
| Method | URL |
|---|---|
| GET | /api/credit/contracts/{id}/finance |
| GET | /api/credit/contracts/{id}/rates |
| GET | /api/credit/contracts/{id}/invoices |
| GET | /api/credit/contracts/{id}/payments |
| GET | /api/credit/contracts/{id}/daily-interest |
| GET | /api/credit/contracts/{id}/features |
| GET | /api/credit/contracts/{id}/transactions |
| GET | /api/credit/contracts/{id}/interest-estimate |
| POST | /api/credit/contracts/{id}/interest-credit-consent |
| POST | /api/credit/contracts/{id}/payments |
| POST | /api/credit/contracts/{id}/payment-preview |
| POST | /api/credit/contracts/{id}/extensions |
| GET | /api/credit/contracts/{id}/extensions |
| POST | /api/credit/extensions/{id}/consent |
| POST | /api/credit/extensions/{id}/otp |
| POST | /api/credit/extensions/{id}/otp/verify |
| POST | /api/credit/extensions/{id}/activate |
| POST | /api/credit/contracts/{id}/closure |
| GET | /api/credit/contracts/{id}/closure |
| GET | /api/credit/staff/contracts |
| GET | /api/credit/staff/contracts/{id}/invoices |
| GET | /api/credit/staff/contracts/{id}/payments |
| GET | /api/credit/staff/contracts/{id}/rates |
| GET | /api/credit/staff/contracts/{id}/finance |
| GET | /api/credit/staff/extensions |
| POST | /api/credit/staff/extensions/{id}/decision |
| POST | /api/credit/staff/contracts/{id}/rates |
| POST | /api/credit/staff/invoices/{id}/review |
| GET | /api/credit/staff/finance/jobs |
| POST | /api/credit/staff/finance/jobs/run |
| POST | /api/credit/staff/contracts/{id}/jobs/requeue |
| GET | /api/credit/staff/finance/notifications |
| POST | /api/credit/staff/contracts/{id}/auto-payment |
<!-- PHASE05_ROUTES_END -->

연장 순서는 신청→직원 결정→**결정 응답의 새 conditions_version** 확인→agree=true 동의→OTP 발급/검증→activate다. OTP 목적은 CREDIT_EXTENSION이며 원 계약 OTP를 재사용할 수 없다. 계약 만기일 전까지 재자격 검증 후 1년 연장하고 원 만기를 덮어쓰지 않는다. 만기 경과 후 연장은 자동 허용하지 않는다.

종료 요청은 원금이 0이어야 하고 추가 인출을 즉시 제한한다. 요청일 마감 원금으로 이자를 확정한 다음 날 이후 최종 청구/채무 정산을 끝내면 CLOSED다. 당일 요청에 즉시 CLOSED를 약속하지 않는다. 폐기한 최종 원 미만 잔여는 종료 이력에 보존한다.

직접 테스트 상세와 JSON은 [TALEND_LOCAL_DEMO.md](TALEND_LOCAL_DEMO.md)의 PHASE 05 절을 따른다.

현재 구현은 **local-demo 전용** `/api/credit` 경로다. 실제 Fink JWT·고객 DB·FDS·SMS와 연결되지 않는다. 일반 프로파일의 SecurityConfiguration은 기존 차단을 유지한다. 아래 현재 명세가 이후 보존된 PHASE 02~03 설계 기록보다 우선한다. 직접 실행은 [TALEND_LOCAL_DEMO.md](TALEND_LOCAL_DEMO.md)를 따른다.

## 현재 인증·응답 계약

- 루프백 127.0.0.1:18080, 명시적 local-demo/전용 DB/테스트 주체/환경 opt-in이 모두 필요하다. 다른 프로파일과 혼합하면 기동을 거부한다.
- HTTP Basic의 서버 설정 계정으로만 인증한다. 고객 CREDIT_CUSTOMER, 직원 CREDIT_APPROVER다. Body의 회원·계좌·직원 권한이나 X-Role 같은 임의 헤더를 신뢰하지 않는다.
- GET `/api/credit/auth`에서 계정별 CSRF 값을 받은 후 변경 요청마다 `Cookie: XSRF-TOKEN=값` 및 `X-XSRF-TOKEN: 값`을 함께 전송한다. CSRF는 활성 상태다. 쿠키가 재인증 응답에서 만료될 수 있으므로 Talend에서는 쌍을 명시한다.
- 오류 `{code,message}`와 서버 생성 `X-Request-Id`를 유지한다. 성공 신청/계약 조회는 snake_case, 금융 결과 DTO는 camelCase다. 일반 응답 봉투를 새로 만들지 않았다.
- JSON 금액은 정수 원화이며 BigDecimal로 처리한다. 금리는 소수 비율(0.05=5%)이다. 날짜는 YYYY-MM-DD, 시각은 UTC ISO-8601이며 업무일은 Asia/Seoul이다.
- 인출·상환만 `Idempotency-Key`를 요구한다. 회원·거래 유형·키 범위다. 동일 성공 재요청은 소유 확인 후 원래 snapshot을 반환한다. 다른 내용은 409이며 실패/확정 롤백은 키를 점유하지 않는다. 금융 POST 성공 응답은 현재 200이다.

## 현재 고객 API (CREDIT_CUSTOMER)

| Method·경로 | 입력 / 실제 동작 |
|---|---|
| GET /api/credit/auth | 인증 사용자명·권한·CSRF header/token. 고객·직원 공통 |
| GET /api/credit/terms | 현재 활성 교육용 약관 버전·본문 |
| POST /api/credit/applications | requestedLimit, paymentDay → SUBMITTED 신청·자격 관측 시각·추천 조건·근거 |
| GET /api/credit/applications | 본인 최신 신청 200건 이내 |
| GET /api/credit/applications/{id} | 본인 신청 및 심사/약정 상태 |
| GET /api/credit/applications/{id}/conditions | 승인 조건과 conditions_version; 미승인은 409 |
| POST /api/credit/applications/{id}/consent | conditionsVersion, termsVersion, agree=true → 조건 snapshot 동의 |
| POST /api/credit/applications/{id}/otp | 빈 Body 가능 → challenge_id, expires_at만 반환. 코드/해시 미노출 |
| POST /api/credit/applications/{id}/otp/verify | challengeId, code → VERIFIED. 실패 횟수는 commit 후 오류 응답 |
| POST /api/credit/applications/{id}/activate | challengeId, conditionsVersion → OTP 소비·계약/계좌 생성·ACTIVATED; 자격 재검증 |
| GET /api/credit/contracts | 본인 계약과 available_limit |
| GET /api/credit/contracts/{id} | 소유 확인·계약 상세·원금·명목 가용 한도 |
| GET /api/credit/contracts/{id}/available-limit | 같은 소유 확인 및 상세 조회. 명목 한도는 인출 자격 승인이 아님 |
| POST /api/credit/contracts/{id}/drawdowns | amount + Idempotency-Key → 기존 DrawdownService |
| POST /api/credit/contracts/{id}/repayments | amount + Idempotency-Key → 기존 RepaymentService. 별도 명시적 테스트 우선 채무/재원 확인 필수 |
| GET /api/credit/operations/{id} | 본인 SUCCEEDED 거래 결과만 조회; 타인/미존재는 404 |

금융 결과 필드는 operationId, journalId, contractId, payoutAccountId, amount, principalAfter, availableAfter, depositBalanceAfter, contractVersion, executedAt이다. 계약 원금 0원만으로 종료하지 않는다. 지급/재원 계좌는 서버 내부 연결로 결정한다.

## 현재 직원 API (CREDIT_APPROVER)

| Method·경로 | 입력 / 실제 동작 |
|---|---|
| GET /api/credit/staff/applications | 최근 신청 200건 이내 |
| GET /api/credit/staff/applications/{id} | 신청·자격 관측·추천·결정 상세 |
| GET /api/credit/staff/applications/{id}/reviews | 불변 심사 이력 |
| POST /api/credit/staff/applications/{id}/decision | approve, approvedLimit, annualRate, reason → 승인/거절; 직원 DB 역할·can_approve도 확인 |

승인 금액은 테스트 범위에서 신청액 이하·50만~3000만·10만원 단위, 금리는 0~0.12다. 결정은 SUBMITTED에서 한 번만 가능하며 사유가 필수다. 승인 결과는 조건 버전을 생성하지만 계약을 활성화하지 않는다. 추천은 교육용 설정이며 직원 최종 결정과 다르다.

## 현재 오류·검증

| 상황 | HTTP / code |
|---|---|
| 미인증 보호 GET / 잘못된 Basic | 401 UNAUTHORIZED |
| 고객의 직원 경로 / 타인 계약 / CSRF 누락 | 403 FORBIDDEN 또는 금융 소유 오류 CONTRACT_OWNER_MISMATCH |
| Bean Validation·잘못된 JSON·UUID·헤더 누락·신청 DB CHECK | 400 INVALID_INPUT |
| 잘못된 인출/상환 금액·키 | 400 INVALID_DRAWDOWN_AMOUNT / INVALID_REPAYMENT_AMOUNT / INVALID_IDEMPOTENCY_KEY |
| 본인 조회 대상 없음 | 404 APPLICATION_NOT_FOUND / CONTRACT_NOT_FOUND. 현재 거래 조회 미존재도 store의 APPLICATION_NOT_FOUND 사용 |
| 중복 신청·활성 계약·중복 결정·미승인 조건 조회 | 409 OPEN_APPLICATION_EXISTS / ACTIVE_CONTRACT_EXISTS / APPLICATION_STATE_CONFLICT |
| 성공 멱등키 내용 충돌 | 409 IDEMPOTENCY_CONFLICT |
| 제한·미확인·60초 이상 | 422 ELIGIBILITY_RESTRICTED / ELIGIBILITY_UNKNOWN / ELIGIBILITY_EXPIRED |
| 동의 조건 불일치 / OTP 필요·만료·실패·잠금·재발급 제한 | 422 TERMS_CHANGED / OTP_REQUIRED / OTP_EXPIRED / OTP_INVALID / OTP_LOCKED / OTP_RESEND_LIMIT |
| 원금 전용 확인 없음·우선 채무·금융 한도/원금/현금 부족 | 422 REPAYMENT_CLEARANCE_REQUIRED / PRIORITY_DEBT_PRESENT / INSUFFICIENT_CREDIT_LIMIT / EXCEEDS_PRINCIPAL / INSUFFICIENT_CASH |
| DB/거래 처리 불확실·정합성 오류 | 503 WORKFLOW_TEMPORARILY_FAILED 또는 기존 금융 오류 코드. 금융 요청은 같은 키로 결과 확인 |
| OTP 로컬 전달 실패 | 503 OTP_DELIVERY_FAILED, 발급 transaction 롤백 |

POST는 인증 진입점보다 CSRF 필터가 먼저 403을 반환할 수 있다. 이를 401과 혼동하지 않는다. 실제 HTTP 검증은 [PROGRESS.md](PROGRESS.md)에 기록한다. 기본 `/health/ready`는 Redis 미구성으로 503임을 유지한다.

현재 미구현: 운영 JWT/FDS/SMS/Redis, 일반 상환 충당, 이자·연체·만기 자동 처리, 해지·연장, AI·화면. 아래 `/api/customer/credit`, `/api/staff/credit` 경로는 과거 후보이며 현재 URL이 아니다.

---

# PHASE 02~03 보존 기록 (현재 API 명세 아님)

PHASE 03-03 내부 RepaymentRequest는 계약 ID·정수 금액·키만 받으며 주체/재원 계좌는 신뢰 제공자/서버 연결에서 얻는다. RepaymentResult는 기존 거래 결과와 같은 불변 snapshot이며 legacy payoutAccountId 필드는 이 업무에서 재원 계좌를 뜻한다. 새 공개 HTTP 경로는 없다. 공유 안전 오류 체계를 재사용해 INVALID_REPAYMENT_AMOUNT는 400, EXCEEDS_PRINCIPAL/INSUFFICIENT_CASH/REPAYMENT_CLEARANCE_REQUIRED/PRIORITY_DEBT_PRESENT는 422다. 원래 성공 재조회는 새로운 자금 차감이나 현재 정책 재승인이 아니다.

기본 루프백 주소는 credit-api 18080, credit-ai 18000이다. 금융 HTTP API는 모두 향후 설계안이며 금융 Controller·외부 연동은 없다. 내부 ContractService와 PHASE 03-02 DrawdownService만 있으며 실제 고객용 공개 인출 경로는 추가하지 않았다.

## PHASE 02 구현 API

| 서버 | 요청 | 결과·부작용 |
|---|---|---|
| Java | GET /health | 200, status=UP/service/businessZone/businessDate. Clock 사용, 외부 연결 없음 |
| Java | GET /health/ready | 기본 503, status/database/redis=NOT_CONFIGURED. 명시적으로 켠 신규 인프라만 SELECT 1·PING. 두 구성요소 모두 UP이면 200 UP, 하나라도 미설정이면 503 NOT_CONFIGURED, 모두 설정됐지만 실패가 있으면 503 DOWN |
| Python | GET /health | 200, model=NOT_IMPLEMENTED, workers=DISABLED. 외부 연결 없음 |

Java의 허용된 두 GET 외 경로는 SecurityConfiguration.creditSecurity의 denyAll 대상이다. 미인증 GET /api/customer/credit/contracts는 실제 테스트에서 401 UNAUTHORIZED로 확인됐다. 인증된 주체가 권한 없이 접근해 AccessDeniedHandler로 처리되면 설정상 403 FORBIDDEN이다. 현재 JWT 검증·로그인·사용자 등록은 없으므로 기존 토큰을 보냈다고 인증되는 것이 아니며 인증 후 403 통합 성공을 검증한 상태도 아니다.

HTTP 메서드·보안 필터 순서에 따라 응답이 달라질 수 있다. CSRF는 현재 명시적으로 끄지 않았으므로 토큰 없는 POST 등은 Controller나 인증 진입점보다 먼저 403으로 차단될 수 있다. 이를 인증 성공이나 금융 API 구현의 증거로 해석하지 않는다. 이 필터 경로의 모든 응답 본문을 현재 테스트로 검증한 것은 아니다. Python의 /predict는 미구현 경로로 404이며 Java 오류 봉투를 Python 기본 404 응답에 적용했다고 기록하지 않는다.

### 현재 Java 오류 계약과 근거

오류 본문은 기존 Fink의 external.common.exception.ErrorResponse와 같은 두 필드 `{ "code": "...", "message": "..." }`다. requestId·timestamp는 본문 필드가 아니다. RequestLogFilter가 X-Request-Id 응답 헤더와 로그에 서버 생성 ID를 남긴다. 원본 예외·SQL·연결 문자열·인증 값·요청 본문은 반환하지 않는다. Health/Readiness의 상태 응답은 이 오류 봉투와 별개다.

| 상황 | HTTP·code | 현재 근거·검증 범위 |
|---|---|---|
| 미인증 요청이 인증 진입점에 도달 | 401 UNAUTHORIZED | SecurityConfiguration의 authenticationEntryPoint. OfflineApplicationTest.unimplementedFinancialApisAreDenied에서 GET 검증 |
| 인증 주체의 권한 거부 | 403 FORBIDDEN | 같은 설정의 accessDeniedHandler. 인증 연동과 이 분기의 실제 통합 테스트는 미완료 |
| JSON·검증·타입 오류가 MVC advice에 도달 | 400 INVALID_INPUT | GlobalExceptionHandler.invalid 설정. 금융 입력 API는 아직 없음 |
| 리소스 없음 예외가 MVC advice에 도달 | 404 NOT_FOUND | GlobalExceptionHandler.missing 설정. 비공개 경로는 보안 필터가 먼저 차단할 수 있어 모든 미존재 URL의 실제 응답이라고 보장하지 않음 |
| 기타 MVC 예외 | 500 INTERNAL_ERROR | GlobalExceptionHandler.unexpected. ApiExceptionHandlerTest.unexpectedErrorsUseASafeEnvelope에서 코드·requestId 본문 부재·내부 상세 미노출 검증 |

현재 클래스는 [ErrorResponse](../credit-api/src/main/java/credit/common/exception/ErrorResponse.java), [GlobalExceptionHandler](../credit-api/src/main/java/credit/common/exception/GlobalExceptionHandler.java), [SecurityConfiguration](../credit-api/src/main/java/credit/config/SecurityConfiguration.java)다. 요청에 언급된 ApiError·ApiErrors·ApiExceptionHandler는 현재 클래스명이 아니며 [ApiExceptionHandlerTest](../credit-api/src/test/java/credit/ApiExceptionHandlerTest.java)는 테스트 이름으로만 남아 있다. [OfflineApplicationTest](../credit-api/src/test/java/credit/OfflineApplicationTest.java)도 함께 확인했다. 기존 Fink와 통일한 범위는 오류 필드·관련 HTTP/code 규격이며 기존 인증 설정이나 예외 원문 로그를 복사하지 않았다.

## 인증·멱등성 공통 계약 — 설계안

- 기존 JWT·쿠키의 자동 신뢰·공유를 가정하지 않는다. 고객·직원 인증 및 세부 승인 권한은 후속 설계한다.
- 고객 식별자는 검증된 인증 주체에서 얻는다. 본문 memberId를 신뢰하지 않고 계약·계좌·청구 소유권을 확인한다.
- 금융 변경 요청에는 Idempotency-Key를 요구한다. 회원·업무 scope에서 같은 키와 같은 정규화 요청이면 같은 결과, 다른 조건이면 409 IDEMPOTENCY_CONFLICT다.
- 결과 불명은 실패로 확정하지 않는다. 같은 키 결과 조회로 복구하며 새 키 재시도로 이중 기장하지 않는다.
- 금액은 원 단위 정수 문자열, 연이율은 소수 문자열, 날짜는 YYYY-MM-DD, 사건 시각은 ISO-8601로 계약한다. JSON 부동소수에 의존하지 않는다.
- 계약·심사·약정 변경에는 expectedVersion을 사용한다. 상세 HTTP 상태·재시도 가능성·응답 본문은 구현 전 고정한다.
- 금융 오류 후보: 409 VERSION_CONFLICT/IDEMPOTENCY_CONFLICT, 422 POLICY_RESTRICTED/INSUFFICIENT_LIMIT/PRINCIPAL_ONLY_CONFLICT, 503 ELIGIBILITY_UNAVAILABLE. 현재 실제 API 코드는 아니다.

## 고객 금융 API 후보 — 현재 미구현

| 요청 | 입력 | 출력·검증 |
|---|---|---|
| GET /api/customer/credit/eligibility | 대상 상품 | 자격·제한 근거·관측시각. 원본 조회 실패 시 허용 금지 |
| POST /api/customer/credit/applications | requestedLimit, paymentDay, policyVersion | 신청 ID·심사 상태. 한도 50만~3000만, 10만 단위, 납부일 1~28 |
| GET /api/customer/credit/applications/{id} | 신청 ID | 본인 신청·직원 최종 결정·조건 |
| POST /api/customer/credit/agreements/{id}/otp | 약정 버전 | 목적이 분리된 challenge ID·만료. 실제 SMS는 별도 승인 |
| POST /api/customer/credit/agreements/{id}/confirm | version, challengeId, code, 동의 | 조건 일치·OTP 일회성·재자격 확인 후 활성화. 코드 로그 금지 |
| GET /api/customer/credit/contracts/{id} | 계약 ID | 원금·한도 잔여·실제 사용 가능·계약/연체/FDS 상태 별도 |
| POST /api/customer/credit/contracts/{id}/drawdowns | amount, targetTestAccountId, expectedVersion | 가용 한도·FDS·소명·연체·만기 검증과 대응 분개 |
| POST /api/customer/credit/contracts/{id}/payments | amount, sourceTestCashAccountId, purpose, principalOnly | 목적과 실제 충당을 구분. 연체이자→미납 일반이자→원금, 실제 배분·남은 채무 반환 |
| GET /api/customer/credit/contracts/{id}/interest | 청구 기간 | 일별 발생·이월 소수·확정 청구·부분 납부·미납·연체이자 구분 |
| GET /api/customer/credit/contracts/{id}/transactions | cursor,size | 신규 원장 이력만 조회. 원장 사본과 구분 |
| POST /api/customer/credit/contracts/{id}/closure-requests | expectedVersion, 동의 | 원금 0과 해지 구분, 남은 의무·소수 잔여 처리 확인 |
| GET /api/customer/credit/contracts/{id}/analysis | asOf | 자금 흐름·원금·상환·재인출·이자 부담·30일 위험 참고 |
| GET /api/customer/credit/operations/{key} | 멱등키 | 처리 중·확정·결과 불명 복구 |

purpose=PRINCIPAL_REPAYMENT는 고객 의도이며 충당 우선순위를 우회하는 권한이 아니다. principalOnly=true이고 우선 충당할 미납 채무가 있으면 요청을 거부하고 일반 상환 재동의를 요구하는 정책은 확정됐다. HTTP 422·PRINCIPAL_ONLY_CONFLICT는 아직 제안 코드이며 실제 금융 API는 미구현이다. 확인하지 않은 원금 전용 금액을 조용히 이자로 돌리거나 원금이 상환됐다고 응답하지 않는다.

## 직원 API 후보 — 현재 미구현

| 요청 | 목적·권한 |
|---|---|
| GET /api/staff/credit/applications | 배정된 심사 목록, 개인정보 최소화 |
| POST /api/staff/credit/applications/{id}/decisions | 추천 참고 후 직원 최종 결정, 한도·금리·사유·version |
| POST /api/staff/credit/reference-rates | 교육용 기준금리 버전·효력 시점·관리 권한 |
| GET /api/staff/credit/contracts | 여신 고객·미납·만기·연체 분리 조회 |
| POST /api/staff/credit/contracts/{id}/extension-decisions | 재심사·1년 단위 연장·최종 조건·고객 동의 |
| GET /api/staff/credit/portfolio | 집계 현황·모델 버전·정답/성능 한계 |

직원 역할이라는 이유만으로 기준금리 변경·자기 심사·최종 승인을 모두 허용하지 않는다. 세부 권한·심사자 분리 규격은 후속 확정한다.

## 내부 처리 경계

자동 납부를 무인증 공개 API로 만들지 않는다. 신규 DB의 작업·멱등성·트랜잭션을 사용한다. 이자용 추가 차입은 별도 공개 우회 API가 아니라 같은 자격 검증을 거치는 납부 내부 처리다. Shadow 결과로 차단하지 않으며, 실제 기존 동결·미해결 상태 연결도 별도 승인 없이는 수행하지 않는다.

## PHASE 03-01 내부 서비스 — HTTP API 아님

- ContractService.get: 전용 DB의 계약 조회. 외부 요청의 소유권·인증을 대신 검증하는 공개 경로가 아니다.
- assessDrawdown: 계약 상태·서울 날짜·잔여 한도에 더해 제한 정보가 필요하다. 실제 FDS·연체 어댑터가 없으므로 서비스는 UNKNOWN으로 거부하며 인출을 실행하지 않는다.
- changeStatus: 계약 행 잠금·버전·구조적 전이를 확인하지만 승인/OTP·최종 채무 정산이 없어 CONTRACT_LIFECYCLE_WORKFLOW_NOT_IMPLEMENTED로 거부한다. 활성화·해지 우회 경로를 제공하지 않는다.
- Repository.saveTransition은 내부 트랜잭션이 있을 때만 구조적 상태를 저장하는 기반이다. 성공 경로는 격리된 테스트에서만 실행했다. ContractViolation의 코드는 내부 오류 코드이며 아직 금융 HTTP 상태에 매핑하지 않았다.
- 공개 API·SecurityConfiguration·오류 JSON {code,message}는 변경하지 않았다. 조회·저장 기반 구현을 실제 고객 계약 생성·승인·인출 API 완료로 취급하지 않는다.

## PHASE 03-02 내부 인출 계약 — 공개 HTTP 경로 없음

DrawdownRequest는 contractId·양의 정수 원화 amount·idempotencyKey만 받는다. 회원·지급 계좌·FDS 플래그는 요청 입력이 아니다. 신뢰 주체 제공자와 계약 소유를 검사하고, 지급 계좌는 서버의 계약별 고정 연결로 결정한다. 일반 실행의 신뢰 주체·제한 제공자는 미구성이므로 성공시킬 수 없다.

DrawdownResult는 원래 거래/분개/계약/지급 계좌 UUID, 금액, 당시 원금/가용 한도/지급 잔액/계약 버전/실행시각이다. 같은 성공 요청은 이 값을 복구하고 새 거래로 실행하지 않는다. 실패/불확실 시 새 키를 만들지 않고 같은 키로 결과를 확인해야 한다. 자동 재시도는 없다.

공통 Advice는 DrawdownViolation을 안전한 {code,message}로 매핑한다. 이는 향후 노출에 대비한 오류 규격이며 현재 금융 URL은 여전히 SecurityConfiguration에서 거부한다.

| 상태 | 내부 오류 코드 |
|---|---|
| 400 | INVALID_DRAWDOWN_AMOUNT, INVALID_IDEMPOTENCY_KEY |
| 401/403/404 | UNVERIFIED_EXECUTION_CONTEXT / CONTRACT_OWNER_MISMATCH / CONTRACT_NOT_FOUND |
| 409 | IDEMPOTENCY_CONFLICT |
| 422 | CONTRACT_NOT_ACTIVE, OUTSIDE_CONTRACT_TERM, ELIGIBILITY_RESTRICTED/UNKNOWN/EXPIRED, INSUFFICIENT_CREDIT_LIMIT, INVALID_PAYOUT_ACCOUNT |
| 503 | LEDGER_INTEGRITY_FAILURE, TRANSACTION_REQUIRED, TRANSACTION_TEMPORARILY_FAILED, TRANSACTION_OUTCOME_UNKNOWN |

SQL 상세·원본 원인·비밀은 응답/구조화 로그에 포함하지 않는다. requestId는 기존 헤더·로그에만 있고 본문을 확장하지 않는다. 테스트용 가짜 오류 Controller는 src/test에만 있다.
