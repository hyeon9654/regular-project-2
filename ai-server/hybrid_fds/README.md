# 고객 로그 Shadow 검사

V2가 **이상으로 판정한 이체(LOW, HIGH)만** 고객 로그 검사 엔진으로 한 번 더 살펴보고 근거를 **기록만** 남긴다. 거래 승인·보류·거절과 알림에는 관여하지 않는다. 기본값은 꺼짐이다.

```text
고객 이체 요청
  └ 서버1 FdsClient ─ 작업 등록 ─> Redis List ai:jobs:fds:* ─> job_worker(V2) ─> 거래 판정   (기존 경로)
        └ 등록한 작업 ID를 ShadowJobs에 알리고 바로 반환
              전용 스레드가 0.5초마다 V2 결과를 확인 (앱이 다시 묻지 않아도 된다)
                정상(NORMAL)·V2 실패 ─> 끝. 고객 이력을 읽지 않고 작업도 만들지 않는다
                이상(LOW, HIGH)      ─> 고객 전체 계좌 이력 조회 → 가명 처리
                    └─> Redis List fds:shadow:v1:* ─> shadow_worker(규칙 엔진) ─> 기록 24시간
```

**V2가 놓친 거래는 이 검사도 보지 않는다.** V2의 미탐을 보완하는 기능이 아니라, V2가 탐지한 거래가 고객의 평소와 어떻게 다른지 근거를 더하는 기능이다.

두 큐 모두 Redis List에 작업을 넣고 정렬 집합과 Hash로 임대와 상태를 관리한다. Redis Streams는 서버1과 서버2 사이의 원장 요청에만 쓴다.

|알고 싶은 것|문서|
|---|---|
|켜고 끄기, 설정, 결과 보기, 문제 해결|[실행 가이드](../../docs/fds-shadow-guide.md)|
|왜 이렇게 만들었는지, 이력 조회 기준, 장애별 동작, 남은 결정|[연결 설계](INTEGRATION_PLAN.md)|
|규칙과 입력 계약|[고객 로그 검사 모듈](../customer_log_engine/README.md)|
|시험 결과와 측정값|[results](results/README.md)|

## 실행

`ai-server`에서 `python start.py`를 실행하면 `FDS_SHADOW_ENABLED=true`일 때 함께 켜진다. 따로 켤 때는 `python -m hybrid_fds.shadow_worker`를 쓴다. 상태와 결과는 `python -m hybrid_fds.report`로 본다.

작업자는 Redis마다 하나만 일한다. 두 번째 작업자는 기다리다가 앞의 작업자가 사라지면 이어받는다. 강제 종료된 뒤에는 최대 16초쯤 걸린다.

검사 기록에는 서로 다른 두 가지가 들어 있다. **V2 등급**(`v2.riskLevel`)은 거래에 쓰인 모델의 판정이고, **고객 로그 검사 판단**(`customerFinding`)은 고객 이력에서 다른 점을 찾았는지다. V2가 LOW인데 신호 없음일 수도 있다. 엔진이 저장하는 `check.level`은 V2가 이상이면 항상 `CRITICAL`이므로 근거로 읽지 않는다.

FastAPI에는 고객 로그 검사를 넣지 않는다. 프로세스가 나뉘어 있어야 검사 장애가 V2 판정으로 번지지 않는다.

## 입력 계약(v1)

`ShadowQueue.submit(job_id, payload)`가 기준 구현이다. 서버1의 `ShadowJobs`는 같은 Lua를 쓰며, 두 문자열이 같은지 Java 시험이 확인한다.

|키|내용|
|---|---|
|`version`|정수 1|
|`jobId`|같은 요청의 FDS 작업 ID. 큐의 ID와 다르면 거부|
|`customerSince`|고객의 첫 계좌 개설 시각. 관측 시작을 이보다 앞으로 잡지 않는다|
|`request`|엔진의 `request` 계약|
|`history`, `jwt`|선택. 엔진 계약과 같다. 다른 원천은 출처가 확인되지 않아 `UNSUPPORTED_SOURCE`로 거부|

