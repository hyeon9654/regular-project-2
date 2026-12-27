# PHASE 09-4B 후속 연속 작업 — 독립 구현 및 승인 경계

기준선은 `hyunmin/1eaa2e2`다. 09-4B의 미커밋 17개 파일과 검증 결과를 보존했다. 이후 추가 구현은 credit-extension 안에서만 수행했다. 기존 서버1 7개 변경은 앞서 승인된 09-4B 결과이며 이번 연속 작업에서 추가 수정하지 않았다.

## 단계별 결과와 실제 연결 범위

| 단계 | 구현 및 검증 | 남은 경계 |
|---|---|---|
| 09-4B | 공통 party, 실제 회원용 신청·팀장 심사·대기 계약, 허용 목록 프록시, snapshot. 기존 임시 전체 스키마/mTLS 검사 39개 재사용 | 실제 기존 로그인·직원 DB는 미검증. 계좌 lifecycle 원본 부재로 UNKNOWN이며 실제 신규 이용 차단 |
| 09-4C | 목적별 동의·HMAC OTP, 제한 조회 client/reader, 실제 TLS 통신 코드 및 오류 비노출 | 새 서버1 backchannel/SMS endpoint는 승인 대기. 실제 FDS/SMS 연결·실제 약정 활성화는 미완료 |
| 09-4D 부분 | 영속 요청번호, 예약 SQL, lease/fencing, 미확정 복구·대사 프로토콜과 JDBC repository | 실제 은행/여신 기장 adapter 및 자동 실행은 미구성. 실제 금융 거래 완료 아님 |
| 09-5 독립 UI | 상태별 고객 화면, 직원 목록 선택형 업무 화면, 미확정키 보존, 기존 Fink 스타일, Chrome 렌더링 | 기존 앱 메뉴·JWT/쿠키 연결 미수정. 독립 local-demo 화면이며 운영 통합 아님 |

## 09-4C: 신뢰 조회와 약정 인증

`FinkPlatformClient`는 정확한 두 서버1 경로만 호출한다. URL은 HTTPS origin으로 제한하고 리다이렉트를 따르지 않는다. SSL bundle `credit-platform-client`의 인증서·서버 이름 검증을 사용한다. 연결 2초/응답 5초, 응답 크기 64KiB로 제한한다. 생성자에서 연결하지 않으며 `credit.platform.enabled`와 별도 `credit.platform.sms-enabled`의 기본값은 false다. `credit.platform.url`과 TLS 설정이 없는 경우 요청만 503으로 거부한다.

- 예정 조회: `GET /internal/credit-platform/customers/{memberSubject}`.
- 예정 전달: `POST /internal/credit-platform/agreements/sms`.
- 두 서버1 경로는 아직 구현·허용되지 않았다. 공개 URL 프록시가 아니다.

`FinkRestrictionReader`는 실제 FINK 매핑의 원 회원 식별자로 조회한다. source=FINK_LIVE, 회원 확인·소유권·계좌 유일성 및 원본 observedAt을 검사한다. 미래/60초 이상 관측은 거부하고 조회 시각으로 덮어쓰지 않는다. 계좌 UNKNOWN은 정상으로 추정하지 않는다. 미납 여부는 신규 여신 자체 청구에서 조회한다. 60초 관측은 서로 다른 시스템의 상태 변경과 금융 실행을 원자적으로 묶지 못한다.

V020은 기존 signup OTP와 별도인 `fink_terms`, `fink_consent`, `fink_otp`를 둔다. 약관 동의와 OTP는 회원·신청·승인 조건 버전·약관 버전·FINK_CREDIT_AGREEMENT 목적에 결합한다. SecureRandom 6자리, HMAC-SHA256 verifier만 저장, 5분 만료, 30초 재전송 제한, 실패 5회, 일회성 consume를 적용했다. pepper는 외부 설정 `credit.bridge.otp-pepper`로 주입하며 원문을 코드·응답·문서에 넣지 않는다.

전달은 DB 밖에서 수행한다. PENDING 기록 후 유효 ACK가 있어야 SENT가 되며, 실패·응답 유실은 UNKNOWN으로 남겨 인증 완료로 처리하지 않는다. 실패 횟수는 업무 거절 예외로 롤백하지 않고 커밋한다. 공개 응답에는 인증번호·SQL·제공자 오류를 노출하지 않는다. 기존 회원가입 OTP 저장소·Redis 키·정책은 수정하지 않았다.

