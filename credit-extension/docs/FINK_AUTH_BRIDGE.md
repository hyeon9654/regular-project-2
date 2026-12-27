# PHASE 09-3 기존 인증 연동 준비 — 팀 코드 승인 경계

## 외출 중 연속 작업 최신 경계

09-4B 결과를 보존한 후 credit 내부의 실제 TLS backchannel client/신뢰 조회 reader, 목적별 약정 OTP, 영속 자금 요청/예약/lease 및 모의 복구 Worker를 추가했다. 서버1 새 내부 조회/SMS endpoint·금융 허용 목록 확장, 실제 lifecycle 원본, 실제 Bank/Booking과 기존 앱 인증 연결은 추가 승인 대기다. 기존 서버1 7개 미커밋 파일은 09-4B 완료 시점 해시를 유지한다. V018~V021 개발 DB 미적용, 기존 실제 FINK ACTIVE 차단 유지. 새 TLS 검증은 **로컬 가짜 서버**이고 실제 운영 FDS/SMS 검증이 아니다. 정확한 변경/승인안과 UI 구분은 [PHASE094CD_UI.md](PHASE094CD_UI.md)를 따른다. 아래 과거 단계의 미구현 문장은 해당 시점 기록으로 유지한다.

## PHASE 09-4B 최신 결과

승인된 서버1 허용 목록 프록시와 실제 조회 snapshot, 공통 party/신청·팀장 심사·대기 계약 경계를 구현했다. 최신 전체 임시 스키마/SQL/금융 영향/mTLS 프록시39검사가 통과했지만 직원 DB·완전한 ACTIVE 계좌 관측은 fixture이며 실제 운영 인증/금융 연동 완료는 아니다. 기존 계좌 조회에 lifecycle 상태가 없어 UNKNOWN을 정상으로 추정하지 않는다. V018/V019 개발 DB 적용은 미승인·미실행이다. 정확한 API/전체 변경 경로/검증 구분/DB·SMS·서버2 파일별 승인안은 [PHASE094B_INTEGRATION.md](PHASE094B_INTEGRATION.md)를 따른다. 아래 내용은 이전 단계 기록이다.

## PHASE 09-4 후속 경계

최신 내부 금융 조회/준비 전 차단 경로, V018 초안·임시 DB 검증, 실제 party와 테스트 원장 분리 문제, 서버1 추가 승인 범위는 [PHASE094_INTEGRATION.md](PHASE094_INTEGRATION.md)에 기록했다. 이번 추가 Java 검증24건·임시 PG 경계16검사·bootJar는 통과했지만 실제 회원/계좌/FDS/SMS/자금 전송 연결은 미완료다. 개발 DB는 V017까지이며 V018은 미적용이다. 아래 PHASE 09-3 결과는 당시 인증 경계의 검증 기록으로 유지한다.

## 승인 후 실제 구현·검증 결과 (아래 초안/승인 대기 기록보다 우선)

사용자가 승인한 기존 서버1 신규3파일만 추가했다. 기존 SecurityConfig/application/Gradle/로그인·회원가입·직원관리·입출금·FDS·소명 코드는 변경하지 않았다. 기존 여신 코드의 미커밋 인증 어댑터도 보존했다.

### 서버1 연결 범위

- POST /api/customer/credit/identity: 실제 보안 필터의 JwtAuthenticationToken과 CUSTOMER 권한/sub/exp에서만 주체를 추출한다. Body의 회원ID와 외부 X-Fink 헤더는 사용하지 않는다.
- POST /api/staff/credit/identity: 기존 STAFF 쿠키/JWT·CSRF를 그대로 거친다. RoleRepository.findNowRole로 현재 직급을 조회하며 사원/팀장 외 값·조회 실패는403. 팀장만 TEAM_LEADER/CREDIT_APPROVE를 생성한다. 기존 다른 업무의 직급 정책은 바꾸지 않는다.
- CreditIdentityClient는 설정/SSL bundle/network를 생성자에서 조회하지 않는다. 설정 누락·연동 비활성·서비스 장애·인증서 오류는 이 요청에만503을 반환한다. 새 사용자 인증서/비밀번호/JWT키를 복제하지 않는다. HTTPS 고정 endpoint, hostname/CA 검증, redirect금지, connect2초/request5초. 응답 UUID/역할/만료와 권한 상승 여부도 검증한다.
- 선택 설정 credit.identity.enabled=true, credit.identity.url=https://승인된_여신호스트:포트. 환경변수 CREDIT_IDENTITY_ENABLED/CREDIT_IDENTITY_URL로 제공할 수 있다. 기존 internal SSL bundle을 사용한다. 이번에는 운영 환경변수나 설정 파일을 변경하지 않았다. fink-bridge 쪽 TLS bundle/신뢰 CA·클라이언트 인증·approval-enabled도 별도로 준비돼야 한다.

