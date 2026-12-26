# 독립 여신 시스템 아키텍처

## PHASE 04 현재 구현

기준선은 hyunmin/bca4cace910f3f0a66ca867f076b4d5acf2c6d28이다. PHASE 03-03은 사용자 커밋 완료 상태여서 미커밋 복구 패치와 별도 감사는 생략했다. 이후 단락의 PHASE 02~03 범위 설명은 과거 기록이다.

`CreditWorkflowController`는 local-demo에서만 등록된다. `LocalDemoConfiguration`이 명시적 opt-in·단일 local-demo 프로파일·127.0.0.1 바인딩·전용 DB·Redis 비사용을 강제한다. 신뢰 주체는 Basic 인증 SecurityContext를 DemoActors의 서버 UUID에 연결해 얻으며 직원/고객 권한과 DB의 demo_principal 역할을 이중 확인한다. 실제 Fink JWT를 자동 신뢰하지 않는다. 기본 프로파일은 기존 금융 경로 차단을 유지한다. CSRF 쿠키·헤더 검증도 유지한다.

Controller → WorkflowService/AgreementService → WorkflowStore(JdbcTemplate) → V006~V008 제한 함수로 신청/추천·직원 결정·조건 동의·OTP·활성화를 처리한다. 현재 교육용 추천만 cap/rate 설정을 사용한다. 직원 결정은 불변 이력, 동의는 조건/약관 버전 snapshot이다. 실제 소득·신용·DSR 분석은 없다. 활성화가 새 계약·독립 CASH 계좌·원금/예금부채 계정을 같은 transaction에서 만들며 실제 자금 이동은 없다.

OTP는 SecureRandom 6자리, HMAC-SHA256(서버 pepper + 목적/회원/신청/challenge/조건/약관/코드 결합), DB 실패 횟수·만료·일회 소비를 사용한다. Java는 비밀값을 argv/log/HTTP에 넣지 않고 기존 Python 도구의 stdin에만 전달한다. LocalOtpOutbox → demo.py deliver가 Windows 사용자 DPAPI 파일로 암호화한다. 이 구현은 SMS나 운영 Redis OTP가 아니다. 실패 카운터는 commit한 뒤 오류 응답하고, 활성화 실패 시 OTP 소비와 새 객체 전체를 rollback한다.

신청/활성화 자격은 기존 테스트 관측에서 네 상태 확인·60초 미만을 재검증한다. 관측 갱신 CLI는 명시적 TEST_FIXTURE 시각만 갱신하며 제한을 해제하지 않는다. 외부 FDS와 분산 동시성이 해결된 것은 아니다. 인출·상환은 V004/V005와 기존 서비스를 그대로 사용한다. 상환은 별도 원금 전용 확인 fixture가 없으면 거부한다. 정상금리·이자 계산·운영 채무 확인은 이번 구현에 포함하지 않는다.

직접 실행은 [TALEND_LOCAL_DEMO.md](TALEND_LOCAL_DEMO.md)를 따른다. 기본 공통 readiness는 Redis 미구성 때문에 503이며 전용 DB는 UP이다. Redis를 연결해 이를 우회하지 않는다.

## PHASE 03 이하 과거 기록

PHASE 03-03: RepaymentService는 신뢰 주체→유형별 멱등 확보→계약 잠금/소유 확인→원래 성공 복구 또는 명시적 원금 전용 정책→DB 상환 실행 순서다. 같은 DataSource/READ COMMITTED·기존 예외 분류·계좌 연결·원장 정합성을 재사용한다. 잠금 순서는 멱등→계약→확인 자료/지급 연결→현금 계좌→원장 계정 정렬→새 분개로 인출과 호환된다. FDS/연체 정상 관측을 상환의 필수 조건으로 사용하지 않으며 동결 계좌 및 사용이 확인되지 않은 재원은 거부한다. 일반 실행은 인증 및 원금 전용 정책 미구성으로 Fail-Closed다. 공개 상환 API는 없다.