수취인·접속 주소는 가명 키(`cp_…`, `ip_…`)만 받는다. 이름, 실제 계좌번호, 토큰은 넣지 않는다. 엔진 계약은 [고객 로그 검사 모듈](../customer_log_engine/README.md)에 있다.

## 결과

`fds:shadow:v1:result:<작업 ID>`에 한 번만 저장한다. 식별자와 금액은 저장하지 않는다.

|`state`|뜻|
|---|---|
|`COMPLETED`|검사 완료. `data`, `customerFinding`, `v2`, `evidence`, `check`가 있다|
|`INVALID`|입력 또는 V2 결과가 계약과 다름. `reason`에 코드|
|`V2_UNAVAILABLE`|V2가 실패했거나 약 2분 안에 끝나지 않음|
|`ERROR`|검사 중 예외. 예외 종류만 기록|
|`ABANDONED`|작업자가 두 번 중단됨|

`data`는 `SUFFICIENT`·`INSUFFICIENT`(이력 부족)·`NOT_AVAILABLE`(미수집), `customerFinding`은 `SIGNAL`·`NO_SIGNAL`·`UNDETERMINED`다. 자료가 부족하면 정상이 아니라 `UNDETERMINED`다. `evidence.toThreshold`는 신호가 난 규칙의 관측값을 기준값으로 나눈 배수다. 확률이 아니다.

## 한도

대기·처리 합계 50건, 작업당 1 MiB, 작업 보관 600초, 결과 보관 86,400초, 임대 30초, 최대 2회 시도, 검사 시간 10초. 가득 차면 서버1이 자리가 날 때까지 최대 10분 기다린다. 누적 횟수는 `fds:shadow:v1:stats`에서 본다.

## 테스트

`ai-server`에서 실행한다.

```sh
python -B -m unittest discover -s customer_log_engine/tests -t .
python -B -m unittest hybrid_fds.tests.test_runtime hybrid_fds.tests.test_worker hybrid_fds.tests.test_decision hybrid_fds.tests.test_supervisor hybrid_fds.tests.test_history_limit hybrid_fds.tests.test_report
FDS_SHADOW_TEST_REDIS_EXE=<redis-server 경로> PYTHONPATH=tests python -B -m unittest hybrid_fds.tests.test_real_redis
FDS_SHADOW_TEST_REDIS_EXE=<redis-server 경로> python -B -m hybrid_fds.tests.service_check flow      # 전체 경로
FDS_SHADOW_TEST_REDIS_EXE=<redis-server 경로> python -B -m hybrid_fds.tests.service_check recovery  # 중복 방지와 재시작 복구
FDS_SHADOW_TEST_REDIS_EXE=<redis-server 경로> python -B -m hybrid_fds.tests.service_check failures  # 장애
FDS_SHADOW_TEST_REDIS_EXE=<redis-server 경로> python -B -m hybrid_fds.tests.service_check restarts  # 작업자와 Redis 재시작
FDS_SHADOW_TEST_REDIS_EXE=<redis-server 경로> FINK_TEST_OLD_JAR=<예전 서버1 JAR> python -B -m hybrid_fds.tests.service_load compare <새 폴더>  # 전후 비교
FDS_SHADOW_TEST_REDIS_EXE=<redis-server 경로> python -B -m hybrid_fds.tests.service_load polls <새 폴더>  # 확인 간격. backlog는 밀린 작업
```

`FDS_SHADOW_TEST_REDIS_EXE`가 붙은 명령은 임시 서버를 직접 띄우고 닫는다. `service_check`와 `service_load`는 두 Spring 서버의 `gradlew bootJar`가 먼저 필요하다. `service_load`는 다른 시험과 함께 돌리지 않는다.

서버1의 중복 방지 Lua는 `external-server`의 `ShadowRedisTest`가 실제 Redis에서 확인한다. 비어 있는 시험용 Redis를 켜고 `FDS_SHADOW_TEST_REDIS_URL=redis://127.0.0.1:<포트>`를 준다. **그 Redis의 내용을 지우므로 시험용만 쓴다.** 값이 없으면 건너뛴다.
