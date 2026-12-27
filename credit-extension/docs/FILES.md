# 파일 관리와 최초 커밋 이력

## FINAL_RUNTIME current inventory

Original 37 pending files are preserved. Additional runtime-only SMS disabled guard and related test: 39 total (16 added, 23 modified, 0 deleted). Existing properties default behavior is preserved; only this local runtime opts out of SMS delivery. Bank DB/configuration/data/keys/backups/process records remain in ignored .local paths. No new demo runner or login UI. No Git staging/commit/push. The exact current list is:

```text
M credit-extension/credit-api/src/main/java/credit/integration/FinkFinanceController.java
M credit-extension/credit-api/src/main/java/credit/workflow/AnalysisService.java
M credit-extension/credit-api/src/test/java/credit/integration/FinkLiveEndToEndTest.java
M credit-extension/database/analysis_demo.py
M credit-extension/database/pg_runtime.py
M credit-extension/database/tests/live_funding_cases.py
M credit-extension/database/tests/test_bank_boundary.py
M credit-extension/docs/API_SPEC.md
M credit-extension/docs/FILES.md
M credit-extension/docs/FRONTEND_RUN.md
M credit-extension/docs/PROGRESS.md
M external-server/src/main/java/external/credit/CreditIdentityClient.java
M external-server/src/main/java/external/credit/CreditIdentityController.java
M external-server/src/main/java/external/security/SecurityConfig.java
M external-server/src/main/java/external/sms/SmsSender.java
M external-server/src/test/java/external/credit/CreditFundingIntegrationTest.java
M external-server/src/test/java/external/credit/CreditPlatformInternalIntegrationTest.java
M front/member-app/lib/screens/home/home.dart
M front/member-app/test/transfer_pending_test.dart
M front/member-app/web_dev_config.yaml
M front/staff-web/src/App.jsx
M front/staff-web/src/components/staff/StaffLayout.jsx
M front/staff-web/vite.config.js
A credit-extension/credit-api/src/main/java/credit/integration/FinkAnalysisController.java
A credit-extension/database/migrations/V028__fink_analysis_source.sql
A external-server/src/main/java/external/credit/CreditLocalTlsConfiguration.java
A external-server/src/test/java/external/credit/CreditLocalTlsConfigurationTest.java
A external-server/src/test/java/external/sms/SmsSenderTest.java
A front/member-app/lib/api/credit_api.dart
A front/member-app/lib/screens/credit/credit_home.dart
A front/member-app/lib/screens/credit/credit_manage.dart
A front/member-app/lib/screens/credit/credit_money.dart
A front/member-app/lib/screens/credit/credit_widgets.dart
A front/member-app/test/credit_integration_test.dart
A front/staff-web/src/api/creditApi.js
A front/staff-web/src/pages/staff/credit/CreditDesk.jsx
A front/staff-web/src/pages/staff/credit/credit.css
A front/staff-web/test/credit-browser.test.mjs
A front/staff-web/test/credit-member-browser.test.mjs
```

## PHASE 09-5 FINAL current inventory

Base: hyunmin/eb74c141068c26d23aa0a0a6680229abdb2203c6. The original 16 files are preserved and extended within the latest approval. Current inventory: 15 added, 22 modified, 0 deleted, 37 total. No Git staging/commit/push. This section supersedes older phase counts below.

- Existing Fink customer Flutter: one authenticated app, product/application/agreement/dashboard/finance/recovery/interest/mandates/lifecycle/AI screens.
- Existing Fink employee React: existing login/layout/CSRF, review/contracts/extensions/recovery. Browser fixtures exist only in test files.
- Credit and server1: minimal query/proxy/serialization updates, existing local mTLS boundary and FINK analysis source V028.
- Existing runtime tools: service-only ai/bridge commands; no new demo runner or TEST account creation.
- Documentation: API_SPEC, PROGRESS and FRONTEND_RUN. V001-V027, bank credit-funding.sql/init.sql, internal-server, AI models and deployment files are unchanged. Secrets, private certificates, backups, builds and screenshots stay in existing ignored paths.

```text
M credit-extension/credit-api/src/main/java/credit/integration/FinkFinanceController.java
M credit-extension/credit-api/src/main/java/credit/workflow/AnalysisService.java
M credit-extension/credit-api/src/test/java/credit/integration/FinkLiveEndToEndTest.java
M credit-extension/database/analysis_demo.py
M credit-extension/database/pg_runtime.py
M credit-extension/database/tests/live_funding_cases.py
M credit-extension/database/tests/test_bank_boundary.py
M credit-extension/docs/API_SPEC.md
M credit-extension/docs/FILES.md
M credit-extension/docs/FRONTEND_RUN.md
M credit-extension/docs/PROGRESS.md
M external-server/src/main/java/external/credit/CreditIdentityClient.java
M external-server/src/main/java/external/credit/CreditIdentityController.java
M external-server/src/main/java/external/security/SecurityConfig.java
M external-server/src/test/java/external/credit/CreditFundingIntegrationTest.java
M external-server/src/test/java/external/credit/CreditPlatformInternalIntegrationTest.java
M front/member-app/lib/screens/home/home.dart
M front/member-app/test/transfer_pending_test.dart
M front/member-app/web_dev_config.yaml
M front/staff-web/src/App.jsx
M front/staff-web/src/components/staff/StaffLayout.jsx
M front/staff-web/vite.config.js
A credit-extension/credit-api/src/main/java/credit/integration/FinkAnalysisController.java
A credit-extension/database/migrations/V028__fink_analysis_source.sql
A external-server/src/main/java/external/credit/CreditLocalTlsConfiguration.java
A external-server/src/test/java/external/credit/CreditLocalTlsConfigurationTest.java
A front/member-app/lib/api/credit_api.dart
A front/member-app/lib/screens/credit/credit_home.dart
A front/member-app/lib/screens/credit/credit_manage.dart
A front/member-app/lib/screens/credit/credit_money.dart
A front/member-app/lib/screens/credit/credit_widgets.dart
A front/member-app/test/credit_integration_test.dart
A front/staff-web/src/api/creditApi.js
A front/staff-web/src/pages/staff/credit/CreditDesk.jsx
A front/staff-web/src/pages/staff/credit/credit.css
A front/staff-web/test/credit-browser.test.mjs
A front/staff-web/test/credit-member-browser.test.mjs
```

## PHASE 09-5 A~E 현재 변경 목록

기준 hyunmin/eb74c141068c26d23aa0a0a6680229abdb2203c6 clean. 아래 현재 목록은 이전51개 커밋 목록과 합산하지 않는다. V022~V027은 백업/임시 복원 후 승인된 개발DB에 적용했다. V028은 임시DB에서만 검증하며 개발DB 미적용이다. 운영용 실행기·demo runner·Flutter/React·은행DB2 SQL·기존 migration·배포 파일은 변경하지 않았다. 개인키/백업/실행 증거는 기존 Git 제외 경로다.