- 기준일: 2026-12-26 (Asia/Seoul)
- 상태: PHASE 03-02 독립 테스트 원장 인출 엔진 구현. 실제 고객 공개 API·기존 자금 연동·배포는 미구현
- 관련 문서: [PRODUCT_POLICY.md](PRODUCT_POLICY.md), [ML_DESIGN.md](ML_DESIGN.md)

## 근거 구분

이 문서의 기존 코드 확인은 로컬 HEAD `8c016904193c24f5a251c19250dc49e3361d2ad7`의 읽기 전용 조사에 한정한다. PHASE 01 당시에는 운영 접속·원격 최신화·팀원 브랜치 통합 테스트를 하지 않았다. 이후 승인된 fetch·신규 환경 검증과 PHASE 02-FIX 결과는 [PROGRESS.md](PROGRESS.md)를 따른다.

### 팀원의 FDS 개발 진행 보고 — 검증 미완료

다음은 사용자가 전달한 보고이며, 현재 main 통합 완료나 체크아웃 코드 검증 결과로 취급하지 않는다.

| 보고 항목 | 전달된 내용 |
|---|---|
| 운영 모델 | 기존 LightGBM V2 유지 |
| 개인화 LightGBM | 합성 데이터 편향·일반화 한계로 운영 미적용 |
| 신규 엔진 | Python 기반 고객 로그 검사 엔진 |
| 분석 범위 | 고객 전체 계좌의 최근 90일 거래 |
| 분석 관점 | 금액·시간대·빈도·신규 수취인·일 누적 금액·행동 변화 |
| 판정 영향 | 실제 거래 판정에 반영하지 않는 Shadow 방식 |
| 작업 큐 | 기존 FDS와 고객 로그 검사를 분리 |
| Redis | 팀원 기능은 기존 인스턴스 재사용 예정 |
| 실행 방식 | 기존 start.py 실행 시 FastAPI와 관련 Worker 자동 실행 예정 |
| 실행 제어 | AI_WORKERS_AUTOSTART=false 지원 예정 |
| 테스트 | Python 195건 통과 보고. 이 작업에서는 재실행하지 않음 |
| 작업 브랜치 | integration/customer-log-shadow. checkout·merge·cherry-pick하지 않음 |
| 통합 상태 | main 미반영, Spring-Python 통합 테스트 진행 예정 |

팀원의 인스턴스 공유 계획은 팀원 기능 내부 계획이다. 신규 여신 시스템도 같은 Redis를 쓰기로 승인된 것이 아니다.

## 시스템 경계

사용자 확정 원칙은 독립 Spring Boot·PostgreSQL·Redis·Python 환경이다. 아래는 전체 목표 설계이며 Worker·학습·자격 연동은 미구현이다. 실제 구축 범위는 문서 말미와 ENVIRONMENT.md를 따른다.

```mermaid
flowchart LR
    C[기존 Fink 고객 앱 · 연동 승인 대기] --> A[신규 Credit API]
    S[기존 Fink 직원 웹 · 연동 승인 대기] --> A
    A --> D[(신규 Credit PostgreSQL)]
    A --> R[(전용 Credit Redis)]
    W[독립 여신 AI Worker] --> R
    T[독립 학습·평가 환경] --> M[승인된 모델 산출물]
    M --> W
    A --> E[읽기 전용 자격 검증 어댑터]
    E -. 후속 연결 승인 필요 .-> F[기존 실제 동결·미해결 사건]
    L[기존 고객 로그 Shadow 검사] -. 자격 차단에 사용 금지 .-> X[신규 인출 판정과 분리]
```

- 기존 external-server·internal-server·ai-server를 신규 서비스의 실행 진입점으로 사용하지 않는다.
- 기존 start.py·job_worker.py·Redis 설정을 변경하거나 신규 기능 때문에 실행하지 않는다.
- 독립 서비스 시작 시 기존 프로그램을 하위 프로세스로 실행하지 않는다.
- 기존 금융 요청 API·preflight·원장 쓰기·동결 변경 메서드를 호출하지 않는다.
- 직원 심사·상품 기준금리·대출 원장·학습 데이터는 신규 DB에만 기록한다.
- 초기에는 신규 원장 안의 테스트 현금·거래 상대 계좌를 이용하는 C안을 제안한다. 실제 일반 계좌 연동은 별도 승인 대상이다.