내부 고객 API는 기존 mTLS/짧은 인증 문맥 및 소유권 검증을 거친다.

| Method | `/internal/fink/credit/customer/applications/{id}` 이후 | 내용 |
|---|---|---|
| GET | `/terms` | 본인 승인 조건과 약관 조회 |
| POST | `/consents` | conditionsVersion, termsVersion, agree |
| POST | `/otp/challenges` | 실제 발송 adapter가 준비되지 않으면 503 |
| POST | `/otp/verify` | challengeId, code. 인증값 응답 없음 |

서버1의 현재 금융 허용 목록에는 이 추가 경로가 없다. OTP 검증 완료와 계약 활성화는 별개다. 실제 활성화 전 계좌/FDS 재확인·약정 날짜 확정·금융 계정 구성이 필요하며 V019의 실제 계약 ACTIVE 차단을 해제하지 않았다.

## 09-4D: 예약과 복구의 코드 흐름

V021은 V018 `funding_intent`를 확장한다. `CF`와 전용 sequence로 30자 요청번호를 한 번 생성하고 UNIQUE로 보존한다. UUID 절단을 사용하지 않는다. 이 namespace의 실제 서버2 사용 승인은 별도다. 별도 예약 행은 HELD/CONSUMED/RELEASED를 관리한다. 금액·소유권·요청번호·기존 원격/로컬 참조는 불변이다.

1. `reserve_fink_funding`: 멱등 요청 잠금 후 계약 잠금, 동일 키·본문 재조회, 실제 ACTIVE/관측/소유권 검증, 다른 HELD 예약을 차감한 한도 검사. 원금과 금융 원장은 변경하지 않는다.
2. `claim_fink_funding`: SKIP LOCKED로 최대 25개, 30초 lease/token을 확보한다. 처리와 대사 시도는 각각 최대 3회다. stale/null token은 거부한다.
3. `FinkFundingWorker.runOnce`: 원격 결과를 먼저 조회한다. 신규 PREPARED일 때만 정책을 재확인하고 **전송 전에 REMOTE_UNKNOWN을 영속 저장**한 뒤 같은 요청번호로 전송한다. UNKNOWN/NOT_FOUND를 이유로 무조건 재지급하지 않는다.
4. 원격 성공의 요청번호·회원·계좌·방향·금액·참조가 맞아야 REMOTE_CONFIRMED다. 로컬 기장도 먼저 조회하여 응답 유실을 복구한다. CREDIT_COMMITTED 저장에는 해당 operation의 확정 분개와 원금 정합성 증거가 필요하다.
5. 후속 조회로 RECONCILED를 기록한다. 불명확한 실패/참조 불일치는 REVIEW_REQUIRED와 HELD 예약을 유지한다. 확정된 원격 거절 전에는 예약을 임의 해제하지 않는다.

JDBC repository의 DB 트랜잭션은 짧게 유지하고 네트워크 중 행 잠금을 유지하지 않는다. 두 DB의 로컬 트랜잭션만으로 분산 원자성을 보장한다고 주장하지 않는다. 현재 Bank/Booking/정책의 실제 구현은 미구성이며 기본 Worker는 금융 실행을 거부한다. `credit.funding.worker-enabled=true`도 실제 adapter 승인 전에는 시작을 거부한다. 자동 주기 실행 및 실제 일별 양쪽 원장 대사는 아직 없다.

일반 상환의 이자 우선 충당, 실제 계좌 인증 위임, 동결·계좌 잔액 검증은 후속 실제 기장 adapter와 함께 연결해야 한다. 이번 metadata 경로만으로 운영 상환을 허용하지 않는다.

## 검증과 한계