역할: CreditLocalTlsConfiguration은 기본 HTTPS/mTLS와 루프백 HTTP8080 분리, SecurityConfig는 HTTP 내부경로 차단, 관련 테스트는 실제 로컬 인증서·양 리스너 및 기존 인증 회귀를 검증한다. FinkAnalysisController/서버1 Identity 허용 목록은 기존 고객 JWT의 분석 요청/결과 경계다. AnalysisService는 미관측 cash null을 모델에 보존하며 V028은 실제 FINK party/booking의 조회 원본을 확장한다. 모델·전처리·특징 순서 변경/학습은 없다. 기존 격리 도구와 통합 테스트를 확장해 실제 FastAPI 요청/중복/소유권을 검증한다.

```text
A credit-extension/credit-api/src/main/java/credit/integration/FinkAnalysisController.java
M credit-extension/credit-api/src/main/java/credit/workflow/AnalysisService.java
M credit-extension/credit-api/src/test/java/credit/integration/FinkLiveEndToEndTest.java
A credit-extension/database/migrations/V028__fink_analysis_source.sql
M credit-extension/database/tests/live_funding_cases.py
M credit-extension/database/tests/test_bank_boundary.py
M credit-extension/docs/API_SPEC.md
M credit-extension/docs/FILES.md
M credit-extension/docs/PROGRESS.md
M external-server/src/main/java/external/credit/CreditIdentityClient.java
M external-server/src/main/java/external/credit/CreditIdentityController.java
A external-server/src/main/java/external/credit/CreditLocalTlsConfiguration.java
M external-server/src/main/java/external/security/SecurityConfig.java
M external-server/src/test/java/external/credit/CreditFundingIntegrationTest.java
A external-server/src/test/java/external/credit/CreditLocalTlsConfigurationTest.java
M external-server/src/test/java/external/credit/CreditPlatformInternalIntegrationTest.java
```

## PHASE 09-4G-2/G-3/H 승인 후 현재 작업 목록

기준 `hyunmin/1a4fb385003f402ccf89ad01d8bf7582556910cd`. 중단 전35개 변경을 보존했다. 아래는 현재 전체 **신규25·수정26·삭제0, 총51개**이며 Git 스테이징/커밋/푸시는 하지 않았다. 아래 과거 단계 목록과 합산하지 않는다. 테스트 DB/인증서/키/로그/Gradle 캐시는 기존 Git 제외 경로에만 존재한다.

은행 자금 경계·계좌 lifecycle/credential·별도 자동 출금 약정에 이어 실제 FINK 활성화·영속 승인/충당·Bank/Booking·FinanceJobs·연장/종료·팀장 확인 복구를 연결했다. V022~V027과 은행 SQL은 새 임시 DB에서만 검증했다. 실제 개발/팀 DB 적용 및 운영 회원·Redis/PIN·FDS·SMS 검증까지 완료됐다는 뜻은 아니다.

```text
M credit-extension/credit-api/src/main/java/credit/config/FinkFundingConfiguration.java
M credit-extension/credit-api/src/main/java/credit/config/FinkPlatformConfiguration.java
M credit-extension/credit-api/src/main/java/credit/integration/FinkAgreementService.java
A credit-extension/credit-api/src/main/java/credit/integration/FinkBankBooking.java
M credit-extension/credit-api/src/main/java/credit/integration/FinkFinanceController.java
A credit-extension/credit-api/src/main/java/credit/integration/FinkFundingController.java
M credit-extension/credit-api/src/main/java/credit/integration/FinkFundingRepository.java
M credit-extension/credit-api/src/main/java/credit/integration/FinkFundingWorker.java
A credit-extension/credit-api/src/main/java/credit/integration/FinkLifecycleController.java
A credit-extension/credit-api/src/main/java/credit/integration/FinkLiveFinanceService.java
M credit-extension/credit-api/src/main/java/credit/integration/FinkPlatformClient.java
M credit-extension/credit-api/src/main/java/credit/workflow/FinanceJobs.java
M credit-extension/credit-api/src/test/java/credit/integration/FinkContinuationTest.java
A credit-extension/credit-api/src/test/java/credit/integration/FinkLiveEndToEndTest.java
A credit-extension/database/migrations/V022__fink_contact_bound_agreement.sql
A credit-extension/database/migrations/V023__fink_committed_bank_receipts.sql
A credit-extension/database/migrations/V024__live_funding_and_booking.sql
A credit-extension/database/migrations/V025__live_finance_recovery_and_mandates.sql
A credit-extension/database/migrations/V026__live_contract_lifecycle.sql
A credit-extension/database/migrations/V027__confirmed_funding_review_recovery.sql
M credit-extension/database/phase094b_full_check.py
M credit-extension/database/phase094cd_check.py
A credit-extension/database/tests/live_funding_cases.py
A credit-extension/database/tests/test_bank_boundary.py
M credit-extension/docs/API_SPEC.md
M credit-extension/docs/FILES.md
M credit-extension/docs/PROGRESS.md
M external-server/src/main/java/external/credit/CreditAgreementSmsService.java
A external-server/src/main/java/external/credit/CreditFundingClient.java
A external-server/src/main/java/external/credit/CreditFundingController.java
A external-server/src/main/java/external/credit/CreditFundingService.java
M external-server/src/main/java/external/credit/CreditIdentityClient.java
M external-server/src/main/java/external/credit/CreditIdentityController.java
M external-server/src/main/java/external/credit/CreditPlatformSnapshotService.java
M external-server/src/main/java/external/member/dto/MyInfoResponse.java
M external-server/src/main/java/external/security/SecurityConfig.java
A external-server/src/test/java/external/credit/CreditFundingIntegrationTest.java
M external-server/src/test/java/external/credit/CreditIdentityIntegrationTest.java
M external-server/src/test/java/external/credit/CreditPlatformInternalIntegrationTest.java
A internal-server/src/main/java/internal/account/CreditAccountStateRepository.java
A internal-server/src/main/java/internal/ledger/CreditFundingApprovalRepository.java
A internal-server/src/main/java/internal/ledger/CreditFundingController.java
A internal-server/src/main/java/internal/ledger/CreditFundingService.java
M internal-server/src/main/java/internal/ledger/LedgerService.java
A internal-server/src/main/java/internal/ledger/dto/CreditFundingRequest.java
A internal-server/src/main/java/internal/ledger/dto/CreditFundingResult.java
M internal-server/src/main/java/internal/member/MemberService.java
M internal-server/src/main/java/internal/member/dto/ProfileResponse.java
M internal-server/src/main/java/internal/security/SecurityConfig.java
A internal-server/src/main/resources/db/credit-funding.sql
A internal-server/src/test/java/internal/ledger/CreditFundingIntegrationTest.java
```

역할별 변경: 은행 SQL/Java/테스트는 승인 서명·계좌 위임·부모/하위 원장과 결과를 같은 은행 트랜잭션으로 연결한다. 서버1은 고정 경로 중계·현재 직원/체험 계정·계좌 상태·연락처 증거·고객 약정/철회를 연결한다. credit의 FinkBankBooking은 HTTP 바깥에서 금융 잠금을 보유하지 않고, DB 제한 함수 안에서 현재 fencing·불변 결과·분개·원금·청구 충당·예약 소비·CREDIT_COMMITTED를 원자 확정한다. FinkLiveFinanceService와 FinanceJobs의 FINK 분기는 기존 TEST 엔진과 이자/청구 정책을 재사용하고 재시작·미확정·채무 예약을 관리한다. V026은 기존 연장 표를 공통 party와 결합하며 V027은 검증된 은행 성공만의 팀장 복구 경계를 추가한다. V001~V021 원본·Flutter/React·배포·AI 소스는 변경하지 않았다. 전체 결과와 환경 제약은 PROGRESS.md 최신 항목을 따른다.

