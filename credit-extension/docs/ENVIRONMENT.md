# PHASE 02 독립 실행 환경 — 집 PC

## PHASE 04 로컬 HTTP 테스트 추가

사용자 커밋 bca4cac을 기준으로 기존 Java 17·Spring Boot 4.2.0·Gradle 8.14.3·PostgreSQL 18.1 및 database 전용 Python 도구를 재사용했다. 추가 설치/의존성 변경은 없다. 신규 V006~V008만 기존 전용 DB 127.0.0.1:15432/fink_credit_dev에 적용했다. 기존 V001~V005는 불변이다.

실제 실행 절차는 [TALEND_LOCAL_DEMO.md](TALEND_LOCAL_DEMO.md)다. demo.py는 사용자별 DPAPI 인증 파일을 생성하고 비밀번호를 child env로만 Java에 전달한다. local-demo + CREDIT_LOCAL_DEMO_ENABLED=true + 단일 프로파일 + 루프백 + 전용 DB + Redis 비활성 검사를 모두 통과해야 한다. 다른 프로파일과 혼합하거나 외부 바인딩이면 거부한다. 실제 Fink 인증·FDS·SMS는 연결하지 않는다.

기본 API 18080은 CREDIT_API_PORT로 변경 가능하며 포트 사용 중이면 실행을 거부한다. health는 200, readiness는 database=UP/redis=NOT_CONFIGURED인 기존 정책상 503이다. 이번 작업의 HTTP 테스트가 직접 띄운 서버는 종료했고 PostgreSQL과 새 UUID 검증 자료는 보존했다. 수동 데모는 새 session으로 분리해 실행할 수 있다. .local 인증/OTP/이전 session/로그와 runtime 데이터는 모두 Git 제외다.

기준일은 2026-12-26이다. 기존 PHASE 02 환경 기록을 유지하며 PHASE 03-01은 승인된 신규 DB만 사용한다. 기존 DB·Redis에는 접속하지 않았다. 현재 작업 브랜치는 hyunmin이고 Git 네트워크·통합 작업은 하지 않는다.

## 실행 환경 요약

| 항목 | 확인 결과 |
|---|---|
| 신규 Java | Java 17.0.20.1, Spring Boot 4.2.0, Gradle 8.14.3. 기존 서버 선언과 통일 |
| 시스템 Java | 기본 21.0.12.1 유지. Build.ps1은 설치된 17을 선택하고 JAVA_HOME을 복원 |
| Python 목표 | 기존 학교 ai-server의 3.12.2는 사용자 보고. 집 PC의 독립 3.12 실행 파일·ai-server venv 미확인 |
| 임시 API 환경 | credit-ai/.venv Python 3.15.0 보존. Python 3.12 전환 완료로 보고하지 않음 |
| DB 검증 도구 | database/.venv Python 3.15.0, psycopg·pytest. API·ML 환경과 분리 |
| 신규 PostgreSQL | 18.1, 127.0.0.1:15432, fink_credit_dev. V001/V002 적용·재실행 검증 완료 |
| 신규 Redis | 미구성. Docker·WSL 설치와 서버 주요 버전 선택 대기 |
| OS | Windows 11 Home 10.0.26300. 레지스트리 ProductName의 이전 명칭과 OS Caption을 구분 |

버전별 확인 근거와 후보 의존성의 한계는 [STACK_ALIGNMENT.md](STACK_ALIGNMENT.md)에 있다. 이 문서는 현재 설치·명세·검증 기록을 기술하며 새 버전을 권고하거나 설치하지 않는다.

## PostgreSQL 분리와 권한

| 구분 | 기존 서비스: 읽기 전용 OS 조사 | 신규 Credit 클러스터 |
|---|---|---|
| 포트 | 5432 | 127.0.0.1:15432 |
| 데이터 경로 | C:/Program Files/PostgreSQL/18/data | credit-extension/database/runtime/pg18 |
| 프로세스 | 기존 Windows 서비스 유지 | 사용자 권한 별도 프로세스. Windows 서비스 등록 없음 |
| 네트워크 | 설정 변경 없음 | listen_addresses=127.0.0.1, 전용 DB·역할만 HBA 허용 |
| DB·역할 | 기존 이름·계정 사용·접속 없음 | fink_credit_dev, credit_owner, fink_credit_migrator, fink_credit_app |
| 식별 보호 | 기존 설정·데이터 읽기/쓰기 접속 없음 | 전용 경로·postmaster.pid·포트·현재 DB·역할·marker 대조 |

