# PHASE 09-4 — 금융 통합 경계 및 승인 대기 사항

기준: `hyunmin / fd03bff`. PHASE 09-3의 미커밋 17개 파일을 보존했다. 이번 결과는 **실제 Fink 금융 거래 통합 완료가 아니다.** 기존 금융 엔진·팀 코드·팀 DB·Redis·운영 환경·실제 자금·SMS는 변경하지 않았다. PHASE 09-5는 시작하지 않는다.

## 구현한 경계

- `FinkIdentityAccess.staff()` 및 fink-bridge 경로 권한을 추가했다. 고객/직원 UUID는 기존 V017의 검증된 주체에서만 결정한다. 승인 경로는 팀장 승인 capability가 필요하다. 사용자 Body의 회원 ID·직급을 인증 근거로 받지 않는다.
- `FinkFinanceController`는 직접 mTLS 내부 경로에서 소유권을 검증하고 기존 테이블을 읽는다. 테스트 계약은 제외한다. 조회에 기존 `prepare` 함수나 테스트 계약 생성·원장 변경 함수를 호출하지 않는다.
- V018 미적용 환경의 조회는 `503 INTEGRATION_SCHEMA_NOT_READY`다. 신청·승인·활성화·OTP·인출·상환은 필요한 실제 플랫폼 의존성이 없으므로 실행하지 않는다. 검증된 소유 계약이 없으면 `404 CONTRACT_NOT_FOUND`, 의존성 미구성이면 `503 PLATFORM_DEPENDENCY_UNAVAILABLE`다. 사원의 승인은 그보다 먼저 403으로 거부한다.
- `FinkPlatformBoundary`는 계좌/제한 조회, 약정 SMS 전달, 자금 전송/결과 조회의 인터페이스와 미구성 거부 구현이다. 실제 HTTP 어댑터나 SOLAPI 호출 구현이 아니다.
- 관측 검증은 동일 party·계좌, `FINK_LIVE`, 미래가 아닌 60초 미만의 시각을 요구한다. 인출에는 계좌 ACTIVE 및 FDS·동결·소명·연체 네 항목 CLEAR가 모두 필요하다. 상환 재원은 알려진 FDS·소명·연체 제한만으로 일률 차단하지 않지만 동결·해지·불명확 재원은 허용하지 않는다. 이는 신규 여신 내부 검증 경계이며 기존 은행의 출금 제한을 해제하지 않는다.
- `FINK_LIVE` 문자열만으로 출처가 인증되는 것은 아니다. 신뢰된 서버1의 실제 조회 어댑터가 필요하며 현재는 미구성이다. 실제 거래 연결 시 계약 잠금 이후 시각으로 다시 검증해야 한다. 60초 제한은 기존 FDS와의 분산 경쟁 조건을 해결하지 않는다.

## 내부 경로 — 서버1 금융 프록시 연결 전

접두사 `/internal/fink/credit`. 기존 서버1의 identity 클라이언트는 현재 이 금융 경로를 전달하지 않는다. 브라우저에 직접 노출하거나 Basic 인증으로 호출할 수 없다. 서버1의 기존 JWT/쿠키/CSRF 검증과 별개로 직접 서비스 mTLS 및 짧은 유효기간의 인증 문맥을 요구한다.

| Method | 경로 | 현재 동작 |
|---|---|---|
| POST | `/customer/party` | V018 준비 시 실제 인증 UUID의 Fink party만 멱등 등록. 테스트 회원·예금 생성 없음 |
| GET | `/customer/contracts` | 본인 binding 및 비테스트 소유 계약만 조회 |
| GET | `/customer/contracts/{id}` | 본인 계약 상세 조회 |
| GET | `/customer/contracts/{id}/{section}` | section은 invoices, payments, rates, daily-interest, analyses만 허용. 소유권 확인 후 읽기 전용 조회 |
| GET | `/staff/contracts` | 직원의 비테스트 binding 계약 조회, 최근 200개 |
| POST | `/staff/applications/{id}/decision` | 팀장만 권한 통과. 실제 심사 실행은 503으로 차단 |
| POST | `/customer/applications` | 실제 신청 실행은 503으로 차단 |
| POST | `/customer/contracts/{id}/drawdowns`, `/payments`, `/activate`, `/otp` | 본인 소유권 확인 후 실제 금융/인증 실행 차단. 각 suffix는 contracts/{id} 뒤에 붙임 |

이 표는 코드상의 내부 경로다. 실제 회원의 신청 목록·심사 이력·금리 관리·거래 결과 조회·약정 인증이 모두 통합됐다는 뜻이 아니다. 현재 개발 DB에는 V018이 없어 party/계약 조회도 준비 전 오류가 정상이다.

## 실제 연결을 막고 있는 확인된 스키마 경계

