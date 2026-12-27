# PHASE 09-4B — 실제 회원·계좌·여신 계약 연결 결과

기준선 `hyunmin / 1eaa2e2`. 시작 작업 트리는 clean이며 이전 24개 변경은 이미 커밋되어 있었다. 중단 당시 14개 변경을 모두 보존하고 재개했다. 현재 결과는 **기존 계정 인증을 재사용하는 API/조회 구현체와 실제 회원용 대기 계약 경계의 격리 검증 완료**다. 실제 기존 고객 로그인·직원 DB·운영 계좌·Redis·FDS 데이터·SMS·자금 전송 완료를 뜻하지 않는다. 09-4C/09-5는 착수하지 않는다.

## 실제 구현과 현재 차단 사항

1. 서버1 `CreditIdentityController/Client`가 허용 목록 enum에 있는 금융 경로만 전달한다. 임의 URL/헤더/회원 ID 프록시는 없다. JWT subject, 직원 쿠키/CSRF, 매 요청 현재 직급, 최대 30초 문맥, 직접 mTLS·서버 인증서 검증을 유지한다. 미설정 환경에서 신규 요청만 503으로 실패하며 생성자에서 네트워크나 TLS bundle을 조회하지 않는다. 응답은 256KiB로 제한하고 2초 연결/5초 요청 timeout을 사용한다. 원격 오류 본문은 전달하지 않는다.
2. 신규 Snapshot 서비스는 기존 `LedgerQueue.FIND_PROFILE`, `LedgerClient.accounts`, 읽기 전용 `IncidentRepository.creditRestrictions`를 실제 호출하도록 연결했다. 회원 정보/전화번호는 snapshot에 복사하지 않는다. 브라우저가 보낸 snapshot/직급은 신뢰하지 않고 서버1에서 재생성한다. 신청 계좌는 해당 회원의 실제 원장 조회 목록에서 선택한다.
3. 사건 집계는 회원의 모든 DB1 계좌와 사건별 최신 progress를 조회한다. 기존 해제 상태 `오탐종결/홀딩해제/동결해제`만 해제로 판단한다. 상신/보고서 승인만으로 실제 해제를 추정하지 않는다. 미해결 사건·처리중 요청은 제한, progress 누락·DB1/DB2 계좌 ID 집합 불일치·조회 실패는 불명확/실패로 처리한다. 기존 사건 상태 전이와 FDS 모델은 변경하지 않았다. DB1 사본 지연과 분산 경쟁 조건까지 해결됐다고 주장하지 않는다.
4. **현재 원장 AccountSummary에는 accountId/accountNo/nullable frozen만 있고 계좌 해지·사용 상태가 없다.** frozen=false를 ACTIVE로 바꾸지 않는다. Snapshot은 lifecycle UNKNOWN을 반환한다. 따라서 이 정보만 있는 실제 환경에서는 계좌 조회는 가능해도 자격이 필요한 신규 신청/승인이 차단된다. 완전한 ACTIVE 관측을 사용한 성공 경로는 명시적 테스트 fixture다. 서버2 조회 계약 보완 승인 전 이 차단을 해제하지 않는다.
5. 여신 `FinkApplicationService`가 신뢰 주체로 신청·조회·추천·팀장 승인/반려·이력 및 대기 계약 생성을 실제 SQL 함수에 연결한다. 기존 금액·금리·계약 테이블과 원장 보호를 재사용한다. 성공한 심사는 `loan_application.APPROVED`와 **`loan_contract.AGREEMENT_PENDING`**를 만들며, 실제 회원을 test_member/demo_principal로 등록하거나 테스트 예금을 만들지 않는다.
6. 동시 신청은 party 잠금과 기존 중복 신청/계약 제약으로 직렬화한다. 심사에서는 고객 party→신청을 잠그고 최신 시각으로 관측·인증 만료를 재검증한다. SQL capability/expiry 인수는 검증된 mTLS principal에서만 구성한다. SQL 앱 계정은 신뢰된 서비스 경계이며 DB가 기존 직원 DB 직급을 독립 검증하는 것은 아니다. 승인 기록의 직원 UUID는 공통 party를 거쳐 기존 직원 subject로 연결된다.
7. 금리 추천은 명시적 `credit.bridge.recommendation-cap/rate` 설정에 따른 교육용 규칙이다. 누락 시 거부한다. 실제 소득/신용점수/DSR 평가가 아니다. 테스트 설정은 한도 5백만 원, 연이율 소수 비율 0.08이다.
8. **대기 계약의 날짜는 잠정값**이며 `dates_provisional=true`로 조회된다. 약정 시작/만기 확정으로 표시하면 안 된다. 기본 기간은 실제 활성화일부터 1년이라는 기존 정책을 유지한다. 실제 약정·OTP와 활성화일 확정에 필요한 후속 마이그레이션 전에는 ACTIVE 전환·금융 변경을 DB에서도 거부한다. 인출/상환/OTP/활성화는 계속 차단하며 실제 연장·종료도 통합 완료로 표시하지 않는다.