## PHASE 09-4G-1 승인안 변경 목록

사용자 추가 요구의 실제 은행 이자 자동 납부/FinanceJobs 보존 범위는 PHASE094G_LEDGER_PLAN.md 9절에 반영했다. 현재 변경 파일 수는 아래3개 그대로이며 새 코드·DDL·실행기는 추가하지 않았다.

기준 hyunmin/6569ea5ea79eedb35042c1180ca57dceb8159ca3 clean. 신규1·수정2·삭제0, 모두 문서. 코드/SQL/설정/테스트 실행기 변경 없음. 이전 단계의11개는 현재 커밋에 포함된 과거 목록이다.

```text
A credit-extension/docs/PHASE094G_LEDGER_PLAN.md
M credit-extension/docs/PROGRESS.md
M credit-extension/docs/FILES.md
```

서버2/DB2·서버1·credit의 구체적인 구현 허용 목록과 API/권한 승인안은 [PHASE094G_LEDGER_PLAN.md](PHASE094G_LEDGER_PLAN.md)를 따른다. 이 목록은 아직 운영 코드 수정 승인을 받았다는 뜻이 아니다.

## PHASE 09-4E~H 현재 변경 목록

기준 hyunmin/9b3ff0732ea1fc5d6366f1336135d9786535a6e4 clean에서 시작. 아래11개만 변경하며 이전51개는 이미 기준 커밋에 포함돼 있다. 신규5·수정6·삭제0. 서버2/Flutter/React/배포/마이그레이션 SQL 미수정. backup/log/test 산출물은 기존 Git 제외 경로에만 저장한다.

```text
M external-server/src/main/java/external/credit/CreditIdentityClient.java
M external-server/src/main/java/external/credit/CreditIdentityController.java
M external-server/src/main/java/external/security/SecurityConfig.java
M external-server/src/main/java/external/sms/SmsSender.java
A external-server/src/main/java/external/credit/CreditPlatformInternalController.java
A external-server/src/main/java/external/credit/CreditAgreementSmsController.java
A external-server/src/main/java/external/credit/CreditAgreementSmsService.java
A external-server/src/test/java/external/credit/CreditPlatformInternalIntegrationTest.java
A external-server/src/test/java/external/credit/CreditAgreementSmsIntegrationTest.java
M credit-extension/docs/PROGRESS.md
M credit-extension/docs/FILES.md
```

서버2 추가 승인안: internal-server/src/main/java/internal/ledger/ 아래 LedgerService.java, LedgerDepositVerifier.java, LedgerRequestStore.java, JdbcLedgerRequestStore.java, LedgerAccountAuthentication.java와 신규 CreditFundingController/Service/ApprovalRepository; internal-server/src/main/java/internal/security/SecurityConfig.java의 정확한 mTLS API 경로. DB2에는 여신 승인·인증 위임·operation UNIQUE/request_no varchar(30) UNIQUE/원장 참조 sidecar 표와 최소 GRANT가 필요하다. 현재 전혀 변경하지 않았다. 기존 소유권·비밀번호 잠금·동결·FDS·입금 승인/원장 트랜잭션을 유지하는 전용 경로여야 하며 정상 성공 원장을 직접 INSERT하는 우회는 금지한다. 실제 Bank/Booking 연결 후 양쪽 결과 대사·응답 유실/원격 성공 후 로컬 실패 복구를 검증해야 한다.

별도 계좌 상태 원본 승인은 internal-server/src/main/java/internal/account/AccountEntity.java의 해지/lifecycle 상태 정의 및 신뢰 조회 DTO/서비스/Controller 범위를 먼저 확정해야 한다. 현재 Entity에 해당 필드가 없으므로 단순 계좌 존재=ACTIVE를 적용하지 않는다. 신규 schema/정책 확정 전에는 차단을 유지한다. 기존 연락처 변경 검증/체험 직원 권한과 Flutter 선택계좌 null 회귀는 PROGRESS.md의 미완료 항목을 따른다.

## 09-4B 후속 연속 작업 — 최종 전체 미커밋 목록

<!-- CONTINUOUS_FILES_BEGIN -->

기준 `hyunmin/1eaa2e2`. 신규 34·수정 17·삭제0, 총 51개다. M은 기존 추적 파일 수정, A는 미추적 신규 파일이다. 09-4B 완료 당시17개를 포함하며 이번 후속 작업만의 수가 아니다. 서버1 7개는 당시 해시를 유지했고 그 밖의 기존 팀 코드는 변경하지 않았다. docs/PHASE094B_INTEGRATION.md의17개 목록은 그 단계의 보존 기록이다.

### 기존 승인된 09-4B 서버1 파일 — 추가 수정 없음 (7개)

```text
M external-server/src/main/java/external/credit/CreditIdentityClient.java
M external-server/src/main/java/external/credit/CreditIdentityController.java
A external-server/src/main/java/external/credit/CreditPlatformSnapshotController.java
A external-server/src/main/java/external/credit/CreditPlatformSnapshotService.java
M external-server/src/main/java/external/incident/IncidentRepository.java
M external-server/src/test/java/external/credit/CreditIdentityIntegrationTest.java
A external-server/src/test/java/external/credit/CreditPlatformSnapshotIntegrationTest.java
```

### 독립 Java·DB·검증 (20개)

```text
A credit-extension/credit-api/src/main/java/credit/config/FinkFundingConfiguration.java
A credit-extension/credit-api/src/main/java/credit/config/FinkPlatformConfiguration.java
M credit-extension/credit-api/src/main/java/credit/identity/FinkIdentityAccess.java
A credit-extension/credit-api/src/main/java/credit/integration/FinkAgreementController.java
A credit-extension/credit-api/src/main/java/credit/integration/FinkAgreementService.java
A credit-extension/credit-api/src/main/java/credit/integration/FinkApplicationService.java
M credit-extension/credit-api/src/main/java/credit/integration/FinkFinanceController.java
A credit-extension/credit-api/src/main/java/credit/integration/FinkFundingRepository.java
A credit-extension/credit-api/src/main/java/credit/integration/FinkFundingWorker.java
A credit-extension/credit-api/src/main/java/credit/integration/FinkPlatformClient.java
A credit-extension/credit-api/src/main/java/credit/integration/FinkRestrictionReader.java
A credit-extension/credit-api/src/test/java/credit/integration/FinkContinuationTest.java
M credit-extension/credit-api/src/test/java/credit/integration/FinkFinanceControllerTest.java
A credit-extension/credit-api/src/test/java/credit/integration/FinkPlatformMtlsTest.java
A credit-extension/database/migrations/V019__common_party_and_fink_applications.sql
A credit-extension/database/migrations/V020__fink_agreement_challenges.sql
A credit-extension/database/migrations/V021__funding_leases_and_reservations.sql
A credit-extension/database/phase094b_full_check.py
A credit-extension/database/phase094cd_check.py
A credit-extension/database/platform_fixture_check.py
```