V001의 `credit.test_member.is_test`에는 `CHECK (is_test)`가 있고, 기존 계약·청구·거래의 FK는 이 테이블을 참조한다. V006 신청, V009 직원 금리 이력 등은 `demo_principal`, V004 제한 관측은 `TEST_FIXTURE` 경로를 전제로 한다. 실제 고객을 임의의 테스트 계정에 매핑하거나 이 제약을 해제해 기존 함수를 호출하지 않았다.

V018 초안은 별도 `fink_party`, `fink_contract_binding`, `fink_account_binding`, `fink_funding_intent`를 추가한다. 계약 binding에는 동일 소유자 및 비테스트 조건이 있어 **현재의 모든 테스트 계약 연결을 거부한다.** 따라서 V018을 적용하는 것만으로 실제 계약을 생성할 수 없다. 다음 신규 버전에서 공통 party 기반 FK 및 출처 분리와 기존 함수의 인증 경계를 함께 검토해야 한다. 기존 테스트 데이터는 그대로 유지하고 실제 계약과 예금은 별도로 취급한다.

V018은 아직 개발 DB에 적용하지 않았다. 임시 DB 검증은 최소 기반 테이블 fixture를 썼으며, V001~V017 전체와의 실제 통합 적용 성공으로 해석하면 안 된다. 앱에는 신규 binding/intent의 SELECT만 허용하고 party 등록 함수만 실행 가능하다. 실제 계좌 등록·자금 전송·상태 변경 실행 권한을 주지 않았다.

## 기존 코드에서 재사용할 부분과 부족한 계약

- `external/account/AccountReadController.java`의 `GET /api/customer/accounts`는 JWT subject로 회원을 결정하고 `LedgerClient.accounts(member)`를 사용한다. `AccountSummary`에는 accountId, accountNo, nullable frozen이 있다. null은 정상 동결 해제로 추정하면 안 된다. 계좌 해지·사용 제한·완전한 현재 사건 상태까지 모두 확인된 API라고 간주하지 않는다. 이 기존 조회 경로/서비스를 재사용한다.
- `external/incident/IncidentService.java`의 `hasDetection`/`isDetectionReleased`는 특정 거래와 계좌 기준이다. `readList`는 페이지 단위 사건 이력이다. 빈 페이지나 단일 거래 해제만으로 회원의 모든 미해결 사건이 없다고 판단할 수 없다. 전체 회원/계좌의 현재 제한을 집계하는 신뢰된 읽기 경계가 더 필요하다. Shadow 결과나 새 모델 판정을 이용 제한에 쓰지 않는다.
- `external/sms/SmsSender.java`의 `send(to,text)`는 실제 SOLAPI를 호출한다. 직접 호출하지 않았다. 기존 검증 연락처, 여신 목적, 회원·신청·약정 버전·challenge 연결과 만료/실패/일회성 검증을 함께 제공해야 하며 현재 신규 포트에는 실제 OTP 수명주기 구현이 없다. 기존 회원가입 OTP 정책은 그대로 둔다.
- `internal/ledger/LedgerService.create`는 SERIALIZABLE/별도 원장 트랜잭션, 소유권·계좌 인증, 입금 승인 원본 검증, 출금 제한 및 잔액 검사를 한다. 기존 입금/출금/이체 유형만 지원한다. `LedgerDepositVerifier.findApprovedChannel`은 참조·회원·계좌·금액을 대조한다. 여신을 일반 입금으로 위장하거나 승인 원본을 직접 INSERT하지 않는다.
- 같은 서비스의 `readRequest`/`readPosting`은 기존 요청 결과 조회 후보다. 요청 번호 최대 길이는 30이다. V018의 내부 upstream UUID를 그대로 36자 문자열로 보내면 안 된다. 실제 어댑터 구현 시 30자 이내의 영속적 요청 번호 매핑과 충돌 검증이 필요하다. UUID를 요청마다 다시 생성하거나 임의 절단하는 방식으로 복구를 구현하지 않는다.

## 자금 정합성 및 복구 설계

`fink_funding_intent`에는 party·거래 유형·멱등키 UNIQUE, 계약/계좌 소유자 FK, 외부 계좌 중복 소유 차단, 정수 원화, 고정 upstream 요청 ID, 변경 불가 요청 본문과 외부 참조를 둔다. 시작 상태는 PREPARED만 가능하다. 앱 임의 UPDATE나 완료 상태 INSERT는 거부한다.

상태 초안은 `PREPARED → REMOTE_UNKNOWN/REMOTE_CONFIRMED → CREDIT_COMMITTED → RECONCILED`, 실패 검토는 `REVIEW_REQUIRED`다. 미확정 결과를 PREPARED로 되돌려 새 요청을 보내지 않는다. 이는 **상태 저장 구조이며 실행 가능한 송금 saga/복구 Worker/대사 엔진은 아직 없다.** 상태 이름만으로 원장 반영이나 전체 금융 원자성이 보장되지는 않는다.