## API 및 실행 설정

서버1 외부 접두사는 고객 `/api/customer/credit`, 직원 `/api/staff/credit`다. 동일 경로의 내부 접두사는 `/internal/fink/credit/customer` 및 `/internal/fink/credit/staff`다. 신규 별도 로그인이나 JWT 비밀키 복제는 없다. 직원 쓰기는 기존 쿠키 CSRF를 요구하며 고객은 기존 Bearer 계약을 사용한다.

| 주체 | Method·접미 경로 | 구현 |
|---|---|---|
| 고객 | POST `/identity`, POST `/party` | 안정적 인증 UUID 매핑/실제 party 등록 |
| 고객 | GET `/platform` | 서버1에서 실제 기존 조회 구현체를 호출한 상태 snapshot |
| 고객 | POST `/applications` | requestedLimit, paymentDay, accountId만 수용. 서버1이 snapshot을 생성 |
| 고객 | GET `/applications`, `/applications/{id}`, `/applications/{id}/reviews` | 본인 신청·승인 조건·이력 |
| 고객 | GET `/contracts`, `/contracts/{id}` | 본인 FINK 출처 계약/원금/가용 한도/잠정 날짜 표시 |
| 고객 | GET `/contracts/{id}/{section}` | invoices/payments/rates/daily-interest/analyses만 허용 |
| 직원 | POST `/identity` | 기존 직급에 따른 인증 경계 |
| 직원 | GET `/applications`, `/applications/{id}`, `/applications/{id}/reviews`, `/contracts` | FINK 신청/계약 조회 |
| 팀장 | POST `/applications/{id}/decision` | approve, approvedLimit, approvedRate, reason. 승인 시 서버1이 대상 고객 snapshot을 다시 조회 |
| 고객 | POST `/contracts/{id}/drawdowns`, `/payments`, `/activate`, `/otp` | 소유권 검증 후 미구성 의존성으로 차단. 실제 자금/SMS 호출 없음 |

서버1은 기존 `credit.identity.enabled/url` 및 `internal` TLS bundle 설정을 사용한다. 여신은 기존 단독 `fink-bridge` 안전 설정에 `credit.bridge.recommendation-cap/rate`가 추가된다. 이번에 기존 application/Gradle/SecurityConfig를 수정하거나 운영 설정을 활성화하지 않았다. 경로가 존재한다는 사실만으로 현재 개발 DB에서 사용할 수 있는 것은 아니다. V019 미적용 시 `INTEGRATION_SCHEMA_NOT_READY`로 거부한다.

## V018/V019 구성과 검증 방식

