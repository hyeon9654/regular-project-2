# Fink! Credit Extension

독립 교육용 마이너스통장·여신 분석 프로젝트다. 기존 팀 프로젝트와 DB·Redis·실행 환경을 공유하지 않는다.

- 현재 범위: PHASE 03-01 계약 도메인·금융 불변식·JDBC 저장 기반. 실제 인출·상환·이자·자동 처리와 공개 금융 API는 미구현이다.
- 작업 브랜치: hyunmin. 최초 커밋 3개와 원격 푸시는 사용자 완료 보고이며 이번 에이전트는 fetch·통합·add·commit·push를 하지 않는다.
- 신규 PostgreSQL은 별도 승인 후 V001/V002/V003과 제약을 검증했다. Redis·Python 3.12는 미구성이고 실제 SMS는 발송하지 않았다.
- 상세 결과: [docs/PROGRESS.md](docs/PROGRESS.md).

## 구조

```text
credit-api/           Java 17 / Spring Boot 4.2.0 / Gradle 8.14.3
credit-ai/            독립 Python venv / FastAPI / Health only
database/
  migrations/        신규 전용 DB에 적용·검증된 V001, V002, V003
  provisioning/      신규 클러스터 전용 수동 SQL 참고안
  fixtures/          승인 후 별도 적용할 가상 데이터
frontend/member-app/ 향후 Flutter
frontend/staff-web/  향후 React
docs/                정책·아키텍처·DB·API·ML·검증·진행 기록
scripts/             신규 프로젝트 전용 빌드
```

## 외부 연결 없는 검증

PowerShell에서 credit-extension을 작업 경로로 사용한다.

```powershell
.\scripts\Build.ps1
Set-Location credit-ai
.\.venv\Scripts\python.exe -m unittest discover -s tests -v
.\.venv\Scripts\python.exe -m pip check
```

기존 신규 `.venv`는 Python 3.15 임시 API 검증 환경으로 보존한다. Python 3.12 실행 파일을 확보한 뒤 별도 `.venv312`에서 전용 의존성과 Health를 검증해야 하며 현재 전환은 미완료다. 기존 ai-server 가상환경은 활성화하지 않는다. ML용 바이너리 라이브러리는 아직 설치·실행 검증하지 않았다.

## 기본 기동

빌드된 jar를 Java 17로 `java -jar credit-api/build/libs/credit-api-0.0.1-SNAPSHOT.jar` 실행하면 루프백 18080을 사용한다. 기본 DB·Redis·Flyway는 비활성이다. `/health`는 프로세스 상태이며 `/health/ready`는 `503 NOT_CONFIGURED`가 정상 기본값이다. 기존 DB나 Redis를 조회하는 Health가 아니다.

Python은 credit-ai에서 `.venv/Scripts/python.exe -m credit_ai`로 실행한다. 기본 루프백 18000을 사용하며 Worker·모델이 없다. 기동 명령은 설명이며 금융 업무 활성화가 아니다.

`.env.example`은 문서용 예시다. 애플리케이션이 자동 로드하지 않는다. 실제 값은 전용 환경변수로 주입하고 출력하지 않는다. 비활성 상태에서도 외부 연결 문자열을 기존 서비스의 값으로 채우지 않는다.

## DB 실행·브랜치 승인

[ENVIRONMENT.md](docs/ENVIRONMENT.md)에 대상·포트·역할·실행 기록을 정리했다. PHASE 03-01은 승인된 127.0.0.1:15432/fink_credit_dev만 사용한다. Docker·Python·Redis는 설치하지 않는다.

현재 Git 운영은 hyunmin 기준이다. 과거 feature/credit-line 생성은 역사 기록이며 현재 브랜치를 만들거나 전환하지 않는다. 기존 시스템 변경·커밋·푸시는 승인되지 않았다.


기존 Fink와의 기술 스택 비교는 [STACK_ALIGNMENT.md](docs/STACK_ALIGNMENT.md)에 있다. 시스템 기본 Java를 바꾸지 않고 신규 빌드에 Java 17을 선택한다. Python 3.12가 없어 API .venv 3.15를 보존했으며 3.12 실행 검증은 미완료다. PostgreSQL은 database/pg_runtime.py로 신규 대상·역할·marker를 보호한다. 계약과 원금 잔액의 기반만 구현했고 실제 거래 엔진은 없다.
