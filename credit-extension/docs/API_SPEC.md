# API 명세 — 구현 상태 구분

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