후속 구현은 기존 원장의 동일 요청 결과 확인을 우선한다. 기존 원장 성공 후 응답이 유실되면 같은 요청 ID로 조회하고 성공을 확정하기 전 새 지급이나 임의 보상 출금을 하지 않는다. 기존 원장 확인 후 여신 기장과 intent 성공 상태는 같은 여신 DB 트랜잭션에서 확정해야 한다. 기존 원장 성공/여신 실패는 확인된 원장 결과로 복구하고, 기존 원장 확정 전 여신 성공을 공개하지 않는다. 미확정 기간의 한도 예약, 상환 재원 예약, 계약/계좌 잠금 순서, 재시작 lease/retry, 일별 양쪽 원장 금액·회원·계좌·참조 대사도 구현·검증해야 한다. 서로 다른 DB의 로컬 트랜잭션만으로 원자성을 주장하지 않는다. 장시간 원격 호출 동안 여신 DB 행 잠금을 잡는 방식도 채택하지 않는다.

## 이번 검증과 미검증

- 최종 Java 관련 테스트 24건 통과: 기존 인증 13 + 신규 통합 11. 신규 중 MockMvc 1건에서 실제 Spring Security 필터 체인에 7개 요청을 적용해 미인증, 역할 혼용, 사원 승인, 팀장 경로, 준비 전 거부를 확인했다. TLS 인증서 증거와 JDBC는 mock이며 실제 로그인/직원 DB/신규 금융 HTTP 종단간 검증이 아니다.
- bootJar 성공. 기존 인출·상환 금융 엔진은 수정하지 않았고 기존 전체 금융 회귀를 반복하지 않았다. 이전 검증 결과를 재사용하며 새 금융 전송 경로의 회귀 통과로 주장하지 않는다.
- 별도의 새 PostgreSQL 클러스터/랜덤 포트/임시 DB에서 V018 초안 경계 16개 검사 통과. 멱등 party, STAFF 거부, 테스트/타인 계약 거부, 계좌 소유 FK 및 중복 소유 거부, 소수 원화·키 중복·초기 상태 건너뛰기·잘못된 상태 전이·참조 변조·삭제·앱 DML 거부를 확인했다. 자체 임시 DB만 제거하고 자체 클러스터만 종료했다. 테스트 클러스터 데이터/로그는 `.local/phase094-cluster-*`의 Git 제외 경로에 보존한다.
- 최초 기존 클러스터 내 임시 DB 시도는 HBA 정책 때문에 실패해 그 임시 DB를 정리했다. 기존 HBA는 수정하지 않고 새 전용 클러스터로 전환했다. Windows DPAPI 검사는 일반 샌드박스에서 실패해 승인된 실행 권한으로 수행했다. 읽기 전용 이력 검사 도구의 버전 001/1 정규화 오류도 수정한 뒤 체크섬을 재비교했다.
- 개발 DB를 읽기 전용으로 확인: V001~V017 성공 17개, 파일 체크섬 모두 일치, V018 없음. V001~V016 Git diff도 없다. 기존 금융/테스트 자료 삭제·초기화 없음.
- PHASE 09-3의 실제 격리 mTLS 검증 결과를 재사용한다. 이번 신규 경로의 실제 mTLS HTTP·기존 고객 로그인·직원 DB·실제 계좌·FDS·OTP/SMS·자금 전송·장애 복구 및 대사는 미검증/미구현이다.

## 추가 승인 요청 — 아직 변경하지 않은 팀 코드