| 검증 | 결과·범위 |
|---|---|
| 09-4B 기존 결과 | 전체 스키마/실제 Java client→mTLS→여신 API→격리 PG 39검사. 직원 DB/계좌 상태 fixture |
| V001~V021 임시 PostgreSQL | 58검사 통과. 기존 기반 35개와 OTP/자금 metadata 23개를 포함하며 39개와 별도 합산하지 않음 |
| Java 후속 단위/경계 | FinkContinuationTest 9개 통과, 기존 관련 인증/금융 24개도 앞서 통과. 최종 bootJar 성공 |
| 실제 TLS backchannel | FinkPlatformMtlsTest 1개 실행·통과. **로컬 가짜 서버**에 실제 클라이언트 인증서/TLS로 조회 3회·모의 전달 1회. 실제 SMS/FDS 아님 |
| Flutter | analyze 문제 0, 테스트 6개, release Web build 성공. Flutter 3.50.4/Dart 3.14.4 |
| React | 실제 Vite production build 성공 |
| Chrome UI | 정적 서버+명시적 API fixture로 18검사 통과, 스크린샷 11개. 상태별 렌더링/키 복구·이력 부족/미확정 점수 확인 |

실제 FINK 계약은 여전히 대기 상태다. PostgreSQL에서는 대기 계약 예약 거절, 영속 번호, 중복/경합 claim, lease fencing, 분개 없는 성공 차단, 재시도 상한·예약 보존을 검증했다. **실제 ACTIVE 계약의 양성 예약/한도 경합은 미검증**이다. lease 검증의 intent는 명시적인 관리자 metadata fixture이며 실제 거래로 표시하지 않는다. 양성 지급·로컬 응답 유실·동시 Worker는 Java 모의 Bank/Booking 검증이다. 테스트를 위해 ACTIVE 보호를 끄지 않았다.

증거는 Git 제외 `.local/phase094cd-results.json`, `.local/platform-fixture-results.json`, `.local/ui-review/result.json`, Java XML에 있다. 기존 전체 금융·AI 회귀를 불필요하게 반복하지 않았다. 임시 클러스터/가짜 서버/브라우저/정적 서버는 자체 생성한 프로세스만 종료했고 데이터·인증서는 Git 제외에 보존했다.

## UI 계승과 직접 확인

기존 `front/member-app/lib/common/colors.dart`, `common/frame.dart`, `common/go.dart`, `data/session.dart`, 직원 `StaffLayout.jsx`, `common.css`, `staff.css`, API client를 선별 참조했다. 실제 원본 Fink 로고를 독립 프로젝트에 복사하고 고객 #D6006F·직원 #0C6B5E, 흰 프레임·하단 메뉴·직원 사이드바/각진 테이블을 계승했다. IBM Plex Sans KR 파일은 찾지 못해 없는 자산을 참조하지 않고 fallback을 쓴다.

고객은 미신청→심사→승인→약정·인증→활성→미납·만기·종료로 분기한다. 한도·원금·금리·납부·분석 진입을 카드로 배치했다. UUID 입력과 원본 상태/내부 필드 노출을 제거했다. 데이터 없음과 0을 구분한다. 기존 local-demo API를 그대로 사용하며 실제 통합 로그인으로 가장하지 않는다.

금융 요청키는 검증된 회원 범위별 localStorage에 **인증정보 없이** 먼저 보관한다. 새로고침 후 같은 키로 확인하며 미확정 요청이 있으면 새 거래를 막는다. 저장 실패 시 송신하지 않는다. 계정 전환에는 epoch를 사용하고 지연 응답을 버린다. 확정 성공 후 잔액 갱신 실패는 거래 실패로 뒤집지 않는다. 다중 탭의 원자적 요청 조정은 후속 과제이며 서버 멱등성/잔액 검증을 대체하지 않는다.

직원은 목록 선택으로 심사·계약·연장·실패 업무·AI 상세를 탐색한다. 실제 조회 범위의 건수만 집계하고 모르는 지표는 조회 불가로 표시한다. 기존 승인/재대기 API만 호출하며 새 관리자 권한을 만들지 않았다.

스크린샷 경로: `.local/ui-review/member-active-fixture.png`, `member-pending-fixture.png`, `member-approved-fixture.png`, `member-agreement-fixture.png`, `member-overdue-fixture.png`, `member-maturity-fixture.png`, `member-closed-fixture.png`, `member-before-application-fixture.png`, `member-analysis-fixture.png`, `staff-dashboard-fixture.png`, `staff-review-fixture.png`. 고객 활성/분석·직원 심사 화면은 이미지로도 직접 확인했다. fixture 화면이며 실제 고객·실제 금융 거래가 아니다. 초기 분석 검사에서 선택 텍스트의 접근성 값이 빠진 문제를 발견해 일반 Text로 보완한 뒤 18개 모두 통과했다. 실패 실행의 별도 스크린샷은 보존하되 최종 11개 목록에 포함하지 않는다.