### 실제 검증

1. 127.0.0.1:15432/fink_credit_dev, credit-extension-dev-v1 표식과 기존16개 이력을 확인한 뒤 V017 적용 성공. 재실행에서도17개 성공 이력만 유지하며 중복 생성 없음. 적용 후 SQL은 수정하지 않았다. SQL 파일 상단의 DRAFT 표시는 작성 시점의 주석이고 현재 상태는 Flyway 성공 이력이다.
2. 실제 PostgreSQL tests/test_fink_identity.py 2건 통과: 재로그인 동일UUID, 고객/직원 ID namespace 분리, 앱 직접 DML 거부, 잘못된kind 거부, 별도4연결 첫 매핑 경합에서 UUID1개. 랜덤 subject/UUID 매핑을 보존하며 기존 계약·원장 삭제/초기화 없음. 계약/journal/journal_line 행 수는 적용 전후 동일. 결과 .local/phase093-db-summary.json.
3. 서버1 CreditIdentityIntegrationTest 기존 필터/서명된 fixture HS256 JWT로6건 및 기존 MarketSecurityIntegrationTest5건 통과. 미인증/만료/위조JWT·역할 혼용·외부 헤더 무시·직원 쿠키CSRF·현재 직급/조회 실패·무설정 client 안전 실패 포함. 직원 직급 repository는 Mock이다.
4. 별도 생성한 테스트 CA/client/server 인증서로 실제 fink-bridge HTTPS18082 기동. 인증서 없는 요청, 다른 CN, 만료 컨텍스트, 고객 승인권한 주입, 잘못된 서버 hostname을 차단하고 동일 주체 매핑 유지 확인: TLS/HTTP6검사 통과.
5. 실제 서버1 Java HttpClient→mTLS→여신→전용 PostgreSQL 매핑 통과. 같은 JUnit 검사에서 기존 서버1 SecurityConfig의 서명된 테스트 JWT/직원 쿠키+CSRF→Controller→실제Client→mTLS→매핑도 연결했다. 고객의 위조 내부 헤더는 무시됐고 직원 팀장/사원 권한도 구분했다. 기존 회원 로그인 endpoint나 실제 직원 DB는 사용하지 않았다.
6. 기존 프로젝트 compile/bootJar 성공. 무설정 client 생성과 기존 SecurityConfig 테스트 컨텍스트 기동을 검증했으나, 일반 서버1 전체 Boot 기동은 기존 시작 INSERT/Worker 부작용 때문에 수행하지 않았다. 기존 금융 기능 전체 회귀나 운영 기동 성공으로 과장하지 않는다.
7. 초기 offline 빌드는 전용 캐시 의존성 부족으로 실패했고 기존 의존성을 캐시에 확보한 뒤 성공했다. 초기 mTLS 테스트는 인증서 strict 검증 실패가 있었고 격리 CA/leaf의 keyUsage/SKI/AKI를 보완해 성공했다. trust-all/hostname검증 해제/운영 인증서 복제는 하지 않았다. 테스트마다 자체18082만 종료했고 기존 서비스는 종료하지 않았다.

테스트 CA/private key·client PKCS12·서버 로그는 .local/phase093-mtls-UUID의 Git 제외 경로에만 있다. 출력·Git 등록·운영 사용 금지. 재검증 명령은 database 경로에서 `.venv\Scripts\python.exe -B fink_bridge_mtls_check.py`이며 새 격리 인증서/매핑 행을 만들므로 이유 없이 반복하지 않는다. Python3.12 검증이나 기존 Redis 통합을 새로 통과했다고 기록하지 않는다.