1. `external-server/src/main/java/external/credit/CreditIdentityController.java`, `CreditIdentityClient.java`, `external-server/src/test/java/external/credit/CreditIdentityIntegrationTest.java`: 현재 identity 전용에서 명시적 허용 목록의 금융 조회 프록시로 확장. 기존 JWT/쿠키·CSRF·현재 직급·mTLS 검증을 유지하고 범용 임의 URL 프록시는 만들지 않는다. 기존 로그인/입출금에는 영향 없이 연동 요청만 실패하도록 한다. 새 경로 역할/소유권/설정 누락 회귀를 검증한다.
2. 신규 `external-server/src/main/java/external/credit/CreditPlatformSnapshotController.java`, `CreditPlatformSnapshotService.java`, `external-server/src/test/java/external/credit/CreditPlatformSnapshotIntegrationTest.java`: 기존 회원/계좌 조회 서비스를 재사용하여 인증된 회원의 계좌·현재 제한 관측을 제공. 연락처는 인증 목적에만 사용하고 금융 조회 응답에 불필요하게 노출하지 않는다. 현재 사건 전체 조회에 기존 메서드가 부족하면 `external-server/src/main/java/external/incident/IncidentRepository.java`의 읽기 전용 집계 쿼리 추가 범위를 함께 승인받아야 한다. 기존 FDS/소명 상태 전이와 권한은 변경하지 않는다.
3. 자금 전송은 아직 팀 코드 변경을 요청할 만큼 승인 원본·계좌 인증 위임 계약이 확정되지 않았다. `internal-server/src/main/java/internal/ledger/LedgerService.java`, `LedgerDepositVerifier.java`, `LedgerRequestStore.java`를 변경 후보로 한 별도 설계 검토가 필요하다. 여신 전용 승인 원본 및 요청/결과 조회 계약을 합의한 뒤 정확한 신규 handler/테이블/권한과 최소 diff를 다시 승인받는다. 일반 거래 검증의 예외 허용이나 기존 원장 직접 DML은 대안으로 사용하지 않는다. 팀 DB 신규 테이블/컬럼은 이번에 작성·실행하지 않았다.
4. 여신 DB V018 적용과 공통 party/FK·실제 계약 생성 경계 후속 설계를 별도로 승인받는다. 승인 시 대상은 `127.0.0.1:15432/fink_credit_dev`, 전용 migrator, 기존 도구의 `pg_runtime.py migrate`이나 **현재는 실행 금지**다. 생성한 bootJar에도 V018 초안이 포함되므로 자동 마이그레이션을 활성화해 임의 기동하지 않는다. V018 단독으로 실거래를 활성화할 수 없다.

실제 SMS를 위한 구현·발송 활성화도 별도 승인 사항이다. 지금 서버1 팀 코드 추가 수정, 실제 인증 통합 완료, 운영 금융 API 활성화로 보고하지 않는다. PHASE 09-5 화면 통합 착수 전 위 경계를 먼저 해결해야 한다.

## 전체 변경 파일 — 기존 PHASE 09-3 미커밋 포함 24개

신규 22, 수정 2, 삭제 0. 이번 단계에서 새로 만든 파일은 아래 7개이며 나머지 PHASE 09-3 파일은 보존했다. 이번 단계의 추가 수정은 FinkBridgeConfiguration, FinkIdentityAccess, FINK_AUTH_BRIDGE, PROGRESS다.

```text
credit-extension/credit-api/src/main/java/credit/integration/FinkFinanceController.java
credit-extension/credit-api/src/main/java/credit/integration/FinkPlatformBoundary.java
credit-extension/credit-api/src/test/java/credit/integration/FinkFinanceControllerTest.java
credit-extension/credit-api/src/test/java/credit/integration/FinkPlatformBoundaryTest.java
credit-extension/database/migrations/V018__fink_party_and_funding_boundary.sql
credit-extension/database/phase094_isolated_check.py
credit-extension/docs/PHASE094_INTEGRATION.md
```

기존 PHASE 09-3의 17개:

```text
credit-extension/credit-api/src/main/java/credit/config/SecurityConfiguration.java
credit-extension/credit-api/src/main/java/credit/config/FinkBridgeConfiguration.java
credit-extension/credit-api/src/main/java/credit/identity/FinkBridgeFilter.java
credit-extension/credit-api/src/main/java/credit/identity/FinkIdentity.java
credit-extension/credit-api/src/main/java/credit/identity/FinkIdentityAccess.java
credit-extension/credit-api/src/main/java/credit/identity/FinkIdentityController.java
credit-extension/credit-api/src/main/java/credit/identity/FinkIdentityRepository.java
credit-extension/credit-api/src/test/java/credit/identity/FinkBridgeTest.java
credit-extension/credit-api/src/test/java/credit/identity/FinkIdentityAccessTest.java
credit-extension/database/fink_bridge_mtls_check.py
credit-extension/database/migrations/V017__fink_identity_mapping.sql
credit-extension/database/tests/test_fink_identity.py
credit-extension/docs/FINK_AUTH_BRIDGE.md
credit-extension/docs/PROGRESS.md
external-server/src/main/java/external/credit/CreditIdentityClient.java
external-server/src/main/java/external/credit/CreditIdentityController.java
external-server/src/test/java/external/credit/CreditIdentityIntegrationTest.java
```

## 재개 지점

위 추가 승인 후 서버1 읽기 경계/허용 목록 프록시부터 연결한다. 기존 계정 로그인·현재 직급·계좌 소유권을 검증하고 공통 party 스키마/원장 승인 계약을 확정하기 전에는 실제 금융 실행을 열지 않는다. 재검증이 필요할 때만 `credit-extension/database`에서 `.venv\Scripts\python.exe -B phase094_isolated_check.py`를 실행한다. 이 명령은 별도 임시 클러스터만 만들며 개발 DB에 V018을 적용하지 않는다. 기존 전체 테스트와 PHASE 09-3 mTLS 테스트를 이유 없이 반복하지 않는다.