- V001~V017과 기존 V018 초안은 변경하지 않았다. 신규 V019가 common `party`를 만들고 기존 test_member ID를 TEST 출처로 backfill한다. 이후 테스트 회원 INSERT도 별도 trigger로 TEST party를 만든다. 실제 Fink identity는 FINK 출처의 CUSTOMER/STAFF party로 등록하며 출처 변경은 금지한다. 최종 검토에서 확인한 test_member 식별자 UPDATE를 통한 실제 UUID 혼용도 별도 BEFORE trigger로 차단했다.
- loan_contract.member_id, loan_application.member_id, application_review.staff_id의 FK를 공통 party로 연결한다. 기존 테스트 회원/계약/원장 행을 바꾸거나 삭제하지 않는다. customer_account는 여전히 테스트 회원 FK를 유지하므로 실제 회원의 테스트 예금 생성을 허용하지 않는다.
- fink_application_binding은 회원·실계좌 ID·신청·대기 계약을 연결한다. V018의 소유권 FK/제한된 앱 DML과 기존 원장/계약 보호를 유지한다. FINK 계약은 승인된 신청 조건과 일치하는 pending INSERT만 제한된 함수로 허용하고, 활성화/직접 변경을 차단한다.
- 임시 클러스터는 `.local/phase094-cluster-UUID/pgdata`, 임의 루프백 포트, 별도 전용 역할/암호로 구성했다. V001~V019의 전체 SQL 본문을 순서대로 실행했다. **기존 마이그레이션 파일은 수정하지 않고, 최초 환경 guard의 15432만 실행 메모리에서 자기 임시 포트로 대응**했다. 원본 SHA-256과 변경 여부를 결과에 기록했다. 새 클러스터 data_directory/대상 DB/역할/마커를 검사했다. 이 검증은 개발 DB의 원본 환경 guard/Flyway 실행 성공을 대신하지 않는다.
- 개발 DB에는 V018/V019를 적용하지 않았으며 이번 단계에서 개발 DB 데이터 확인/변경을 위한 접속도 하지 않았다. 원본 guard와 개발 DB 표식은 그대로 둔다.

## 실제 테스트 결과와 재개 후 추가 작업

- 중단 전 credit 관련 Java 24건(인증13+통합11)과 credit-api bootJar 성공을 재사용했다.
- 최초 서버1 정규 실행은 21건 중 13통과/6실패/2skip였다. 실패 6건은 테스트 fixture bean명 controller가 충돌해 identity Controller를 덮어쓴 구성 오류였다. fixture 이름만 변경한 뒤 해당 Snapshot6건을 다시 실행해 모두 통과했다. 따라서 정규 검증 대상 19건은 최종 모두 통과했고, 조건부 실제 mTLS2건은 그 실행에서 skip된 기록을 유지한다. 이 중 신규 금융 mTLS1건은 아래 별도 fixture에서 실행해 통과했다. 기존 identity mTLS1건은 이전 결과를 재사용하며 재실행하지 않았다.
- 최신 임시 전체 스키마/금융 영향/SQL/HTTP 묶음 **39검사 통과**. 실제 회원 UUID 재로그인 안정성, TEST 회원/예금 미생성 및 직접 INSERT/UUID 변경 혼용 차단, 추천·승인·대기 계약·심사자 연결, 잘못된/오래된/미래/fixture 관측 차단, 중복·동시 신청, 권한 없는 심사 거부, 승인 중 강제 실패 전체 롤백, 기존 테스트 인출→상환→재인출→전액 상환 및 ACTIVE 유지, 기존 사건 집계 SQL의 소유 범위/최신 해제/처리중/진행 누락을 검증했다.
- 실제 서버1 Java HttpClient→직접 mTLS→실제 여신 API/FinkApplicationService→임시 PostgreSQL까지 연결했다. 앞단은 기존 SecurityConfig의 실제 서명 fixture JWT·직원 쿠키/CSRF이며, **직원 RoleRepository와 완전한 ACTIVE 계좌 관측만 mock**이다. 신청→팀장 승인→대기 계약/이력 조회→타인404→활성화503→사원403→동일 회원 재조회 성공을 확인했다. 실제 운영 로그인/직원DB/계좌 데이터 연결 검증은 아니다.
- 양쪽 bootJar 산출물을 생성했다. 일반 서버1 전체 Boot를 운영 DB/Redis 설정으로 실행하지 않았다. 팀 금융 전체 회귀는 반복하지 않고 공통 FK 변경의 영향을 받는 기존 금융 helper만 임시 DB에서 재사용했다.
- 초기 검증 도구의 여러 prepared 문장 사용 오류는 fixture SQL을 분리해 해결했다. 앞선 최소 schema24 성공을 최신 추가 검사39로 확장했으며 실패를 숨기거나 검증을 완화하지 않았다.
- 결과 `.local/phase094b-results.json`, test CA/키·서버 로그 `.local/phase094b-tls-*`는 Git 제외다. 자체 API18082와 자체 클러스터만 종료했고 PID 파일이 없음을 확인했다. TIME_WAIT는 종료 후 소켓 흔적이며 서버 listener가 아니다. 생성된 격리 데이터·증거는 Git 제외 위치에 보존한다. 기존 서비스는 종료하지 않았다.