신규 DB는 PUBLIC 권한과 TEMP 권한을 회수했다. app은 CONNECT, credit Schema USAGE 및 업무 테이블 SELECT/INSERT/UPDATE만 가진다. DDL·트리거 비활성화·replication role 변경·marker 및 Flyway 이력 변조는 거부됨을 테스트했다. migrator는 전용 Schema 마이그레이션 역할이며 관리자 권한이 아니다.

credit_guard.environment_marker는 credit_owner 소유이고 값은 `credit-extension-dev-v1`이다. app·migrator는 SELECT만 허용한다. Flyway 완료 후 app의 이력 테이블 권한을 회수한다. 별도 데이터 디렉터리·계정 보호는 기존 DB 접근을 승인하는 것이 아니다.

비밀번호는 실행 중 메모리와 Windows DPAPI 암호문 `.local/credit-postgres.dpapi`에만 두며 코드·명령행·평문 로그·Git·문서에 남기지 않는다. initdb에는 named pipe로 전달했다. 암호문은 현재 Windows 사용자·PC에 종속되므로 다른 PC의 복구용 비밀 저장소로 간주하지 않는다.

## 신규 클러스터 도구와 실행 기록

아래 명령의 작업 경로는 `credit-extension/database`다. 문서에는 명령만 기록하고 PHASE 02-FIX에서는 실행하지 않는다.

```powershell
.\.venv\Scripts\python.exe -B pg_runtime.py status
.\.venv\Scripts\python.exe -B pg_runtime.py start
.\.venv\Scripts\python.exe -B pg_runtime.py stop
.\.venv\Scripts\python.exe -B pg_runtime.py migrate
```

pg_runtime.py는 신규 전용 경로·15432·PID를 검증하고 해당 프로세스만 관리한다. initialize는 비어 있지 않은 디렉터리를 덮어쓰지 않는다. provision은 새 클러스터용이며 기존 구축 DB를 다시 초기화하는 절차가 아니다. 새 프로세스는 재부팅 후 자동 기동되지 않는다.

승인된 migrate를 두 번 실행해 최초 V001/V002 적용과 재실행 시 추가 생성 없음, 성공 이력 2건을 확인했다. Java 17 비웹 기동, 전용 URL·migrator·승인 표식·marker 확인 후 Flyway를 실행한다. clean·baseline·자동 Schema 생성·JPA DDL은 비활성이다. 적용된 V001/V002는 수정하지 않는다. 이후 변경은 별도 승인된 신규 버전으로 진행한다.

demo_minimal.sql은 실행하지 않았다. 현재 테스트 레코드는 합성 원장 제약 검증용이며 실제 대출·납부·고객 데이터가 아니다. 검증 종료 시 test_member/customer_account 각 0건, ledger_account 18건, journal 9건, journal_line 20건을 기록했다. 이 수치를 이번 문서 작업에서 DB로 재조회하지 않았다.

## Health와 Readiness — 이전 실행 결과

| 검증 | 결과 |
|---|---|
| 기본 Java GET /health | 200 UP, 외부 연결 없음 |
| 기본 Java GET /health/ready | 503, database·redis NOT_CONFIGURED |
| 신규 DB만 활성화한 Java Readiness | 503, database UP, redis NOT_CONFIGURED |
| 임시 Python 3.15 GET /health | 200 UP, model NOT_IMPLEMENTED, workers DISABLED |

CREDIT_INFRASTRUCTURE_ENABLED와 CREDIT_DB_ENABLED/CREDIT_REDIS_ENABLED를 분리했다. 기본값은 모두 false이며 기존 대상에 자동 연결하지 않는다. Readiness는 양쪽 모두 UP일 때만 200이다. DB만 성공한 결과를 전체 준비 완료로 보고하지 않는다. database/check_http.py는 DPAPI 자격을 하위 Java 환경변수로만 전달하고 자신이 시작한 프로세스만 종료한다.

## Git 승인 이력

이전 승인된 fetch 후 HEAD는 `8c016904193c24f5a251c19250dc49e3361d2ad7`, origin/main은 `b8bf4077c09c41aedf5212e05d77232d4234aa6e`였다. tree 차이는 27개 경로, credit-extension 충돌은 0개였으므로 당시 동일 tree 조건부 브랜치 생성은 보류했다.