### 현재 미완료 및 다음 단계

인증 경계/식별자 매핑 코드와 격리 종단간 검증은 완료했으나 실제 기존 고객·직원 계정 로그인 연결/배포 설정은 미완료다. 테스트 JWT와 Mock 직급으로 검증했음을 유지한다. 같은 UUID 매핑은 실제 DB에서 확인했지만 그 UUID가 실제 계약/원장의 회원 party에 연결된 것은 아니다.

운영 금융 API를 제공하려면 (1) 실제 고객 식별자→금융 party 매핑과 기존 테스트 계약/예금 완전 분리, (2) local-demo Controller/Service의 운영 인증 adapter 분리, (3) 실제 FDS/소명/동결·자금 제한 제공자, (4) 실제 약정·SOLAPI 목적별 인증 및 기존 계좌 자금/원장 원자성 경계, (5) 실제 채무/이자/상환·소유권/직원 팀장 승인 회귀 검증이 필요하다. 개발 Basic/TEST_FIXTURE/테스트 OTP를 운영에 열지 않는다. 기존 JWT/직원 쿠키 만료·로그아웃 및 실제 프론트엔드 재사용은 기존 정책과 PHASE09-5 조건을 따른다. 금융 Controller는 아직 local-demo 전용이다.

추가 기존 팀 코드 수정은 현재 필요하지 않았다. 이후 금융 proxy/메뉴/보안 경로 변경이 필요하면 별도 승인 요청한다. PHASE09-4/최종 UI 통합/운영 배포는 이번에 착수하지 않았다.

### 전체 변경 목록 — 기존 미커밋 포함17개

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

이하는 이전 설계/승인 대기 이력이다. 현재 적용·검증 상태는 위 절을 따른다.

## 선택 구조와 현재 범위

기준선 hyunmin/fd03bff. 기존 고객 JWT/직원 쿠키를 서버1에서 검증하고 직접 mTLS로 여신 인증 어댑터에 전달한다. 사용자 비밀번호·JWT HS256 비밀키를 여신에 복제하지 않는다. 기존 로그인/회원가입은 재작성하지 않는다. 이번에는 credit-extension 내부 코드만 작성했으며 기존 서버1 proxy와 실제 JWT/직원 DB/CSRF 연결은 아직 없다.

기존 TokenService의 sub는 고객/직원 정수ID, role은 CUSTOMER 또는 STAFF다. SecurityConfig는 고객 Authorization→직원 accessToken 쿠키 순으로 읽고 기존 CSRF 정책을 적용한다. 직원 JWT에는 직급이 없으며 StaffAuthService/RoleRepository는 현재 DB 직급을 조회한다. ReviewWorkflow 역시 서버에서 현재 직급을 검사한다. 사용자 승인 정책: 여신 최종 승인은 팀장만 가능.

고객 Session/Client의 기존 만료·로그아웃·계정 전환 계약은 그대로 사용해야 한다. 직원 로그아웃은 쿠키 제거이고 현재 JWT는 별도 즉시 폐기 구조가 아니므로, 본 어댑터가 즉시 토큰 폐기까지 구현했다고 주장하지 않는다. 서버1은 매 요청마다 기존 토큰을 검증하고 만료/CSRF/현재 직원 권한을 확인해야 한다. 원 인증이 없거나 만료됐으면 내부 요청을 만들지 않는다.

## 독립 모듈 구현