재검증이 필요할 때만 Windows CMD에서 `cd /d C:\Users\pjoo6\regular-project-2\credit-extension\database` 후 `.venv\Scripts\python.exe -B phase094b_full_check.py`를 실행한다. Windows DPAPI 접근이 가능한 사용자 환경, 기존 Java17/PostgreSQL18/Git OpenSSL, 전용 포트18082와 가용 임시 PG 포트가 필요하다. 전용 포트가 사용 중이면 다른 서비스를 종료하지 않고 중단한다. 이 명령은 새 임시 클러스터와 인증서만 만들며 개발 DB migration 명령이 아니다.

## 별도 승인안 1 — 개발 여신 DB V018/V019

대상은 `127.0.0.1:15432/fink_credit_dev`, 기존 `credit-extension/database/runtime/pg18`, 전용 `fink_credit_migrator`다. 비밀번호는 기존 DPAPI 도구가 메모리에서 전달한다. 기존 팀 DB는 대상이 아니다.

승인 후 계획은 기존 마커/기존 V001~V017 체크섬 및 복구용 백업 확인→신규 신청/심사와 충돌하지 않는 시점 확보→최신 bootJar 생성→`database` 경로에서 `.venv\Scripts\python.exe -B pg_runtime.py migrate`→이력19개/party backfill/FK/기존 계약·원장 불변 확인이다. 현재는 **이 명령을 실행하지 않는다.** 적용 영향은 새 표/함수/뷰, 세 FK 변경과 TEST party 추가다. 기존 대출 원금·예금·원장 행을 수정하지 않는다. V018이 성공하고 V019가 실패할 경우 V018만 적용된 상태일 수 있으므로 즉시 보고하고 금융 proxy를 비활성화한다. clean/baseline/repair/적용 SQL 수정으로 우회하지 않는다. 적용 후 migration은 불변으로 취급한다. 개발 DB 적용만으로 미구성 계좌 상태/SMS/자금 연동이 활성화되지는 않는다.

## 별도 승인안 2 — 계좌 상태 및 SMS

현재 계좌 모델에 해지/사용 상태 필드가 없어 ACTIVE를 임의 생성할 수 없다. 먼저 서버2 `internal/account/dto/AccountSummary.java`, `internal/ledger/LedgerRepository.java`의 기존 계좌 조회와 서버1 `external/account/dto/AccountSummary.java`, `CreditPlatformSnapshotService.java`의 계약 확장을 검토해야 한다. 기존 원본 상태가 없다면 단순 DTO 필드 추가로 해결되지 않는다. 별도 계좌 lifecycle 원본·전이 정책·필요 DB 컬럼을 사용자/팀과 확정하고 승인받아야 한다. 기존 계좌 행 존재=ACTIVE 정책을 임의 채택하지 않는다. 이 파일들은 이번에 수정하지 않았다.

SMS의 구체적 다음 변경 후보:

