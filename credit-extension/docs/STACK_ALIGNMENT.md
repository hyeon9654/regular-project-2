# Fink 기술 스택 정합성 — 현재 집 PC 기준

소스 선언, 설치 실행 파일, 프로젝트 전용 환경, 과거 학교 환경 보고를 구분한다. 기존 DB/Redis에 버전 조회 접속을 하지 않았다. 기존 start.py·Worker·가상환경을 실행하거나 변경하지 않았다.

## 비교표

| 항목 | 기존 Fink 확인 근거 | 이전 credit-extension | 이번 정합성 결과 |
|---|---|---|---|
| Java | external/internal build.gradle toolchain=17, 로컬 JDK 17.0.20.1 설치 | 21.0.12.1 | 17.0.20.1로 빌드·실행. 시스템 기본 Java 21은 변경하지 않음 |
| Spring Boot | 두 build.gradle 4.2.0 | 4.2.0 | 동일 유지 |
| Gradle | 기존 Wrapper 8.14.3 | 8.14.3 | 동일, 신규 전용 캐시·Wrapper |
| dependency-management | 두 build.gradle 1.1.7 | 1.1.7 | 동일 |
| AI Python | 학교 전용 환경 3.12.2는 사용자 보고. 현재 ai-server 전용 venv 없음 | 신규 .venv 3.15.0 | 목표 3.12, 이 PC 실행 파일 미확인으로 교체 보류. 기존 .venv 보존 |
| 시스템/루트 Python | 기본 3.15.0; 루트 venv는 현재 없음. internal-server의 validation-venv는 cfg상 3.15.0 | 3.15.0 | 전역·팀 환경 미변경. 신규 DB 검증 도구는 별도 database/.venv 3.15.0 |
| FastAPI | ai-server/requirements.txt 버전 미고정, 실제 AI 환경 없음 | 0.168.5 | 기존 설치 버전 미확인. 현재 API 임시 환경 유지, CP312 wheel 후보 확보 |
| Uvicorn | requirements의 uvicorn[standard] 미고정 | 0.58.0 최소 의존성 | 기존 설치 버전 미확인. CP312 wheel 후보 확보, 불필요한 표준 extras는 아직 추가하지 않음 |
| Pandas | fds/requirements.txt 2.3.3 | 미설치 | 같은 2.3.3의 CP312 wheel 확인. AI에 설치하지 않음 |
| NumPy | market/requirements.txt 미고정 | 미설치 | 학교 설치 버전 미확인. 2.5.5는 CP312 해결 후보일 뿐 채택·실행 검증 아님 |
| Scikit-learn | market/requirements.txt 미고정 | 미설치 | 기존 설치 버전 미확인. CP312 해결 후보 1.10.0 |
| LightGBM | fds/requirements.txt 4.7.0 | 미설치 | 같은 4.7.0 wheel 확인 |
| Optuna·Joblib | 기존 requirements에서 명시 버전 미확인 | 미설치 | CP312 후보 5.1.0·1.6.0. 학교 baseline 확보 후 재조정 |
| SHAP | 기존 requirements에서 명시 버전 미확인 | 미설치 | CP312 후보 0.54.1. 실제 import/계산 미검증 |
| Redis Python client | requirements redis>=5,<8 | 미설치 | 범위 내 CP312 후보 7.4.1. Redis 서버 버전과 별개 |
| Redis server | 이 PC 서비스/실행 파일 미확인, 접속하지 않음 | 미구성 | 서버 주요 버전 미확정. Compose image를 임의 최신으로 고정하지 않음 |
| PostgreSQL | 실행 중 기존 서비스 경로의 바이너리 18.1, 기존 포트 5432. DB 접속 버전 조회 아님 | 18.1 바이너리 확인 | 신규 독립 클러스터 18.1 실제 SELECT 확인, 15432·별도 데이터 경로 |
| Flutter | pubspec의 Dart sdk ^3.6.0, .dart_tool·SDK 캐시의 Flutter 3.50.2 | 향후 디렉터리 | 최종 기존 Flutter 앱 모듈 통합 목표. 신규 SDK 설치·화면 생성 없음 |
| Dart | 기존 SDK dart.exe --version 3.14.2 | 미구성 | 향후 기존 SDK 기준. ^3.6.0 선언과 실제 3.14.2 구분 |
| React | package.json ^19.2.8, lock·node_modules 19.3.0 | 향후 디렉터리 | 최종 기존 직원 웹 모듈 통합 목표. 임의 다른 프레임워크 도입 없음 |
| Node.js | 시스템 node --version v22.15.1, 프로젝트 별도 engines 고정 없음 | 미구성 | 기존 실행·lock을 기준으로 향후 검증 |
| 공통 프론트 | lock의 React DOM 19.3.0, Axios 1.20.0, Router 7.18.4, Vite 8.3.0 | 미설치 | 기존 구조·디자인에 맞추고 현재 설치하지 않음 |

MySQL Workbench 번들에서 python312.dll은 발견했지만 독립 Python으로 실행 시 표준 라이브러리 초기화에 실패했다. 이를 사용 가능한 Python 3.12나 기존 AI 환경이라고 간주하지 않았고 번들 설정을 변경하지 않았다. 사용자도 집 PC에 3.12가 없을 가능성을 확인하고 무단 설치 없이 진행하도록 했다.