Windows CMD의 **금융 연결 없는** 디자인 재검증:

```cmd
cd /d C:\Users\pjoo6\regular-project-2\credit-extension\frontend\staff-web
node ui-review.mjs
```

기존 Chrome과 설치된 playwright-core를 사용한다. 14001/15174 포트가 사용 중이면 중단한다. API는 브라우저 테스트가 명시적으로 대체하며 정적 서버 자체는 API에 503을 반환한다. 별도 정적 확인은 저장소 루트에서 `node credit-extension\frontend\preview_server.mjs`로 실행하고 Ctrl+C로 종료한다. 실제 local-demo 구동은 [FRONTEND_RUN.md](FRONTEND_RUN.md)의 기존 명령을 따르되, 승인 전 개발 DB migrate를 실행하지 않는다.

## 추가 승인안 A — 개발 여신 DB

V018/V019/V020/V021은 개발 DB 미적용이다. 이번에는 새 임시 클러스터에서만 전체 SQL을 검증했다. 원본 guard의 포트만 메모리에서 자기 임시 포트로 대응했고 원본 파일 SHA256을 보존했다. 개발 Flyway 검증 완료로 표현하지 않는다.

별도 승인 대상은 `127.0.0.1:15432/fink_credit_dev`, 기존 전용 migration 계정이며 V018~V021 네 버전만 순차 적용한다. 기존 party/test 계약/FK와 신규 동의·자금 metadata를 확장하고 기존 원장을 삭제하지 않는다. 승인 후에는 백업·표식·현재 이력/체크섬·사용 중 요청을 먼저 확인해야 한다. 최신 bootJar에 V018~V021이 포함되므로 일반 시작에 Flyway를 자동 활성화하지 않는다.

승인 후의 실행 명령은 저장소 루트에서 다음과 같다. **현재는 실행하지 않았다.**

```cmd
credit-extension\database\.venv\Scripts\python.exe -B credit-extension\database\pg_runtime.py migrate
```

버전별 트랜잭션 실패 시 이미 성공한 버전은 보존하고 후속 적용을 멈춘다. 기존 SQL 수정/repair/초기화로 우회하지 않는다. 실제 계약 활성화·자금 API는 이 적용만으로 열리지 않는다.

## 추가 승인안 B — 서버1 조회·SMS

| 정확한 파일 | 필요한 변경과 영향/검증 |
|---|---|
| 신규 `external-server/src/main/java/external/credit/CreditPlatformInternalController.java`, 대응 IntegrationTest | credit client 인증서로만 원 회원 기반 snapshot backchannel 제공. 신뢰된 매핑/소유권과 데이터 최소화. 임의 헤더 정상화 금지 |
| 기존 `external-server/src/main/java/external/security/SecurityConfig.java` | 위 정확한 Method/경로에 별도 mTLS client 신원 허용. 기존 고객 JWT/직원 쿠키·CSRF 불변, trust-all 금지. 기존 보안 회귀 필요 |
| 기존 `CreditPlatformSnapshotService.java` 및 계좌 상태의 원본 조회 경계 | 실제 lifecycle/해지·제한 원본 확보 후만 ACTIVE. 단순 행 존재로 추정 금지. 서버2 읽기 API가 필요하면 별도 승인 |
| 기존 `external/credit/CreditIdentityClient.java`, `CreditIdentityController.java`, 해당 IntegrationTest | terms/consents/otp 추가 경로를 열거형 허용 목록으로만 프록시. 기존 JWT/현재 직급/CSRF·역할 검증 유지 |
| 신규 `external/credit/CreditAgreementSmsController.java`, `CreditAgreementSmsService.java`, 대응 IntegrationTest | mTLS backchannel의 목적/회원/신청/조건/challenge 결합 검증, 서버에서 조회한 최신 등록 연락처만 수신자로 사용. 등록/변경 연락처의 검증 근거를 먼저 확정 |
| 기존 `external-server/src/main/java/external/sms/SmsSender.java` | 별도 여신 발송 메서드와 수신자/본문/OTP 비노출 오류 처리. signup/device·OtpStore·Redis 정책 불변 |