- 신규 `external-server/src/main/java/external/credit/CreditAgreementSmsController.java`, `CreditAgreementSmsService.java`, 해당 `external-server/src/test/java/external/credit/CreditAgreementSmsIntegrationTest.java`: 기존 JWT/소유권으로 검증한 회원의 최신 등록 연락처만 사용하고 여신 목적·신청·약정 조건/버전·challenge에 발송을 연결한다. 전화번호/인증번호를 Body에서 임의 수신자로 받지 않는다.
- `external-server/src/main/java/external/sms/SmsSender.java`: 기존 signup/device 동작은 유지하고 여신용 `sendCreditAgreement`만 추가하여 제공자 예외에 수신 번호/본문이 로그로 출력되지 않도록 기존 비노출 경로를 재사용하는 최소 변경을 제안한다. 기존 `OtpService/OtpStore` 및 signup Redis 키는 수정하지 않는다.
- credit 내부 신규 목적별 약정 인증 adapter/store와 후속 V020 이상: 공통 party에 연결된 약관/조건 동의와 보안 난수·해시/HMAC verifier·유효기간·재발송·실패 횟수·일회성 consume를 구현한다. 기존 demo OTP/TEST_FIXTURE는 사용하지 않는다. 단순 phone 값만으로 기존 검증 이력을 증명하지 않으므로 등록 연락처 출처/변경 버전 및 이번 OTP 점유 검증 계약을 먼저 확정한다. 발송 미확정/실패는 인증 완료가 아니며 재시도에서 중복 발송·중복 활성화를 방지한다. 실제 활성화 직전에 제한 상태와 활성화일을 재확인하고 잠정 날짜를 확정하는 DB 보호도 같은 승인 범위에 포함해야 한다.

코드 승인과 실제 SMS 발송 승인은 별개다. 실제 발송은 소유가 확인된 테스트 수신자·환경·횟수에 대한 명시적 승인 후에만 수행한다. 이번에는 발송 코드를 추가하거나 발송하지 않았다.

## 별도 승인안 3 — 서버2 자금·복구의 정확한 변경 후보

아래는 계획이며 이번에 변경하지 않았다. 기존 일반 입금/출금/이체와 교육용 입금 승인 원본은 유지한다.

| 파일 | 최소 변경 계획 |
|---|---|
| `internal-server/src/main/java/internal/ledger/LedgerService.java` | 여신 전용 승인 원본을 받은 새 실행 진입점을 추가. 기존 원장 내부 기장/소유권/잔액·제한 잠금/트랜잭션을 재사용. 일반 create의 인증/입금 승인 조건을 생략하는 분기는 금지 |
| `internal-server/src/main/java/internal/ledger/LedgerDepositVerifier.java` | 기존 메서드 계약은 유지하고 여신 전용 승인 원본의 회원·계좌·금액·요청·목적 결합을 지원할 검증 계약을 명시. verifier 복수 bean 충돌도 별도 composite/선택 규칙으로 처리 |
| `internal-server/src/main/java/internal/ledger/LedgerRequestStore.java` 및 `JdbcLedgerRequestStore.java` | 기존 requestNo 결과 조회/유일성을 보존하고 여신 operation UUID·종류·승인 참조와 기존 요청번호/원장 결과를 같은 DB2 트랜잭션에 저장·검증 |
| 신규 `internal-server/src/main/java/internal/ledger/CreditFundingController.java`, `CreditFundingService.java`, `CreditFundingApprovalRepository.java` | 특정 여신 실행/상태 조회만 제공. 일반 원장 직접 INSERT를 새 서비스에 구현하지 않고 LedgerService를 호출. 송금 결과 미확정 시 같은 요청번호로 조회 |
| `internal-server/src/main/java/internal/security/SecurityConfig.java` | 현재는 POST `/internal/ledger/transfers`만 허용하므로 신규 정확한 여신 Method/경로에만 별도 opt-in mTLS/CN 권한 부여. trust-all/와일드카드 경로 허용 금지 |
| `internal-server/src/main/java/internal/ledger/LedgerAccountAuthentication.java` | 기존 verify/실패 횟수·잠금은 유지. 계좌 비밀번호/추가 인증으로 사전에 검증한 단일 목적·단일 요청 위임 receipt를 사용할 경우의 검증 경계를 추가. password를 Worker/DB/Redis에 보관하지 않음 |
| 신규 서버1 `external-server/src/main/java/external/credit/CreditFundingClient.java`, `CreditFundingController.java` 및 관련 테스트 | 기존 고객 인증/CSRF·계좌 인증·FDS를 확인하고 승인된 명령/결과 조회만 전달. 고객 임의 member/계좌/상태 헤더는 전달하지 않음 |
| credit 내부 후속 migration/자금 adapter·복구 Worker·대사 | V018 intent를 실제 실행/복구와 연결. 정확한 요청 본문·권한 및 한도 예약, 영속 requestNo 매핑, 동일 요청 확인/재처리, 양쪽 원장 대사와 금융 거래 결과 연결을 구현 |