PHASE 02-FIX의 feature/credit-line 생성은 과거 기록이다. 사용자가 첫 커밋을 hyunmin에 Fast-forward 이전하고 해당 브랜치를 삭제한 뒤 최초 커밋 3개·푸시를 완료했다고 알렸다. PHASE 03-01 시작 시 hyunmin/c63c2ad723cd636fc94890eb0f5f369fc3006a8f·깨끗한 트리를 확인했다. 로컬 origin/main 기준 이력 차이는 Behind 44/Ahead 3이다. 이번에는 fetch·통합·add·commit·push를 하지 않는다. 파일 목록은 [FILES.md](FILES.md)를 따른다.

## PHASE 03-01 실행·검증 기록

- 기존 신규 클러스터가 이미 기동 중이었다. 전용 도구로 127.0.0.1:15432/fink_credit_dev, 전용 데이터 경로, PostgreSQL 18.1을 확인했다. 기존 서비스는 조작하지 않았다.
- pg_runtime.connection은 접속 후 DB·역할·서버 주소·포트·marker를 확인하고 불일치 시 연결을 닫는다. 정상 업무 연결은 검증 후 rollback하여 테스트의 격리수준 설정에 영향을 주지 않는다. 최초 provisioning의 marker 생성 전 관리자 bootstrap 경로는 별도로 남겼고 이번에는 실행하지 않았다.
- 새 bootJar로 V003을 적용하고 재실행했다. 성공 이력은 001/002/003 각 1건이다. V001/V002 파일 해시는 작업 시작과 같다.
- 이 PC의 PowerShell 실행 정책이 Build.ps1을 막아 정책을 변경하지 않고 Java 17을 지정해 신규 gradlew.bat를 직접 사용했다. 최종 검증 도구도 전용 Wrapper·오프라인 캐시만 사용했다.
- 아래 명령은 database 작업 경로 기준이다. Java 실DB 테스트 도구는 비밀을 하위 프로세스 환경변수로만 전달하고 로그를 제거/가림 처리한다. 기본 Gradle 테스트는 실DB 테스트 4건을 건너뛰며 DB 연결하지 않는다.

```powershell
.\.venv\Scripts\python.exe -B -m pytest tests --junitxml=../.local/phase03-postgres-tests.xml -q
.\.venv\Scripts\python.exe -B run_contract_java_tests.py
```

Python 테스트는 DB 검증 도구이며 AI/ML 구현·설치가 아니다. Java 실DB 테스트 4건은 전체 fixture를 롤백한다. Python 동시성 증거로 테스트 회원 2개·계약 2개(ACTIVE/CLOSED 각 1개)를 새 UUID로 보존한다. 기존 원장 회귀 테스트도 새 원장 증거를 추가로 보존한다. 기존 PK별 레코드는 해시 비교로 모두 보존됐고 임의 삭제하지 않았다.

## Python 3.12 전환 대기

집 PC의 허용된 설치 경로에서 독립 Python 3.12를 찾지 못했다. MySQL Workbench 번들 python312.dll은 표준 라이브러리 초기화에 실패하여 사용하지 않았다. 사용자는 설치 없이 가능한 작업을 진행하도록 했고 기존 신규 .venv를 보존했다.

API requirements.txt, 개발 requirements-dev.txt, ML requirements-ml.in을 분리했다. CPython 3.12·win_amd64·cp312·바이너리 전용 조건으로 요청 라이브러리 11개와 전이 의존성을 포함한 wheel 46개를 다운로드했다. requirements-py312-constraints.txt는 해결 후보이며 실제 3.12 설치·import·Health 검증이나 학교 환경의 확정 lock이 아니다.

향후 승인된 3.12 실행 파일을 확보하면 별도 .venv312를 구성하고 의존성·테스트·Health를 검증해야 한다. 기존 .venv를 무조건 지우거나 학교 ai-server 의존성을 변경하지 않는다. 이번 단계에서 설치·모델 학습은 하지 않는다.

## Redis 실행 환경 조사와 승인 대기

- Docker CLI 및 표준·사용자 설치 경로에서 Docker Desktop을 찾지 못했다.
- wsl.exe는 Windows stub이며 조사 당시 WSL·Linux 배포판은 미설치였다.
- WSL·VirtualMachinePlatform 선택적 기능은 Disabled로 확인했다. OS 기능을 활성화하지 않았다.
- RAM은 약 16GiB, 조사 당시 C: 가용 공간은 약 48.5GiB였다.
- HypervisorPresent=true와 CPU 가상화 관련 WMI false가 함께 관측돼 BIOS 가상화 상태를 확정하지 않았다. BIOS가 꺼졌다고 단정하지 않는다.
- 신규 Redis 포트 16380은 조사 당시 미점유였다. 현재 미실행이며 기존 Redis에 PING하지 않았다.