표에서 패키지만 표시한 경로는 모두 `external-server/src/main/java/` 아래이며 대응 테스트는 `external-server/src/test/java/` 아래다. 이 추가 변경은 실행하지 않았다. TLS bundle/외부 설정·라우팅·실제 SMS 테스트 수신자와 발송 횟수도 별도 승인 대상이다. 운영 인증서나 비밀값을 복제하지 않았다.

## 추가 승인안 C — 서버2 및 실제 자금

파일별 계획은 [PHASE094B_INTEGRATION.md](PHASE094B_INTEGRATION.md)의 서버2 승인안을 유지한다. `internal/ledger/LedgerService.java`, `LedgerDepositVerifier.java`, `LedgerRequestStore.java`, `JdbcLedgerRequestStore.java`, `LedgerAccountAuthentication.java`와 신규 `CreditFundingController/Service/ApprovalRepository`, `internal/security/SecurityConfig.java`가 대상이다. 모두 `internal-server/src/main/java/` 아래이며 현재 미수정이다. 서버1 전용 FundingClient/Controller 및 회귀 테스트도 별도 승인이다.

DB2에는 여신 전용 승인/단일 요청 인증 위임과 30자 requestNo·operation·실제 원장 참조의 유일 매핑이 필요하다. 기존 일반 입금 승인·비밀번호 잠금·FDS·동결 검증을 보존하고 기존 원장 서비스의 트랜잭션을 사용한다. 원장 직접 INSERT나 일반 입금의 승인 생략은 금지한다. 정확한 새 sidecar DDL/GRANT는 팀 검토 후 별도 승인을 받아야 한다.

credit의 실제 Bank/Booking 구현은 승인된 원격 성공을 로컬 실제 party 원장/원금/성공 결과에 한 트랜잭션으로 연결해야 한다. ACTIVE 보호 해제는 실제 OTP·활성화일·계좌/FDS·금융 계정 준비와 동시에 검증해야 한다. 응답 유실/중복/서버 재시작/동시 한도·동일 계좌/기장 실패·대사를 격리 DB2와 여신 DB로 검증한 뒤 실제 거래 승인을 별도로 받는다.

## 추가 승인안 D — 기존 앱에 화면 통합

- Flutter: `front/member-app/lib/main.dart`, `common/frame.dart`, `common/go.dart`, `screens/home/home.dart`, `api/client.dart`, `api/auth_api.dart`, `data/session.dart`, 신규 `screens/credit/` 화면. 기존 JWT·세션/로그아웃/화면 이동을 재사용하고 별도 Basic 로그인 제거. 회원/신청/계약은 서버의 본인 목록에서 결정한다. 미확정키 범위를 실제 인증 주체·환경에 결합하고 계정 전환/지연 응답·새로고침을 회귀 검증한다.
- React: `front/staff-web/src/App.jsx`, `components/staff/StaffLayout.jsx`, `api/client.js`, `api/staffApi.js`, 신규 `components/staff/credit/`. 기존 쿠키/CSRF와 현재 직급을 재사용하고 별도 로그인 없이 사이드바에 연결한다. 기존 승인 기능과 여신 팀장 권한을 혼합하지 않는다.

이 파일들은 읽기만 했다. 최종 기존 배포 주소 통합/프록시/인증서·빌드 설정은 별도 승인 대상이며 이번에는 AWS/팀 배포 설정을 변경하지 않았다.

## 귀가 후 순서

1. Git 제외 스크린샷과 아래 파일 목록으로 결과를 검토한다. 기존 개발 서비스는 임의 종료하지 않았다.
2. 계좌 lifecycle·연락처 검증 원본, 서버1 정확한 backchannel/SMS 경로, 개발 DB 네 버전 적용 여부를 승인한다.
3. 서버2 전용 승인·인증 위임·DB2 매핑과 실제 Bank/Booking 변경을 팀과 확정한다.
4. 실제 활성화/자금 통합을 격리 환경에서 검증하고 기존 앱 메뉴·세션 연결을 승인한다.
5. 실제 테스트 계정 로그인·SMS·계좌 거래·배포 검증은 별도 대상/권한/한도를 확인한 후 진행한다.

## 전체 변경 파일

정확한 Git 경로와 단계 구분은 [FILES.md](FILES.md) 최상단의 연속 작업 목록을 따른다. 스테이징·커밋·푸시·병합은 수행하지 않았다.