## 실행 자원 분리안

다음은 신규 전용 포트다. PHASE 02 당시 OS 수신 목록으로 충돌 여부를 확인했고 Java·Python Health와 신규 PostgreSQL에서 사용했다. Redis·화면 포트는 미구성 후보이며 향후 기동 전 다시 점유 여부를 확인한다.

| 자원 | 신규 후보 | 격리 원칙 |
|---|---|---|
| Spring Boot | 127.0.0.1:18080 | 별도 JVM·설정·기동 경로 |
| PostgreSQL | 127.0.0.1:15432 | 별도 인스턴스·DB·계정·데이터 디렉터리 |
| Redis | 127.0.0.1:16380 | 별도 인스턴스·영속 저장소·연결 설정 |
| 여신 Python API | 127.0.0.1:18000 | 별도 가상환경·의존성·진입점 |
| 여신 Python Worker | 외부 수신 포트 없음 | 별도 프로세스·큐·상태 확인 키 |
| 직원 웹 | 127.0.0.1:15173 | 별도 프로젝트·프록시·인증 연계 설계 |
| 고객 앱 웹 시연 | 127.0.0.1:14000 | 기존 앱과 별도 진입점 또는 프로젝트 |

신규 실행 설정은 별도 파일과 환경변수로 관리한다. 아래 목록은 PHASE 01 설계의 이름 후보이며 실제 골격에서 사용하는 이름·기본값은 [.env.example](../.env.example)과 application.yml이 기준이다.

- CREDIT_DB_URL, CREDIT_DB_USER, CREDIT_DB_PASSWORD
- CREDIT_REDIS_URL
- CREDIT_AI_URL
- CREDIT_AI_WORKERS_AUTOSTART
- CREDIT_SCHEDULER_ENABLED
- CREDIT_SMS_ENABLED

연결 설정 누락 시 기존 DB·Redis·API로 자동 대체하지 않도록 설계한다. 초기 개발 기본 상태는 Worker·스케줄러·실제 SMS를 명시적으로 켜기 전까지 비활성으로 두는 안을 제안한다. 최종 신규 실행 명세는 후속 승인 대상이다.

팀원 보고의 AI_WORKERS_AUTOSTART=false는 기존 프로그램의 예정 기능이다. 현재 체크아웃 코드에서 지원됨을 확인했다고 주장하거나 기존 start.py를 안전하게 실행할 수 있다는 근거로 사용하지 않는다.

## 기존 코드에서 확인한 연결 제약

| 근거 파일 | 확인한 구조 | 신규 설계의 영향 |
|---|---|---|
| [서버1 SecurityConfig](../../external-server/src/main/java/external/security/SecurityConfig.java) | 고객·직원 경로에 JWT 역할 적용, 나머지 거부 | 기존 토큰을 별도 서비스가 자동 신뢰하는 것은 아님 |
| [서버2 SecurityConfig](../../internal-server/src/main/java/internal/security/SecurityConfig.java) | 특정 mTLS 이체 HTTP 경로만 조건부 허용 | 신규 읽기 HTTP 경로가 이미 있다고 가정하지 않음 |
| [LedgerQueue](../../external-server/src/main/java/external/queue/LedgerQueue.java) | 조회도 기존 Stream에 요청·응답 기록 | DB SELECT와 시스템 전체 무부작용은 다름 |
| [LedgerRepository](../../internal-server/src/main/java/internal/ledger/LedgerRepository.java) | 특정 해제가 연결되지 않은 동결의 존재를 검사 | 마지막 상태 한 줄로 모든 동결 해제를 판단하지 않음 |
| [IncidentRepository](../../external-server/src/main/java/external/incident/IncidentRepository.java) | 사건별 종료 단계 구분 | 한 사건 종료를 회원 전체 제한 해제로 해석하지 않음 |
| [ExplanationService](../../external-server/src/main/java/external/incident/explanation/ExplanationService.java) | 해제 승인과 원장 해제 처리 대기 구분 | 승인된 보고서만으로 추가 인출 허용 금지 |
| [FdsClient](../../external-server/src/main/java/external/transfer/FdsClient.java) | 기존 요청별 FDS 보류와 오류 처리 | 신규 자격 확인에서 실행형 FDS 검사 호출을 재사용하지 않음 |