### 독립 Flutter·React·브라우저 확인 (17개)

```text
A credit-extension/frontend/member-app/assets/fink-logo.png
A credit-extension/frontend/member-app/lib/credit_state.dart
M credit-extension/frontend/member-app/lib/finance_view.dart
M credit-extension/frontend/member-app/lib/main.dart
A credit-extension/frontend/member-app/lib/member_home.dart
A credit-extension/frontend/member-app/lib/pending_storage_stub.dart
A credit-extension/frontend/member-app/lib/pending_storage_web.dart
M credit-extension/frontend/member-app/pubspec.lock
M credit-extension/frontend/member-app/pubspec.yaml
A credit-extension/frontend/member-app/test/credit_state_test.dart
A credit-extension/frontend/preview_server.mjs
A credit-extension/frontend/staff-web/public/fink-logo.png
M credit-extension/frontend/staff-web/src/main.jsx
A credit-extension/frontend/staff-web/src/staff_api.js
A credit-extension/frontend/staff-web/src/workspace.css
A credit-extension/frontend/staff-web/src/workspace.jsx
A credit-extension/frontend/staff-web/ui-review.mjs
```

### 누적 설계·실행·체크포인트 문서 (7개)

```text
M credit-extension/docs/API_SPEC.md
M credit-extension/docs/FILES.md
M credit-extension/docs/FINK_AUTH_BRIDGE.md
M credit-extension/docs/FRONTEND_RUN.md
A credit-extension/docs/PHASE094B_INTEGRATION.md
A credit-extension/docs/PHASE094CD_UI.md
M credit-extension/docs/PROGRESS.md
```

이 목록의 합집합은 51개이고 파일 중복은 없다. 실제 금융 연결/모의 검증·개발DB/서버1·서버2/기존 앱 추가 승인안은 [PHASE094CD_UI.md](PHASE094CD_UI.md), 실행 범위는 [FRONTEND_RUN.md](FRONTEND_RUN.md)를 따른다. runtime/CA·키/DPAPI/DB/빌드/node_modules/스크린샷은 Git 제외이며 커밋 대상이 아니다. Git 스테이징·커밋·푸시는 수행하지 않았다.

<!-- CONTINUOUS_FILES_END -->

## PHASE 08 재개 후 최종 변경

hyunmin/37bd2cc 기준 신규15·수정5·삭제0, 총20개. 기존15개 미커밋을 포함한다. 1번 고객 UI→2번 직원/통합 실행→3번 문서 순서를 권장한다. Flutter analyze/Web build·React build·브라우저20검사와 자체 서비스 종료를 검증했다. 전체 고객 화면 클릭/장기 금융 시나리오는 직접 테스트 경계이며 FRONTEND_RUN.md에 명시한다. Git 스테이징·커밋·푸시는 하지 않았다.

1. `feat(credit-ui): 고객 금융 카드·차트와 계약 관리 화면 구현`
2. `feat(credit-ui): 직원 금융 관리와 통합 실행·브라우저 검증 추가`
3. `docs(credit): 프론트엔드 실행·검증 결과와 직접 확인 범위 정리`

<!-- PHASE08_FINAL_BEGIN -->
### Commit 1 (7 files)

```text
credit-extension/frontend/member-app/README.md
credit-extension/frontend/member-app/lib/finance_view.dart
credit-extension/frontend/member-app/lib/main.dart
credit-extension/frontend/member-app/pubspec.lock
credit-extension/frontend/member-app/pubspec.yaml
credit-extension/frontend/member-app/serve.mjs
credit-extension/frontend/member-app/web/index.html
```

### Commit 2 (10 files)

```text
credit-extension/database/analysis_demo.py
credit-extension/frontend/staff-web/README.md
credit-extension/frontend/staff-web/browser-check.mjs
credit-extension/frontend/staff-web/index.html
credit-extension/frontend/staff-web/package-lock.json
credit-extension/frontend/staff-web/package.json
credit-extension/frontend/staff-web/src/main.jsx
credit-extension/frontend/staff-web/src/management.jsx
credit-extension/frontend/staff-web/src/style.css
credit-extension/frontend/staff-web/vite.config.js
```

### Commit 3 (3 files)

```text
credit-extension/docs/FILES.md
credit-extension/docs/FRONTEND_RUN.md
credit-extension/docs/PROGRESS.md
```
<!-- PHASE08_FINAL_END -->

아래 부분 구현 목록은 재개 이전 이력이다. 모델/비밀값/node_modules/dist/빌드/브라우저 캡처/캐시는 커밋 대상이 아니다.

## PHASE 08 부분 구현 — 최종 커밋 준비 아님

hyunmin/37bd2cc 기준. 신규11·수정4·삭제0, 총15개. Flutter analyze/build·실제 브라우저 흐름이 미검증이므로 최종 커밋은 보류를 권장한다. 현재 복구/검토를 위한 분류는 아래와 같으며 실제 Git 스테이징은 하지 않았다.

고객 앱 5개 — `feat(credit-ui): 고객 여신 화면과 로컬 프록시 초안 추가`

```text
credit-extension/frontend/member-app/README.md
credit-extension/frontend/member-app/pubspec.yaml
credit-extension/frontend/member-app/lib/main.dart
credit-extension/frontend/member-app/web/index.html
credit-extension/frontend/member-app/serve.mjs
```

직원 웹 7개 — `feat(credit-ui): 독립 직원 심사·조회 화면 초안 추가`

```text
credit-extension/frontend/staff-web/README.md
credit-extension/frontend/staff-web/package.json
credit-extension/frontend/staff-web/package-lock.json
credit-extension/frontend/staff-web/index.html
credit-extension/frontend/staff-web/vite.config.js
credit-extension/frontend/staff-web/src/main.jsx
credit-extension/frontend/staff-web/src/style.css
```

문서 3개 — `docs(credit): 화면 구현 체크포인트와 미검증 범위 기록`

```text
credit-extension/docs/PROGRESS.md
credit-extension/docs/FILES.md
credit-extension/docs/FRONTEND_RUN.md
```

정확한 구현/미완료 범위는 FRONTEND_RUN.md에 있다. node_modules/dist/빌드/캐시/비밀값은 포함하지 않는다. 아래 PHASE 06·07 목록은 사용자 커밋 완료 이력이다.

## PHASE 06·07 최종 변경 및 권장 커밋

기준선 hyunmin/f4d456d. 신규16·수정8·삭제0, 총24개다. 최초 미커밋12개를 포함한다. 아래 세 커밋은 순서대로 적용하며 실제 스테이징·커밋·푸시는 수행하지 않았다. 모델·합성 원본·평가 산출물은 .local/credit-risk에 생성하므로 포함하지 않는다. 학습 코드와 명세로 재생성한다.

1. `feat(credit-ai): 금융 특징·합성 위험 모델과 보호된 분석 API 구현` — Python 13개. 기존 금융 DB에 접속하지 않는 독립 학습·서빙·Worker 코드이며 직접 FastAPI 경로로 검증했다.
2. `feat(credit): 읽기 전용 금융 분석과 결과 저장·서비스 연동 추가` — DB/Java/실행 검증 7개. 첫 커밋의 FastAPI 계약에 의존한다. 실행 전에 V016을 승인된 신규 DB에 적용해야 하며 금융 원장 변경 경로는 추가하지 않는다.
3. `docs(credit): 분석 모델 평가와 실행·API 검증 결과 정리` — 문서4개. 위 두 커밋의 실제 구현과 환경 제약을 설명한다.

