# 파일 관리와 최초 커밋 이력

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