- fink-bridge 프로필: 명시적 enabled, 서버 TLS 활성·client-auth=need·SSL bundle, forwarded-header 처리none, 신규 DB 활성, 단일 프로필만 허용. 누락/혼합이면 기동 거부. Basic·form login·테스트 계정 없음.
- 기존 기본 프로필은 계속 deny-all, local-demo는 기존 개발용 동작만 유지한다. 기존 금융/분석 Controller는 local-demo에 남아 있어 fink-bridge에서 실제 고객 거래를 열지 않는다. TEST_FIXTURE 자격/테스트 OTP·테스트 계약 활성화 API도 이 프로필에서 제공하지 않는다. 원금 상환 미확인 채무 경계도 완화하지 않는다.
- 현재 공개된 브리지 경로는 POST /internal/fink/identity 하나다. 직접 서비스 요청에만 사용한다. 브라우저의 Basic/원 JWT/쿠키를 전달하면 거부한다. 동일 endpoint는 직접 mTLS만 사용하므로 CSRF 예외지만 서버1의 직원 CSRF 검증을 대체하지 않는다. 다른 경로는 거부한다.
- FinkBridgeFilter: servlet의 실제 X509Certificate 증거·secure 연결·인증서 유효기간·CN external-server를 검사한다. 신뢰 체인/클라이언트 인증서는 TLS 컨테이너가 검증해야 한다. X-Forwarded-Client-Cert만으로는 인증할 수 없다. TLS 종료 프록시가 임의 인증서 헤더를 주입하는 구조는 허용하지 않는다.
- 컨텍스트 헤더: X-Fink-Issuer=fink-server1, X-Fink-Audience=fink-credit, X-Fink-Subject=양의 bigint 문자열, X-Fink-Kind=CUSTOMER/STAFF, X-Fink-Verified-At/Expires-At=epoch초, X-Fink-Capability=NONE/CREDIT_APPROVE. 중복 헤더/미래 발급/만료/30초 초과 유효기간은 거부한다. Expires-At은 서버1에서 원 JWT exp 이하로 제한해야 한다.
- STAFF에는 X-Fink-Staff-Grade=STAFF_MEMBER/TEAM_LEADER가 필요하다. 기존 DB 직급 사원/팀장을 서버1이 매핑해야 한다. 고객은 직원 직급/승인 권한을 전달할 수 없다. TEAM_LEADER+CREDIT_APPROVE이고 별도 credit.bridge.approval-enabled=true일 때만 CREDIT_APPROVER가 된다. 기본값false, 일반 STAFF는 CREDIT_STAFF 조회 주체만 부여한다. 이는 현재 금융 승인 endpoint를 열었다는 뜻이 아니다.
- FinkIdentityAccess: 만료/미인증/역할 혼용/비승인 직원/타회원 owner UUID를 거부한다. 매 요청 SecurityContext는 처리 후 비우며 사용자별 전역 캐시를 두지 않는다. 향후 운영 Controller에서 DB의 실제 contract owner와 비교하는 데 사용해야 한다.

## V017 매핑 초안 — 미적용

신규 전용 credit.fink_identity는 (issuer,kind,subject) UNIQUE와 UUID PK를 가진다. CUSTOMER 7과 STAFF 7을 구분하고 동일 회원 재로그인 시 같은 UUID를 반환하도록 한다. 제한된 SECURITY DEFINER 함수에서 INSERT ON CONFLICT DO NOTHING 후 매핑을 조회한다. search_path/객체명 제한, PUBLIC 실행권 회수, 앱 직접 DML 차단을 포함한다. 기존 회원·계좌·금융 원장·demo_principal·test_member는 생성/복제하지 않는다.

중요: 매핑 UUID와 기존 금융 테이블의 member 참조를 연결하는 실제 회원/원장 party 입장 경로는 아직 미구현이다. 기존 테스트 계약을 실제 고객 계약으로 임의 편입하지 않는다. 따라서 현재 구현으로 실제 기존 회원의 여신 계약 조회·유지까지 통합됐다고 볼 수 없다.

현재 V017은 파일만 작성했고 신규 DB에 적용하지 않았다. DB 동시 첫 매핑/재로그인 영속성·권한 검증용 test_fink_identity.py 2건은 준비했으나 실행하지 않았다. SQL UNIQUE와 함수 코드만으로 실제 경합 검증을 통과했다고 기록하지 않는다. 승인 대상은 127.0.0.1:15432/fink_credit_dev, 전용 migrator, 신규 매핑 테이블/함수/권한뿐이며 기존 V001~V016은 불변이다. 승인 후 기존 도구로 실행할 후보 명령은 아래와 같다(현재 미실행).