<!-- PHASE067_FILES_BEGIN -->
### Commit 1 (13 files)

```text
A credit-extension/credit-ai/credit_ai/features.py
A credit-extension/credit-ai/credit_ai/inference.py
A credit-extension/credit-ai/credit_ai/train.py
A credit-extension/credit-ai/credit_ai/verify_model.py
A credit-extension/credit-ai/credit_ai/worker.py
A credit-extension/credit-ai/requirements-analysis-api.txt
A credit-extension/credit-ai/requirements-ml.txt
A credit-extension/credit-ai/tests/test_explanation.py
A credit-extension/credit-ai/tests/test_features.py
A credit-extension/credit-ai/tests/test_worker.py
M credit-extension/credit-ai/credit_ai/__main__.py
M credit-extension/credit-ai/credit_ai/app.py
M credit-extension/credit-ai/tests/test_health.py
```

### Commit 2 (7 files)

```text
A credit-extension/credit-api/src/main/java/credit/workflow/AnalysisController.java
A credit-extension/credit-api/src/main/java/credit/workflow/AnalysisService.java
A credit-extension/database/analysis_demo.py
A credit-extension/database/analysis_http_check.py
A credit-extension/database/migrations/V016__read_only_analysis_snapshots.sql
A credit-extension/database/tests/test_analysis.py
M credit-extension/credit-api/src/main/java/credit/config/LocalDemoConfiguration.java
```

### Commit 3 (4 files)

```text
M credit-extension/docs/API_SPEC.md
M credit-extension/docs/FILES.md
M credit-extension/docs/ML_DESIGN.md
M credit-extension/docs/PROGRESS.md
```
<!-- PHASE067_FILES_END -->

검증: Python8건·Java70건·PostgreSQL194건·기존 금융 HTTP179개·분석 HTTP58개 및 bootJar 성공. Redis 실연동과 Python3.12 실행은 미검증이다. 금융 및 기존 팀 코드 변경은 없다. 이하 파일 분류는 이미 커밋된 과거 단계 또는 진행 중 이력이다.

## PHASE 06·07 부분 구현 (최종 커밋 준비 아님)

신규 6·수정 6·삭제0. 신규는 credit-ai/credit_ai/{features,inference,train}.py, credit-ai/{requirements-analysis-api,requirements-ml}.txt, credit-ai/tests/test_features.py다. 수정은 credit-ai/credit_ai/app.py, credit-ai/tests/test_health.py, docs/{PROGRESS,ML_DESIGN,API_SPEC,FILES}.md다. 모델·평가는 .local/credit-risk에 있어 Git에서 제외된다. 금융 엔진과 마이그레이션은 변경하지 않았다. 전체 연동/회귀 후 정확한 최종 커밋 분류를 확정한다.

## PHASE 05 최종 변경 및 권장 커밋

기준선 hyunmin/9db16af. 신규 18·수정 16·삭제 0, 변경 34개이며 정확한 경로/상태는 아래와 같다. 에이전트는 스테이징/커밋/푸시를 수행하지 않았다. 적용된 V001~V015는 불변이다.

1. `feat(credit): 이자 청구·충당·연장 및 작업 복구 DB 보호 추가` — 신규 마이그레이션 7개와 실제 PostgreSQL 테스트 4개, 총 11개. 단계별 적용/데이터 보호의 완결 단위다.
2. `feat(credit): 금융 생애주기와 자동 처리 REST 통합` — Java/실행/HTTP 17개. 1번 SQL에 의존하며 기존 금융 엔진을 확장한다. 로컬 프로파일/인증/OTP 전달/스케줄러 기동을 함께 관리한다.
3. `docs(credit): PHASE 05 정책·검증·직접 테스트 안내 갱신` — 문서 6개. 1·2번 구현과 결과를 설명한다.

<!-- PHASE05_FILES_BEGIN -->
### Commit 1 (11 files)

```text
A credit-extension/database/migrations/V009__daily_interest_and_rate_history.sql
A credit-extension/database/migrations/V010__interest_invoices.sql
A credit-extension/database/migrations/V011__interest_payments_and_allocation.sql
A credit-extension/database/migrations/V012__lifecycle_and_finance_guards.sql
A credit-extension/database/migrations/V013__finance_jobs_and_final_guards.sql
A credit-extension/database/migrations/V014__recovery_and_review_boundaries.sql
A credit-extension/database/migrations/V015__bind_extension_approved_conditions.sql
A credit-extension/database/tests/test_billing.py
A credit-extension/database/tests/test_finance_lifecycle.py
A credit-extension/database/tests/test_finance_payment.py
A credit-extension/database/tests/test_interest.py
```

### Commit 2 (17 files)

```text
M credit-extension/credit-api/src/main/java/credit/config/ContractConfiguration.java
A credit-extension/credit-api/src/main/java/credit/config/FinanceJobConfiguration.java
M credit-extension/credit-api/src/main/java/credit/config/LocalDemoConfiguration.java
M credit-extension/credit-api/src/main/java/credit/drawdown/domain/DrawdownError.java
M credit-extension/credit-api/src/main/java/credit/drawdown/service/DrawdownService.java
A credit-extension/credit-api/src/main/java/credit/interest/DailyInterestService.java
A credit-extension/credit-api/src/main/java/credit/interest/InterestCalculation.java
M credit-extension/credit-api/src/main/java/credit/workflow/AgreementService.java
M credit-extension/credit-api/src/main/java/credit/workflow/CreditWorkflowController.java
A credit-extension/credit-api/src/main/java/credit/workflow/FinanceController.java
A credit-extension/credit-api/src/main/java/credit/workflow/FinanceJobs.java
A credit-extension/credit-api/src/main/java/credit/workflow/FinanceService.java
M credit-extension/credit-api/src/main/java/credit/workflow/WorkflowService.java
M credit-extension/credit-api/src/main/java/credit/workflow/WorkflowStore.java
A credit-extension/credit-api/src/test/java/credit/interest/InterestCalculationTest.java
M credit-extension/database/demo.py
M credit-extension/database/http_demo_check.py
```

### Commit 3 (6 files)

```text
M credit-extension/docs/API_SPEC.md
M credit-extension/docs/BILLING_AND_SCHEDULING.md
M credit-extension/docs/FILES.md
M credit-extension/docs/PRODUCT_POLICY.md
M credit-extension/docs/PROGRESS.md
M credit-extension/docs/TALEND_LOCAL_DEMO.md
```
<!-- PHASE05_FILES_END -->

아래 기록은 이전 중단 지점과 사용자 커밋 완료 단계의 이력이다.

## PHASE 05 진행 중 — 아직 전체 커밋 준비 완료 아님