필요 DB2 변경은 신규 여신 전용 승인/위임 원본 및 요청 매핑 표다. 승인에는 고유 승인 ID, 인증된 회원/계좌, 계약/operation UUID, 방향, 정수 금액, 목적/본문 hash, 인증 방법·유효기간·사용 결과 참조를 결합한다. 매핑에는 `operation UUID UNIQUE`, `request_no varchar(30) UNIQUE`, 기존 원장 거래 참조를 두고 기존 ledger_request_link와 같은 트랜잭션에서 저장한다. 36자 UUID 임의 절단을 사용하지 않고 길이30 이내의 별도 번호를 한 번 생성·영속 저장하며 충돌 시 재생성한다. 원장에 직접 쓰는 외부 계정은 부여하지 않는다. 기존 ledger_request_link를 무조건 변경하기보다 새 sidecar 표를 우선하며 정확한 DDL/소유자/GRANT는 팀 검토 후 별도 승인받는다. 팀 DB에는 아직 SQL 파일 작성·적용도 하지 않았다.

실행 프로토콜은 요청 확보/한도 예약→현재 정책과 계좌 인증 위임 확인→기존 원장 실행/조회→확정된 원장 결과로 여신 원장/원금·성공 결과를 동일 여신 DB 트랜잭션에 반영→대사다. 원격 결과 UNKNOWN은 새 키로 다시 송금하거나 임의 보상하지 않는다. remote 성공/local 실패는 영속 참조로 복구하고, remote 확정 전 local 성공을 공개하지 않는다. lease·bounded retry·계약/계좌별 잠금 순서·승인 만료 후 기존 성공 재조회·불일치 검토 큐를 검증해야 한다. DB2와 여신 DB의 로컬 트랜잭션만으로 전체 원자성을 보장하지 않는다.

각 변경에는 기존 입출금/이체 승인·비밀번호 잠금·동결·FDS·멱등성 회귀와 독립 DB2 fixture에서 응답 유실/중복/서버 재시작/부분 실패/동시성/대사 검증을 포함해야 한다. 실제 금융 거래 및 팀 DB migration 실행은 별도 승인까지 금지한다.

## 전체 미커밋 변경 파일 17개

수정10·신규7·삭제0. 앞선 중단 시점의 14개를 보존했고 이후 문서3개가 추가로 변경됐다. 변경이 승인된 기존 팀 파일은 아래 서버1 7개뿐이다.

```text
credit-extension/credit-api/src/main/java/credit/identity/FinkIdentityAccess.java
credit-extension/credit-api/src/main/java/credit/integration/FinkFinanceController.java
credit-extension/credit-api/src/main/java/credit/integration/FinkApplicationService.java
credit-extension/credit-api/src/test/java/credit/integration/FinkFinanceControllerTest.java
credit-extension/database/migrations/V019__common_party_and_fink_applications.sql
credit-extension/database/phase094b_full_check.py
credit-extension/docs/PROGRESS.md
credit-extension/docs/PHASE094B_INTEGRATION.md
credit-extension/docs/FINK_AUTH_BRIDGE.md
credit-extension/docs/API_SPEC.md
external-server/src/main/java/external/credit/CreditIdentityClient.java
external-server/src/main/java/external/credit/CreditIdentityController.java
external-server/src/main/java/external/credit/CreditPlatformSnapshotController.java
external-server/src/main/java/external/credit/CreditPlatformSnapshotService.java
external-server/src/main/java/external/incident/IncidentRepository.java
external-server/src/test/java/external/credit/CreditIdentityIntegrationTest.java
external-server/src/test/java/external/credit/CreditPlatformSnapshotIntegrationTest.java
```

기존 서버2/ai-server/front/배포 설정/루트 gitignore·V001~V018은 미수정이다. 개발 DB/팀 DB/공유 Redis/AWS/SMS/실자금 변경 및 Git staging/commit/push/merge는 수행하지 않았다. 다음 재개는 사용자 승인 및 원장 계좌 상태/약정·SMS/자금 계약 확정이며 이번 작업은 PHASE 09-4B에서 종료한다.
