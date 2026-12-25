# 고객 로그 Shadow 검사

기존 FDS(V2)가 판정을 마친 이체를 고객 로그 검사 엔진으로 한 번 더 살펴보고 **기록만** 남기는 독립 프로세스다. 거래 승인·보류·알림에는 관여하지 않는다. 기본값은 꺼짐이며, 아직 작업을 넣어 주는 Java 쪽 코드가 없다. 따라서 지금 켜도 처리할 작업이 없다.

```text
Spring ── 작업 등록 ──> FDS Redis List(ai:jobs:fds:*) ──> job_worker ──> V2 결과   (기존 경로, 변경 없음)
   └─(미구현, 승인 필요)─> Shadow Redis List(fds:shadow:v1:*) ──> shadow_worker ──> Shadow 결과
                                                               └─ V2 결과는 읽기만 한다
```

두 큐 모두 Redis List에 작업을 넣고 정렬 집합과 Hash로 임대와 상태를 관리한다. Redis Streams는 서버1과 서버2 사이의 원장 요청에만 쓰며 이 경로와 관계없다.

**아직 없는 것**

- Spring이 Shadow 작업을 등록하는 코드
- 고객이 가진 모든 계좌의 완료 거래를 모아 전달하는 코드. 지금 FDS 요청에는 고객 전체 계좌의 이력이 없다

둘 다 팀원 담당 Java 코드라 승인을 받은 뒤 만든다. 수정할 파일과 시험은 [연결 계획](INTEGRATION_PLAN.md)에 있다.

**FastAPI에는 고객 로그 검사를 추가하지 않는다.** 같은 검사를 이 작업자가 이미 하므로 중복이고, 프로세스가 나뉘어 있어야 검사 장애가 V2 판정으로 번지지 않는다.

## 실행

`ai-server`에서 실행한다. `start.py`는 이 프로세스를 띄우지 않는다.

```sh
python -m hybrid_fds.shadow_worker
```

|환경변수|의미|
|---|---|
|`FDS_SHADOW_ENABLED`|`true`일 때만 동작한다. 없으면 꺼짐|
|`FDS_SHADOW_REDIS_URL`|Shadow 전용 Redis. 필수|
|`AI_JOBS_REDIS_URL`|기존 FDS Redis. V2 결과 읽기 전용으로 쓴다. 필수|

두 주소를 같게 둘 수도 있지만 권하지 않는다. FDS Redis는 `noeviction`이므로 Shadow 자료가 메모리를 채우면 FDS 등록까지 실패할 수 있다.

끄려면 Shadow 프로세스만 종료하면 된다. 남은 작업은 600초, 결과는 24시간 뒤 사라진다.

## 입력 계약(v1)

`ShadowQueue.submit(job_id, payload)`가 기준 구현이다.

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

대기·처리 합계 50건, 작업당 1 MiB, 작업 보관 600초, 결과 보관 86,400초, 임대 30초, 최대 2회 시도, 검사 시간 10초. 가득 차면 Shadow 작업만 버린다. 누적 횟수는 `fds:shadow:v1:stats`에서 본다.

## 테스트

```sh
python -B -m unittest discover -s customer_log_engine/tests -t .
python -B -m unittest hybrid_fds.tests.test_runtime hybrid_fds.tests.test_worker hybrid_fds.tests.test_decision
FDS_SHADOW_TEST_REDIS_EXE=<redis-server 경로> PYTHONPATH=tests python -B -m unittest hybrid_fds.tests.test_real_redis
```

마지막 명령은 임시 로컬 서버를 직접 띄우고 닫는다. 경로를 주지 않으면 건너뛴다.

## 연동 뒤에 해야 할 부하 검증

아직 실행하지 않았다. Java 연동 없이는 확인할 수 없다.

1. Shadow를 끈 상태와 켠 상태에서 같은 이체 부하를 준다. FDS 등록 실패율, 대기 시간, 이체 응답 95·99백분위를 비교한다.
2. Shadow Redis 중지, 응답 지연, 메모리 가득 참, Shadow 작업자 강제 종료를 각각 만든다. 이체 결과가 달라지지 않아야 한다.
3. 이력 2,000건 이상인 고객으로 조회 시간, 작업 크기, DB 연결 점유를 잰다.
4. 합격 기준과 시험 규모는 팀이 정한다.