상대 링크는 저장소 파일의 근거 위치를 가리킨다. 문서와 코드가 다를 경우 버전·통합 상태를 다시 확인해야 한다.

## FDS·소명 연동 경계

실제 저장값과 신규 설계 상태를 구분한다.

| 기존 근거 | 로컬 코드·SQL에서 확인한 값 |
|---|---|
| DB2 restriction.action | 동결, 해제. releases_id로 대상 동결을 연결 |
| DB1 incident.risk_level | 저위험, 고위험 |
| DB1 progress.stage의 현재 SQL 허용값 | 탐지, 소명도착, 상신, 오탐종결, 홀딩해제, 재소명요청, 동결, 동결유지, 동결해제 |
| DB1 report.status | 대기, 승인, 반려 |
| DB1 report.action | 해제, 동결유지 |
| 기존 요청별 FDS 보류 코드 | FDS_PENDING, FDS_UNAVAILABLE, FDS_HELD |

Java 호환 처리에는 소명요청·검토중·기한초과·반려 등의 분기도 있다. 이 값들이 위 SQL의 progress 허용값과 같다고 단정하지 않는다. 반려는 현재 report.status의 실제 값이고, 결재 반려 시 동결유지 진행 이력을 기록하는 흐름이 있다.

자격 제한은 실제 미해제 동결, 미해결 사건, 소명 요구·심사·유지 상태를 기반으로 한다. 다음 정보는 직접 차단 근거로 사용하지 않는다.

- Shadow 검사 점수·검사 결과·분석 실패.
- 신규 여신 AI의 예측값 하나만을 근거로 하는 자동 거절.
- 원본 계약·제한 상태 확인 없이 사용하는 앱 메모리 상태.