```cmd
credit-extension\database\.venv\Scripts\python.exe -B credit-extension\database\pg_runtime.py migrate
cd /d C:\Users\pjoo6\regular-project-2\credit-extension\database
.venv\Scripts\python.exe -B -m pytest tests/test_fink_identity.py -q
```

기존 migrate 도구가 최신 bootJar의 미적용 SQL을 실행하므로 V017 실행 승인 전에 다시 호출하지 않는다. 신규 테스트의 커밋 UUID 매핑은 보존한다. SQL identity guard는 기존 전용 DB/호스트/포트/계정/표식을 확인한다.

## 검증 경계

Java 모의 TLS/요청/주체 검증: 인증서 없음·위조 헤더·잘못된 CN·평문·Basic·쿠키·만료/미래/과도한 유효기간·잘못된 issuer/audience/ID·역할 혼용·비팀장 승인·설정 누락/혼합 프로필 차단을 검사한다. 주체 전환·컨텍스트 정리, owner 검사, 비승인 직원, 모의 repository의 재로그인 UUID 유지도 검사한다.

이는 실제 mTLS handshake·서버1 JWT·DB 직급·CSRF·기존 계약 소유권을 종단간 검증한 것이 아니다. 실제 PostgreSQL 매핑 동시성·마이그레이션·실제 로그인 통합도 미검증이다. 기존 금융 엔진 정상 또는 과거 이체 장애 해결로 해석하지 않는다.

## 기존 팀 코드 승인 요청 — 아직 수정하지 않음

1. 신규 external-server/src/main/java/external/credit/CreditIdentityController.java: 기존 /api/customer/**, /api/staff/** 인증 경로 안에서 인증된 JWT sub/role만 사용. Body/임의 X-Fink 헤더에서 회원/직급을 받지 않는다. 직원은 기존 RoleRepository.findNowRole로 현재 팀장 여부 확인. 우선 identity resolve만 연결하며 금융 proxy 범위를 임의 확장하지 않는다.
2. 신규 external-server/src/main/java/external/credit/CreditIdentityClient.java: 기존 internal SSL bundle을 사용하는 직접 HTTPS mTLS 호출, timeout/redirect 금지·고정 여신 주소. 원 Authorization/Cookie/X-Fink 헤더를 전달하지 않고 검증된 값으로 새 컨텍스트를 생성한다. exp=min(원JWT exp, now+30초). URL/path/header를 브라우저 요청값으로 결정하지 않는다.
3. 신규 external-server/src/test/java/external/credit/CreditIdentityIntegrationTest.java: 실제 기존 보안 필터 기준 미인증/만료 JWT·직원 쿠키 CSRF 누락·팀장/사원·위조 헤더 덮어쓰기·다른 사용자·원 인증 exp 경계를 검증한다. 자금/운영 DB/실제 SMS는 사용하지 않는다.
4. 기존 external-server/src/main/java/external/security/SecurityConfig.java는 기존 CUSTOMER/STAFF 경로 규칙으로 신규 endpoint를 처리할 수 있다면 변경 불필요하다. 필요할 경우 정확한 diff를 다시 보고하며 임의로 허용 경로를 추가하지 않는다. 기존 로그인·TokenService·DB 스키마 변경은 제안하지 않는다.

운영 프로필에 금융 Controller/Service를 연결하려면 별도 실제 회원 party 매핑·자격/FDS·약정/SMS·채무 경계 구현과 검증이 필요하다. 현재 local-demo 구성을 복사해 열면 안 된다. Flutter/React 메뉴·기존 인증 Client 재사용·UUID 입력 제거·미확정 키 복구는 PHASE09-5의 필수 조건으로 유지하고 이번에는 변경하지 않는다.

영향: 기존 금융 경로는 변경하지 않는 신규 endpoint 추가안이다. 고객/직원에 별도 계정을 발급하지 않는다. 인증 실패는 기존 401/403 및 {code,message}, 로그아웃/만료는 기존 정책을 유지한다. 승인받아도 신규 endpoint의 모의 검증과 실제 로컬 통합 검증을 구분한다. 배포 주소/mTLS 인증서 구성·V017 적용·팀 코드 수정은 이 검토 결과에 대한 별도 승인 후 진행한다.