기준선 hyunmin/9db16af. 아래 신규 7·수정 6·삭제 0개는 부분 구현이며 PHASE 05 최종 커밋 분류가 아니다. V009/V010은 이미 적용되어 이후 수정하지 않는다. 전체 금융 통합·회귀 완료 후 최종 커밋 단위를 확정한다. 현재 임시 분류는 DB/PG 검증 → Java 일별 이자 → 정책/진행 기록 순서다.

```text
A credit-extension/database/migrations/V009__daily_interest_and_rate_history.sql
A credit-extension/database/migrations/V010__interest_invoices.sql
A credit-extension/database/tests/test_interest.py
A credit-extension/database/tests/test_billing.py
A credit-extension/credit-api/src/main/java/credit/interest/InterestCalculation.java
A credit-extension/credit-api/src/main/java/credit/interest/DailyInterestService.java
A credit-extension/credit-api/src/test/java/credit/interest/InterestCalculationTest.java
M credit-extension/credit-api/src/main/java/credit/config/ContractConfiguration.java
M credit-extension/docs/PROGRESS.md
M credit-extension/docs/API_SPEC.md
M credit-extension/docs/PRODUCT_POLICY.md
M credit-extension/docs/BILLING_AND_SCHEDULING.md
M credit-extension/docs/FILES.md
```

다음 PHASE 04 목록은 이전 사용자 커밋 완료 이력이다.

## PHASE 04 현재 변경 목록 및 권장 커밋

기준선 hyunmin/bca4cac, PHASE 03-03은 사용자 커밋 완료 상태다. 현재 신규 17·수정 13·삭제 0, 변경 30개/전체 관리 후보 124개다. 아래 목록은 저장소 루트 기준 정확한 경로다. 스테이징·커밋은 하지 않았다. 과거 단계 숫자는 당시 기록이다.

1. `feat(credit): 신청·직원 심사·약정 OTP 데이터 경로 추가` — DB 함수/제약과 실제 PG 검증의 완결 단위. 기존 API 차단은 유지되며 V001~V005는 불변이다.
2. `feat(credit): 로컬 인증과 여신 REST 및 금융 엔진 통합` — 1번의 SQL에 의존한다. Java 서비스/테스트·전용 실행 도구·HTTP 검증을 함께 포함해야 DPAPI OTP 전달과 로컬 실행이 완결된다.
3. `docs(credit): PHASE 04 검증 결과와 Talend 직접 테스트 안내` — 1·2번 구현/검증을 설명하는 문서 묶음이다. API 명세·테스트 정책·운영 한계를 함께 관리한다.

<!-- PHASE04_FILES_BEGIN -->

### Commit 1 (4 files)

```text
A credit-extension/database/migrations/V006__credit_applications.sql
A credit-extension/database/migrations/V007__staff_review.sql
A credit-extension/database/migrations/V008__agreement_otp_activation.sql
A credit-extension/database/tests/test_workflow.py
```

### Commit 2 (15 files)

```text
M credit-extension/credit-api/src/main/java/credit/common/exception/GlobalExceptionHandler.java
M credit-extension/credit-api/src/main/java/credit/config/ContractConfiguration.java
A credit-extension/credit-api/src/main/java/credit/config/LocalDemoConfiguration.java
M credit-extension/credit-api/src/main/java/credit/config/SecurityConfiguration.java
A credit-extension/credit-api/src/main/java/credit/workflow/AgreementService.java
A credit-extension/credit-api/src/main/java/credit/workflow/CreditWorkflowController.java
A credit-extension/credit-api/src/main/java/credit/workflow/DemoActors.java
A credit-extension/credit-api/src/main/java/credit/workflow/LocalOtpOutbox.java
A credit-extension/credit-api/src/main/java/credit/workflow/SmsSender.java
A credit-extension/credit-api/src/main/java/credit/workflow/WorkflowFailure.java
A credit-extension/credit-api/src/main/java/credit/workflow/WorkflowService.java
A credit-extension/credit-api/src/main/java/credit/workflow/WorkflowStore.java
A credit-extension/credit-api/src/test/java/credit/workflow/WorkflowSecurityTest.java
A credit-extension/database/demo.py
A credit-extension/database/http_demo_check.py
```

### Commit 3 (11 files)

```text
M credit-extension/AGENTS.md
M credit-extension/README.md
M credit-extension/docs/API_SPEC.md
M credit-extension/docs/ARCHITECTURE.md
M credit-extension/docs/DB_DESIGN.md
M credit-extension/docs/ENVIRONMENT.md
M credit-extension/docs/FILES.md
M credit-extension/docs/PRODUCT_POLICY.md
M credit-extension/docs/PROGRESS.md
A credit-extension/docs/TALEND_LOCAL_DEMO.md
M credit-extension/docs/TEST_SCENARIOS.md
```

<!-- PHASE04_FILES_END -->

## PHASE 03 이하 파일 이력

PHASE 03-03 기준 기존 98개에 아래 9개를 추가해 총 107개다. 신규 9·수정 14·삭제 0이며 정확한 수정 목록은 PROGRESS.md 상단에 있다. 이전 단계의 파일 수는 당시 이력이다.

## PHASE 03-03 신규 파일

- `credit-api/src/main/java/credit/repayment/domain/RepaymentRequest.java`
- `credit-api/src/main/java/credit/repayment/domain/RepaymentResult.java`
- `credit-api/src/main/java/credit/repayment/repository/RepaymentRepository.java`
- `credit-api/src/main/java/credit/repayment/service/PrincipalRepaymentPolicy.java`
- `credit-api/src/main/java/credit/repayment/service/RepaymentService.java`
- `credit-api/src/test/java/credit/drawdown/RepaymentPostgresTest.java`
- `credit-api/src/test/java/credit/drawdown/RepaymentRequestTest.java`
- `database/migrations/V005__principal_repayment_engine.sql`
- `database/tests/test_repayment.py`

최초 커밋 68개와 PHASE 03-01 신규 16개는 사용자 커밋 완료 상태다. PHASE 03-02 신규 14개를 더해 현재 관리 대상은 98개다. 인출 엔진·V004·실제 검증을 완료했고 공개 금융 API는 없다. 가상환경·캐시·DB 실행 데이터·DPAPI 암호문·로그는 Git에서 제외한다. 파일 이동·삭제는 없다.

## PHASE 01 문서 이관

기존 docs/credit/phase01의 신규 문서 4개만 현재 docs로 이관했다. 당시 README.md는 PHASE01_OVERVIEW.md로 이름을 바꿨다. 이동 전후 해시 일치 기록은 [PROGRESS.md](PROGRESS.md)에 있으며 기존 팀 문서는 이동하지 않았다.

## 구현 단계의 구조 변경

Java 패키지를 dev/fink/credit에서 credit로 통일하고 오류 클래스를 credit/common/exception에 정리했다. 이는 미추적 신규 파일 안의 변경이며 기존 팀 tracked 파일은 수정하지 않았다. 독립 실행 대상 보호, 실제 PostgreSQL 검증 도구, CP312 의존성 조사 파일, Redis Compose 초안을 포함한다. CP312 실행·Redis 기동·금융 업무는 미완료다.

## 최초 커밋 68개 — 완료된 이력, credit-extension 상대 경로