기존 FDS의 LOW도 요청 보류로 처리되는 로컬 코드가 있으므로 저위험이라는 이름만 보고 허용하지 않는다. 회원 전체·계좌별 집계와 미해결 범위는 [O13](PRODUCT_POLICY.md#상세-설계-후-확정할-정책)에서 확정한다.

읽기 어댑터의 설계 출력 후보는 판정 결과, 회원·계좌·사건 식별자, 제한 근거, 원본 버전·이벤트, 관측 시각, 원본 시각, 오류 사유다. 이것은 신규 DTO 제안이며 기존 API 계약이 아니다.

제한 조회 실패·신선도 부족·알 수 없는 상태는 추가 인출을 허용하지 않는 방향으로 제안한다. Shadow 검사 서비스의 가용성이 신규 자격 검증의 필수 의존성이 되어서는 안 된다.

기존 큐를 이용한 조회는 Redis 데이터와 작업 처리를 발생시킨다. 직접 운영 DB 조회는 사용자 사전 승인이 필요하다. 따라서 현재 허용 범위에서는 로컬 문서·후속 신규 테스트 상태만 사용할 수 있으며, 실제 상태 연결 방법은 승인 대기다.

### 동시성의 한계

기존 DB2의 동결·출금 조정과 신규 DB의 인출은 단일 트랜잭션이 아니다. 직전 상태 재조회·짧은 판정 유효기간만으로 완전한 원자성을 보장하지 못한다. 신규 신청·활성화·매 인출·이자 납부용 인출에서 재검증하도록 제안하되, 재조회 직후 제한이 바뀌는 경합은 별도 통합 설계 항목으로 남긴다.

기존 DB의 락·트리거·프로시저를 무단으로 추가하여 해결하지 않는다. 통합 완료 전 C안의 테스트 원장 범위에서 이 한계를 명시한다.

## 신규 DB와 원장 경계

- 기존 DB에 Schema·테이블·계정·권한을 추가하지 않는다. 신규 DB는 독립 인스턴스를 설계 기준으로 한다.
- 신규 코드가 기존 Entity를 자동 스캔하거나 기존 DataSource에 연결되지 않도록 별도 애플리케이션 루트를 사용한다.
- 새 DB의 실제 생성·마이그레이션·인덱스·제약은 구현 승인 후 진행한다.
- 기존 회원·계좌 ID는 필요한 경우 논리적 참조로만 보관하고 기존 테이블에 FK·트리거·쓰기 연결을 만들지 않는다.
- 기존 거래 데이터는 승인된 읽기·반입 방법으로 확보하고 출처·관측 시각을 보존한다. 신규 원장과 별도 저장 영역을 사용한다.
- 기존 LedgerCopySync·LedgerCopyWriter를 신규 대출 원장에 연결하거나 사본 동기화를 변경하지 않는다.

신규 DB의 설계 영역은 상품·기준금리, 신청·심사, 약정·동의, 원장·한도, 이자 발생·청구·납부, 연체·만기·연장, 자격 관측, 작업·멱등성, 분석·예측이다. 테이블명과 컬럼은 아직 확정한 DDL이 아니다.

원장 설계 기준은 금액 대응 기록, 요청의 고유성, 같은 요청의 금액·대상 불일치 거절, 한도 초과 방지, 원금·이자 분리다. 납부용 인출과 납부는 별도 분개를 같은 신규 DB 트랜잭션으로 확정하는 방안을 제안한다.

계약 활성화의 회원별 경쟁, 동시 인출·상환, 납부 예약과 확정, 작업 중복을 신규 DB의 제약·잠금·트랜잭션으로 검증한다. Redis 락이나 화면 버튼 비활성만으로 금융 정합성을 보장하지 않는다.

## Worker·스케줄러·Redis

- 신규 Redis만 사용하며 기존 stream:ledger, ledger-workers, ai:jobs:* 및 OTP 키를 읽거나 변경하지 않는다.
- 키 후보는 credit:otp:*, credit:jobs:*, credit:worker:*다. 기존 Redis에 이 키만 추가하는 방식은 선택하지 않는다.
- 신규 작업 전송 형식은 후속 설계에서 결정한다. 기존 원장 Streams와 기존 AI List·Hash·Sorted Set 구조를 같은 것으로 취급하지 않는다.
- 신규 AI Worker는 여신 예측만 처리하며 기존 FDS·Shadow·소명 작업을 소비하지 않는다.
- 자동 납부는 실행할 때마다 현재 제한 상태와 이미 납부·예약된 금액을 확인한다. 연체 발생 후에는 재시도라도 추가 대출을 허용하지 않는다.
- 작업 고유키는 확정 정책에 따라 계약 ID·업무일·업무유형으로 둔다. 회차·시도·lease·계약 버전·실제 실행 시각은 별도 이력이며 재시도마다 다른 업무 키를 만들지 않는다. 실제 스케줄러는 미구현이다.
- 대출 일 마감·청구·자동 납부·금리 재산정·만기 안내·만기 전환은 서로 다른 작업으로 추적한다.
- 스케줄러는 Asia/Seoul 업무일을 사용한다. 재기동 누락 복구·다중 실행 중복 방지·성공 기록과 outbox 등은 설계 제안이며 미구현이다.
- 실제 SMS는 별도 승인 전 비활성이다. 발송 재시도가 인증번호 재사용·안내 중복으로 이어지지 않게 설계한다.

## 프론트엔드·인증·SMS

기존 Flutter 메뉴와 React Route를 수정하지 않는 독립 앱·웹 진입점을 제안한다. 기존 JWT·쿠키의 별도 서비스 공유, CSRF, 직원 세부 권한은 자동 재사용된다고 가정하지 않는다. 인증 연계는 후속 설계·승인 대상이다.

기존 SmsSender는 수정하지 않는다. 독립 프로세스에서 기존 클래스를 호출할 범용 SMS API가 이미 있다는 가정도 하지 않는다. 발송기 재사용 어댑터가 필요하면 별도 승인하며, 초기 문서 단계에서는 모의 인증 흐름만 설계한다. 회원가입 OTP·대출 약정 OTP·직원 로그인 OTP의 목적과 저장공간을 분리한다.

## 향후 팀원 기능 통합 후 검토

팀원의 main 반영과 Spring-Python 통합 검증이 확인된 뒤 고객 전체 계좌 90일 조회·전처리 방식을 읽기 전용으로 검토할 수 있다. 개인정보 최소화, 거절·처리중 거래 제외 또는 별도 집계, 계좌 간 자기 이체 중복, 시점 누수, 조회 부하를 함께 검토한다.

거래조회 로직 참고가 Shadow 점수의 차단 전환이나 기존 코드 수정·공유 Redis 사용을 승인하는 것은 아니다. 신규 시스템 핵심은 자금 흐름·원금·상환·재인출·이자 부담·미래 자금 부족·만기 위험이다. 일반 이상거래 탐지 엔진을 중복 개발하지 않는다.

## 승인 경계

PHASE 01은 문서, PHASE 02는 독립 골격·신규 PostgreSQL 검증, PHASE 02-FIX는 문서 복구까지 수행했다. 현재 PHASE 03-01은 hyunmin에서 계약 도메인과 신규 DB V003만 확장한다. 기존 파일·AWS·팀원 작업을 변경하지 않으며 실제 거래 엔진·인증 연계·발송·배포는 각각 후속 승인이 필요하다.


## PHASE 02 초기 골격

독립 Credit API에 명시적 DB·Redis 활성화 플래그, 연결 대상 보호, 전용 marker 확인 후 실행하는 Flyway, Clock 기반 Health와 공통 오류를 구성했다. 기본 플래그는 비활성이며 기존 연결로 대체하지 않는다. 신규 Python은 독립 venv와 Health 골격만 있다. 기존 Worker·Shadow·FDS를 시작하거나 수정하지 않았고 금융 업무 로직도 구현하지 않았다.

실행 환경·연결 보호는 [ENVIRONMENT.md](ENVIRONMENT.md), 원장·테이블 설계는 [DB_DESIGN.md](DB_DESIGN.md), 현재 API와 향후 후보의 구분은 [API_SPEC.md](API_SPEC.md)를 따른다. 기존 PHASE 01 문서 4개는 해시 보존 확인 후 신규 docs로 이관했다. PHASE 02에서도 기존 금융 API·실제 SMS·기존 인프라 연결을 수행하지 않았다.


## PHASE 02 최종 스택과 통합 목표

Java 17·Boot 4.2.0·Gradle 8.14.3, credit 최상위 패키지, Fink의 code/message 오류 규격과 고객·직원 URL 설계로 통일했다. PostgreSQL 18.1은 별도 데이터 디렉터리·15432·전용 DB로 생성하고 V001/V002를 검증했다. Redis와 Python 3.12 전환은 미완료다. [STACK_ALIGNMENT.md](STACK_ALIGNMENT.md)와 [ENVIRONMENT.md](ENVIRONMENT.md)에 근거와 한계를 기록한다.

최종 서비스는 기존 Fink Flutter 고객 앱과 React 직원 웹에서 신규 여신 기능을 사용하는 구조를 목표로 한다. 신규 frontend 디렉터리는 초기 독립 검증을 위한 준비 공간이며 필수 분리 앱·웹을 뜻하지 않는다. 기존 회원 ID·JWT·직원 권한과 호환되도록 설계하되 실제 메뉴·라우팅·인증 연동은 별도 승인 후 진행한다.

## PHASE 03-01 계약 기반의 데이터 흐름

```mermaid
flowchart LR
    T[격리된 테스트 fixture] --> D[(신규 DB V003)]
    C[ContractConfiguration · DB 명시 활성화] --> R[ContractRepository · 명시적 JDBC]
    R --> D
    R --> L[LoanContract 불변 snapshot]
    S[ContractService · 내부 전용] --> R
    S --> G[활성화·해지 workflow 미구현 거부]
    S --> U[FDS·연체 미확인 시 인출 사전조건 거부]
    L --> V[가용 한도 = 약정 - 원금]
```

기본 비활성 설정에서는 Repository·Service·연결 객체를 생성하지 않는다. 명시적으로 신규 DB를 활성화한 경우에만 JDBC/트랜잭션 관리자를 구성한다. HTTP 금융 Controller·계약 생성 서비스·기존 Fink 어댑터는 없다.

계약 행에 한도·사용 원금·version을 함께 두어 원금<=한도를 CHECK로 보장하고 가용 한도 중복 저장을 피한다. V001/V002 원장을 새로 만들지 않고 전용 원금 자산 계정을 FK로 연결한다. V003의 지연 잔액 대조와 임시 기장 차단은 [DB 설계](DB_DESIGN.md)를 따른다.

상태 전이 저장은 트랜잭션·행 잠금·낙관적 version 검사가 필요하다. 실제 심사·OTP·최종 이자 정산이 없으므로 Service의 정상 활성화·해지는 차단하고 저장 성공은 테스트에서만 검증했다. 금융 작업 멱등성·자동 만기·연체 처리까지 구현한 것은 아니다.

추가 인출 사전 조건은 계약 ACTIVE, 시작일 이후·서울 날짜 만기일 이전, 양수 잔여 한도, 해당 고객의 현재 검증된 FDS/연체 제한 정보를 요구한다. 현재 서비스는 마지막 정보를 취득하지 않으므로 fail closed다. freshness 확인의 TTL·기존 상태와 인출 사이 원자성은 후속 통합 설계이며 임의로 확정하지 않는다. Shadow/AI 점수를 제한 근거로 사용하지 않는다.

## PHASE 03-02 내부 인출 흐름

```mermaid
flowchart LR
    R[계약 ID·금액·키] --> A[신뢰된 주체 제공자]
    A --> I[멱등 요청 확보]
    I --> C[계약 행 잠금·소유 확인]
    C --> S{기존 성공}
    S -->|예| O[원래 결과 복구]
    S -->|아니오| E[최신 시각·네 제한·한도 검증]
    E --> F[권한 제한 DB 함수]
    F --> L[두 분개·확정·원금 갱신·성공 결과]
    L --> T[지연 정합성 검증·COMMIT]
```

DrawdownService는 기존 DataSource의 TransactionTemplate/READ COMMITTED를 사용한다. 동일 JdbcTemplate이 같은 바인딩 연결을 사용함을 실제 테스트로 확인했다. 다른 격리수준의 기존 트랜잭션을 조용히 수용하지 않으며 DB 진입 함수도 READ COMMITTED를 요구한다.

잠금 순서는 멱등 요청→계약→관측/지급 연결→고객 계좌→원장 계정 UUID 정렬→이번 요청의 새 분개다. 기존 원장을 먼저 변경하고 계약을 나중에 잠그지 않는다. 미래 상환도 이 순서를 따라야 한다. 계약 획득 후 Java Clock을 읽고, DB는 계좌 대기까지 끝난 뒤 DB 최신 시각으로 기간/60초 유효성을 다시 검사한다. 임의 SQL·미래 작업까지 교착이 불가능하다고 주장하지 않으며 잠금 실패는 성공으로 처리하지 않는다.

기존 60초 미확정 문장은 PHASE 03-01 당시 기록이다. 이번 승인으로 60초 미만·만기일 00:00이 확정됐다. FDS·동결·미해결 소명·연체를 별도로 확인한다. 실제 FDS에 접속하지 않으며 DB의 양성 관측 출처와 Java 양성 제공자는 테스트 전용이다. 일반 실행의 주체는 미구성 오류, 제한 제공자는 UNKNOWN으로 거부한다. 60초는 외부 FDS와 독립 DB의 분산 동시성을 해결하지 않는다.

RequestLogFilter의 서버 생성 requestId를 MDC로 전달하고 내부 호출은 누락 시 새 추적 ID를 만든다. 실패는 코드·추적 ID만 기록하며 본문/금액/고객/키/SQL/비밀을 로그에 넣지 않는다. 감사 테이블·자동 재시도·공개 장애 주입 기능은 추가하지 않았다.