## 의존성 검증의 수준

API requirements와 향후 ML requirements-ml.in을 분리했다. CPython 3.12·Windows x64·바이너리 전용 조건으로 11개 요청 라이브러리와 전이 의존성 46개 wheel을 신규 캐시에 다운로드했다. requirements-py312-constraints.txt는 이 설치 가능성 조사 후보를 기록하며 운영/학교 환경의 확정 lock으로 주장하지 않는다.

실제 3.12 가상환경 생성·import·테스트·Health는 미실행이다. 3.15 환경을 삭제하거나 최신 라이브러리를 기존 AI 환경에 설치하지 않았다. 기존 버전이 없는 항목은 학교 AI 환경의 버전 목록을 받은 후 맞추며 단순 최신 버전이라는 이유로 채택하지 않는다. 실제 모델 학습은 0회다.

## 서비스 규격

- 기존 external/internal처럼 역할별 최상위 패키지를 사용하여 신규는 credit로 변경했다. Gradle group도 기존 com.bank에 맞췄다.
- Controller·Service·Repository·dto 영역을 업무별로 구성하는 기존 패턴을 따른다. PHASE 03-01에서 credit.contract 아래 domain·repository·service를 추가했다. 금융 HTTP Controller·요청 DTO는 미구현이다.
- 오류 JSON은 기존 ErrorResponse와 같은 `{code,message}`로 맞췄다. 추가 추적 ID는 본문을 확장하지 않고 X-Request-Id 헤더와 구조화 로그에 둔다.
- 입력 400 INVALID_INPUT, 미인증 401 UNAUTHORIZED, 권한 거부 403 FORBIDDEN, 경로 404 NOT_FOUND, 내부 500 INTERNAL_ERROR 방향을 맞췄다. 현재 금융 경로는 인증 미구현 상태로 거부한다.
- 향후 경로는 `/api/customer/credit/**`, `/api/staff/credit/**`로 정리한다. 기존 회원 sub는 양수 고객 ID, role은 CUSTOMER/STAFF, 직원 직급·승인 권한은 별도 검증한다.
- JWT HS256·sub/role/iat/exp 규격만 참고했다. 기존 secret·쿠키·인증 설정을 복사하거나 토큰 발급/검증을 실제 연결하지 않았다.
- Spring constructor 주입·JUnit 5·MockMvc를 유지한다. 명시적 JDBC는 기존 TransferJournal 등의 JdbcTemplate 사용과도 일관되며, 초기 마이그레이션 보호 때문에 자동 ORM을 아직 도입하지 않았다.
- 로그는 SLF4J 구조화 인자로 상태·요청 ID만 남긴다. 기존 원본 예외 전체 로그 방식을 무조건 복제하지 않고 민감한 SQL·비밀이 출력될 수 있는 부분은 제한했다.

## 최종 통합과 독립성

신규 서비스는 기존 금융 플랫폼의 추가 서비스다. 최종 고객 진입은 기존 Flutter 앱, 직원 진입은 기존 React 웹을 목표로 한다. frontend의 별도 디렉터리는 초기 독립 시연 수단이며 필수 별도 앱 배포 구조가 아니다.

실제 메뉴·라우팅·JWT 신뢰/키 공급·직원 권한·게이트웨이 변경은 별도 승인이다. 승인 전 기존 앱·인증 설정·DB·Redis를 변경하지 않는다. 실행 프로세스·Python 가상환경·DB·Redis·원장·AI 모델·Worker·환경변수는 독립 유지한다. PHASE 03-01은 사용자가 이전·커밋을 완료한 hyunmin에서 진행하며 신규 브랜치를 만들지 않는다. 과거 분기 이력은 [PROGRESS.md](PROGRESS.md)에 보존한다.

## Java 산출물 의존성 비교 근거

기존 external-server의 로컬 bootJar와 신규 bootJar의 BOOT-INF/lib 목록을 읽어 비교했다. 기존 서버를 실행하거나 기존 의존성을 변경하지 않았다. 아래는 당시 로컬 산출물 기준이며 원격 운영 서버의 설치 버전을 조회한 결과가 아니다.

| 라이브러리 | 기존 로컬 산출물 | 신규 Java 17 산출물 |
|---|---|---|
| Spring Core | 7.1.0 | 7.1.0 |
| Spring Security Core | 7.2.0 | 7.2.0 |
| Spring Data Redis | 4.2.0 | 4.2.0 |
| Lettuce | 7.8.0.RELEASE | 7.8.0.RELEASE |
| PostgreSQL JDBC | 42.7.14 | 42.7.14 |
| Jackson Databind | 3.1.8 | 3.1.8 |
| Flyway Core | 기존 build.gradle에 명시 의존성 없음 | 12.11.0, 신규 마이그레이션 전용 추가 |

신규 CreditApplication class의 major version은 61(Java 17)로 확인했다. 시스템 기본 java는 21을 유지하고 신규 빌드·실행에 설치된 17을 선택했다. 버전 통일을 위해 기존 실행 환경이나 시스템 기본값을 변경하지 않았다.