설치 검토 초안은 아래와 같으며 승인·실행되지 않았다. 실제 설치 시점에 OS 지원 조건과 배포 버전을 다시 확인해야 한다.

1. WSL2·VirtualMachinePlatform 활성화와 관리자 권한·재부팅을 별도 승인받는다. 기록된 설치 명령 후보는 `wsl --install --no-distribution`이다.
2. WSL·가상화 지원을 확인한 뒤 승인된 Docker Desktop 버전을 선택한다. 설치 명령 후보는 `winget install --id Docker.DockerDesktop --exact --interactive`이며 현재 실행하지 않는다.
3. 초기 WSL·Docker·Redis 이미지·볼륨 예산은 약 8~15GiB로 추정했던 값이며 보장 수치가 아니다. 배포판·업데이트·데이터 증가에 따라 달라진다.
4. 기존 Redis 주요 버전이 미확인이므로 Compose의 CREDIT_REDIS_IMAGE를 임의 최신 버전으로 고정하지 않는다. 이미지 버전은 후속 조사·승인 대상이다.
5. database/redis/compose.yaml은 독립 project·network·volume, 127.0.0.1:16380, 외부 비밀 파일, tmpfs ACL을 사용하는 초안이다. Docker가 없어 config/up/PING은 미검증이다.

설치 대안은 별도 승인된 Linux/WSL 환경에서 독립 Redis를 구동하거나 학교 PC에서 같은 격리 검증을 수행하는 것이다. 기존 Redis를 대체 재원으로 사용하지 않는다. OS 기능·네트워크·디스크 변경과 재부팅은 기존 PC에 영향을 줄 수 있으므로 별도 승인이 필요하며 PHASE 02-FIX에서는 설치하지 않는다.

## 포트·데이터·캐시

| 자원 | 기본 주소·포트 | 상태 |
|---|---|---|
| Credit API | 127.0.0.1:18080 | 이전 Health 검증 완료 |
| 신규 PostgreSQL | 127.0.0.1:15432 | 이전 구축·제약 검증 완료 |
| 신규 Redis | 127.0.0.1:16380 | 미구성 |
| Credit AI | 127.0.0.1:18000 | 임시 Python 3.15 Health 검증 완료 |
| 직원 웹 | 127.0.0.1:15173 | 향후 후보 |
| 고객 앱 웹 시연 | 127.0.0.1:14000 | 향후 후보 |

포트는 전용 환경변수로 변경할 수 있으며 보호 검증도 통과해야 한다. Docker 내부 6379와 기존 서비스의 호스트 6379·16379를 공유하지 않는다. Gradle 캐시는 .cache/gradle, pip 캐시는 .cache/pip, DB 데이터는 database/runtime, 로컬 비밀·로그·검증 산출물은 .local, 가상환경은 각 전용 .venv에 둔다. 모두 Git 제외 대상이며 기존 AI·DB·Redis·Gradle 설정을 변경하지 않았다.

## PHASE 03-02 추가 실행 기록

신규 DB는 중지·stale PID 상태였다. 전용 start 도구가 PID 파일뿐 아니라 pg_ctl 상태를 확인하도록 보완했고, 해당 클러스터만 기동했다. 실제 PG가 stale 파일을 검증·처리하며 도구가 임의로 PID를 삭제하지 않는다. DB/주소/포트/경로/marker를 확인한 뒤 V004를 격리 트랜잭션에서 사전 실행·롤백하고 실제 Flyway로 적용했다. 재실행해도 성공 이력은 001~004 네 건이다.

검증 명령은 기존 database 작업 경로 기준이며 PostgreSQL 결과는 ../.local/phase03-02-postgres-tests.xml에 저장한다. Java 도구는 기존 46건과 신규 인출 테스트를 실행하고 bootJar를 만든다. 테스트 fixture 생성용 CREDIT_TEST_OWNER_PASSWORD는 DPAPI에서 읽어 Java 테스트 하위 환경변수에만 전달한다. 일반 API 설정에 추가하지 않으며 자격 3개를 제거한 로그만 남긴다. 비밀 파일·환경·JUnit·jar는 커밋하지 않는다.

본 단계에서 Python·Redis·Docker·WSL 설치나 기존 서비스 설정 변경은 없다. 일반 Java 실행에 양성 주체/제한 제공자를 설치하지 않아 금융 인출은 Fail-Closed다. 실제 FDS·계좌 연동을 가동한 환경이라고 주장하지 않는다.