아래 세 단위는 68개를 중복 없이 분할해 사용자가 완료한 최초 커밋 순서다. 현재 재스테이징 지시가 아니다. 작업 브랜치는 hyunmin이고 이 작업에서는 add·commit·push를 하지 않는다. 파일 경로는 모두 credit-extension 기준이다.

### 커밋 1 — 독립 API와 적용 마이그레이션

메시지: `feat(credit-api): 독립 API 골격과 원장 마이그레이션 구성` — 31개.

자체 빌드·외부 연결 없는 Java 테스트가 가능한 단위다. build.gradle이 ../database/migrations를 jar 리소스로 포함하므로 V001/V002를 API와 함께 둔다. 기본 연결은 비활성이며 이 커밋만으로 DB 생성이나 마이그레이션을 실행하지 않는다. .gitignore·환경 예시·작업 규칙을 먼저 포함해 로컬 산출물을 보호한다.

- `.env.example`
- `.gitignore`
- `AGENTS.md`
- `credit-api/build.gradle`
- `credit-api/gradle.properties`
- `credit-api/gradle/wrapper/gradle-wrapper.jar`
- `credit-api/gradle/wrapper/gradle-wrapper.properties`
- `credit-api/gradlew`
- `credit-api/gradlew.bat`
- `credit-api/settings.gradle`
- `credit-api/src/main/java/credit/CreditApplication.java`
- `credit-api/src/main/java/credit/common/exception/ErrorResponse.java`
- `credit-api/src/main/java/credit/common/exception/GlobalExceptionHandler.java`
- `credit-api/src/main/java/credit/common/log/RequestLogFilter.java`
- `credit-api/src/main/java/credit/config/BusinessTimeConfiguration.java`
- `credit-api/src/main/java/credit/config/CreditProperties.java`
- `credit-api/src/main/java/credit/config/InfrastructureConfiguration.java`
- `credit-api/src/main/java/credit/config/InfrastructureSafety.java`
- `credit-api/src/main/java/credit/config/MigrationConfiguration.java`
- `credit-api/src/main/java/credit/config/MigrationSafety.java`
- `credit-api/src/main/java/credit/config/SecurityConfiguration.java`
- `credit-api/src/main/java/credit/web/HealthController.java`
- `credit-api/src/main/resources/application.yml`
- `credit-api/src/test/java/credit/ApiExceptionHandlerTest.java`
- `credit-api/src/test/java/credit/InfrastructureSafetyTest.java`
- `credit-api/src/test/java/credit/MigrationSafetyTest.java`
- `credit-api/src/test/java/credit/OfflineApplicationTest.java`
- `credit-api/src/test/resources/application-test.yml`
- `database/migrations/V001__test_members_and_accounts.sql`
- `database/migrations/V002__balanced_journal.sql`
- `scripts/Build.ps1`

### 커밋 2 — AI 골격과 실제 환경 검증 도구

메시지: `feat(credit): 독립 AI 골격과 환경 검증 도구 추가` — 22개.

커밋 1에 의존한다. DB Health·잘못된 Flyway 대상 테스트는 1의 jar를 사용하고 smoke_health.py는 Java와 AI 양쪽 진입점을 사용한다. API·개발·ML·CP312 후보 의존성, DB 도구·권한/경합 테스트, Redis Compose 초안을 함께 둬 참조 누락을 막는다. DB 테스트는 신규 전용 클러스터가 준비된 경우에만 별도 승인 범위에서 실행한다. Python 3.12·Redis 검증 완료를 의미하지 않는다.

- `credit-ai/credit_ai/__init__.py`
- `credit-ai/credit_ai/__main__.py`
- `credit-ai/credit_ai/app.py`
- `credit-ai/requirements-dev.txt`
- `credit-ai/requirements-lock.txt`
- `credit-ai/requirements-ml.in`
- `credit-ai/requirements-py312-api.txt`
- `credit-ai/requirements-py312-check.in`
- `credit-ai/requirements-py312-constraints.txt`
- `credit-ai/requirements-py312-ml.txt`
- `credit-ai/requirements.txt`
- `credit-ai/tests/test_health.py`
- `database/check_http.py`
- `database/fixtures/demo_minimal.sql`
- `database/pg_runtime.py`
- `database/provisioning/provision.sql`
- `database/redis/compose.yaml`
- `database/redis/redis.conf.example`
- `database/requirements-tools-lock.txt`
- `database/requirements-tools.txt`
- `database/tests/test_postgres.py`
- `scripts/smoke_health.py`

### 커밋 3 — 설계·정책·검증 문서

메시지: `docs(credit): 여신 정책과 환경·검증 기록 정리` — 15개.

커밋 1·2의 구현과 검증 기록에 의존한다. 실행 기능은 추가하지 않으며 루트 안내·문서 전체·향후 화면 안내를 함께 포함해 내부 문서 링크를 완결한다. 역사 기록과 현재 결과, 확정 정책과 설계안을 구분한다.

- `README.md`
- `docs/API_SPEC.md`
- `docs/ARCHITECTURE.md`
- `docs/BILLING_AND_SCHEDULING.md`
- `docs/DB_DESIGN.md`
- `docs/ENVIRONMENT.md`
- `docs/FILES.md`
- `docs/ML_DESIGN.md`
- `docs/PHASE01_OVERVIEW.md`
- `docs/PRODUCT_POLICY.md`
- `docs/PROGRESS.md`
- `docs/STACK_ALIGNMENT.md`
- `docs/TEST_SCENARIOS.md`
- `frontend/member-app/README.md`
- `frontend/staff-web/README.md`

세 최초 커밋의 합집합은 68개이고 교집합은 없다. PHASE 03-01의 변경 내역은 아래 신규 목록 및 PROGRESS.md를 따른다.

## PHASE 03-01 신규 파일 16개

- `credit-api/src/main/java/credit/config/ContractConfiguration.java`
- `credit-api/src/main/java/credit/contract/domain/ContractStatus.java`
- `credit-api/src/main/java/credit/contract/domain/ContractViolation.java`
- `credit-api/src/main/java/credit/contract/domain/DrawdownEligibility.java`
- `credit-api/src/main/java/credit/contract/domain/EligibilityObservation.java`
- `credit-api/src/main/java/credit/contract/domain/LoanContract.java`
- `credit-api/src/main/java/credit/contract/domain/Won.java`
- `credit-api/src/main/java/credit/contract/repository/ContractRepository.java`
- `credit-api/src/main/java/credit/contract/service/ContractService.java`
- `credit-api/src/test/java/credit/contract/ContractFixtures.java`
- `credit-api/src/test/java/credit/contract/ContractRepositoryPostgresTest.java`
- `credit-api/src/test/java/credit/contract/ContractRepositorySafetyTest.java`
- `credit-api/src/test/java/credit/contract/LoanContractTest.java`
- `database/migrations/V003__loan_contract_foundation.sql`
- `database/run_contract_java_tests.py`
- `database/tests/test_contracts.py`

변경한 기존 신규 여신 파일의 정확한 목록은 PROGRESS.md의 PHASE 03-01 결과를 참조한다. 기존 팀 파일·루트 .gitignore·V001/V002·프론트엔드 코드는 수정하지 않았다.

## PHASE 03-02 신규 파일 14개

- `credit-api/src/main/java/credit/drawdown/domain/DrawdownError.java`
- `credit-api/src/main/java/credit/drawdown/domain/DrawdownRequest.java`
- `credit-api/src/main/java/credit/drawdown/domain/DrawdownResult.java`
- `credit-api/src/main/java/credit/drawdown/domain/DrawdownViolation.java`
- `credit-api/src/main/java/credit/drawdown/repository/DrawdownRepository.java`
- `credit-api/src/main/java/credit/drawdown/service/DrawdownService.java`
- `credit-api/src/main/java/credit/drawdown/service/EligibilityProvider.java`
- `credit-api/src/main/java/credit/drawdown/service/TrustedActorProvider.java`
- `credit-api/src/test/java/credit/drawdown/DrawdownRequestTest.java`
- `credit-api/src/test/java/credit/drawdown/DrawdownErrorResponseTest.java`
- `credit-api/src/test/java/credit/drawdown/DrawdownPostgresTest.java`
- `credit-api/src/test/java/credit/drawdown/EligibilityTimeTest.java`
- `database/migrations/V004__atomic_drawdown_engine.sql`
- `database/tests/test_drawdown.py`

수정된 기존 신규 여신 파일 18개는 PROGRESS.md 상단에 기록한다. 앱의 진입 함수 권한과 일반 Fail-Closed 제공자는 V004/설정에 있으며, 정상 관측·신뢰 주체·장애 주입의 양성 구현은 테스트에만 있다. 이 목록은 신규 파일의 추적 가능성을 관리할 뿐 git add·commit·push를 수행한 결과가 아니다.
# 약정 표시·SMS 설정 보완 파일

- `credit-extension/credit-api/src/main/java/credit/integration/FinkLiveFinanceService.java` — 거래 조회 응답에 인증 완료·명령 만료·금융 Worker 활성 상태를 포함.
- `external-server/src/test/java/external/credit/CreditIdentityErrorTest.java` — 비밀번호 불일치·잠금·은행 오류의 한국어 안내 구분 검증.

- `front/member-app/lib/screens/credit/credit_money.dart` — 계좌 비밀번호 전용 화면과 거래 상태 오른쪽의 작은 새로고침 버튼.
- `front/member-app/lib/screens/credit/credit_widgets.dart` — 거래 완료·대기 아이콘의 실제 크기 제한.

- `credit-extension/database/migrations/V029__resolve_funding_crypto_schema.sql` — pgcrypto 설치 스키마와 금융 함수의 digest/hmac 참조를 일치시키는 추가 마이그레이션. 독립 여신 개발 DB에 사용자 승인 후 적용 완료.

- `front/member-app/lib/screens/credit/credit_home.dart` — 재진입 시 동의 및 유효한 최신 SMS 인증 요청 ID 복원.
- `front/member-app/test/credit_integration_test.dart` — 재발송 없이 인증 요청 ID를 복원하고 동일 ID로 검증 요청하는 회귀 테스트.

- `credit-extension/credit-api/src/main/java/credit/integration/FinkAgreementService.java` — 기존 약관의 한국어 응답 표시, 약관 버전·저장 이력 보존.
- `credit-extension/credit-api/src/test/java/credit/integration/FinkAgreementTermsTest.java` — 기존 본문 번역과 변경·타 버전 약관 보존 검증.
- `external-server/src/main/java/external/credit/CreditIdentityController.java` — 고객에게 전달하는 여신 공통 오류를 한국어로 표시.
- `credit-extension/database/pg_runtime.py` — bridge 실행 시 `FINK_CREDIT_SMS_ENABLED` 명시적 설정 전달, 기본 false.

## 2026-12-27 ?? ?? ?? ?? ?? ? 53?

DB1 ?? ??? ????????? ?? ???. ??? ?? ?? ?? Git ?? ????.

```text
credit-extension/credit-api/src/main/java/credit/integration/FinkAgreementService.java
credit-extension/credit-api/src/main/java/credit/integration/FinkBankBooking.java
credit-extension/credit-api/src/main/java/credit/integration/FinkFinanceController.java
credit-extension/credit-api/src/main/java/credit/integration/FinkFundingWorker.java
credit-extension/credit-api/src/main/java/credit/integration/FinkLiveFinanceService.java
credit-extension/credit-api/src/main/java/credit/workflow/AnalysisService.java
credit-extension/credit-api/src/test/java/credit/integration/FinkContinuationTest.java
credit-extension/credit-api/src/test/java/credit/integration/FinkLiveEndToEndTest.java
credit-extension/database/analysis_demo.py
credit-extension/database/pg_runtime.py
credit-extension/database/tests/live_funding_cases.py
credit-extension/database/tests/test_bank_boundary.py
credit-extension/docs/API_SPEC.md
credit-extension/docs/FILES.md
credit-extension/docs/FRONTEND_RUN.md
credit-extension/docs/PROGRESS.md
external-server/src/main/java/external/credit/CreditFundingService.java
external-server/src/main/java/external/credit/CreditIdentityClient.java
external-server/src/main/java/external/credit/CreditIdentityController.java
external-server/src/main/java/external/security/SecurityConfig.java
external-server/src/main/java/external/sms/SmsSender.java
external-server/src/test/java/external/credit/CreditFundingIntegrationTest.java
external-server/src/test/java/external/credit/CreditPlatformInternalIntegrationTest.java
front/member-app/lib/screens/home/home.dart
front/member-app/test/transfer_pending_test.dart
front/member-app/web_dev_config.yaml
front/staff-web/src/App.jsx
front/staff-web/src/components/staff/StaffLayout.jsx
front/staff-web/vite.config.js
internal-server/src/main/java/internal/ledger/CreditFundingApprovalRepository.java
internal-server/src/main/java/internal/ledger/CreditFundingService.java
credit-extension/credit-api/src/main/java/credit/integration/FinkAnalysisController.java
credit-extension/credit-api/src/test/java/credit/integration/FinkAgreementTermsTest.java
credit-extension/database/migrations/V028__fink_analysis_source.sql
credit-extension/database/migrations/V029__resolve_funding_crypto_schema.sql
credit-extension/database/migrations/V030__verified_expired_funding_recovery.sql
credit-extension/database/migrations/V031__claim_expired_unauthed_funding.sql
external-server/src/main/java/external/credit/CreditLocalTlsConfiguration.java
external-server/src/test/java/external/credit/CreditIdentityErrorTest.java
external-server/src/test/java/external/credit/CreditLocalTlsConfigurationTest.java
external-server/src/test/java/external/sms/SmsSenderTest.java
front/member-app/lib/api/credit_api.dart
front/member-app/lib/screens/credit/credit_home.dart
front/member-app/lib/screens/credit/credit_manage.dart
front/member-app/lib/screens/credit/credit_money.dart
front/member-app/lib/screens/credit/credit_widgets.dart
front/member-app/test/credit_integration_test.dart
front/staff-web/src/api/creditApi.js
front/staff-web/src/pages/staff/credit/CreditDesk.jsx
front/staff-web/src/pages/staff/credit/credit.css
front/staff-web/test/credit-browser.test.mjs
front/staff-web/test/credit-member-browser.test.mjs
internal-server/src/main/resources/db/credit-funding-recovery.sql
```
