# FDS와 고객 로그 검사 실행 가이드

이체를 요청하면 V2 모델이 거래를 판정한다. **V2가 이상(LOW, HIGH)으로 본 거래만** 고객 로그 검사(Shadow)가 고객의 과거 거래와 비교해 근거를 기록한다. **Shadow는 기본으로 꺼져 있고, 켜도 승인·보류·거절은 바뀌지 않는다.**

## 1. 빠른 시작

이미 개발 환경이 있다면 할 일은 세 가지다. 새로 설치할 것은 없다.

1. `ai-server/.env`에 두 줄을 넣는다. 파일이 없으면 `.env.example`을 복사한다.

   ```properties
   AI_JOBS_REDIS_URL=redis://localhost:6379/0
   FDS_SHADOW_ENABLED=true
   ```

2. AI 서버를 켠다. FastAPI, FDS 작업자, Shadow 작업자가 함께 켜진다.

   ```powershell
   cd ai-server
   .\.venv\Scripts\python.exe start.py
   ```

3. 서버1을 같은 값으로 켠다.

   ```powershell
   cd external-server
   $env:AI_JOBS_REDIS_URL="redis://localhost:6379/0"
   $env:FDS_SHADOW_ENABLED="true"
   .\gradlew.bat bootRun
   ```

확인 명령은 다음과 같다. Redis를 읽기만 한다.

```powershell
cd ai-server
.\.venv\Scripts\python.exe -m hybrid_fds.report
```

`Redis 연결: 정상`, `FDS Worker: 실행 중`, `Shadow Worker: 실행 중`이 나오면 준비된 것이다.

## 2. 서버와 순서

|순서|서버|역할|실행 명령|포트|
|---:|---|---|---|---:|
|1|PostgreSQL|DB1(서비스), DB2(원장)|각자 설치한 방식|5432|
|2|Redis|FDS 작업, Shadow 작업, 원장 요청|각자 설치한 방식|6379|
|3|서버2 `internal-server`|원장|`.\gradlew.bat bootRun`|8081|
|4|서버3 `ai-server`|V2, 고객 로그 검사, FastAPI|`python start.py`|8000|
|5|서버1 `external-server`|이체 요청을 받는 곳|`.\gradlew.bat bootRun`|8080|

순서가 어긋나도 된다. 작업자는 Redis가 켜질 때까지 기다린다. macOS와 Linux에서는 `./gradlew bootRun`을 쓴다.

**조건**

- JDK 17, Python 3.12, PostgreSQL 17.
- **Redis 6.2 이상.** 서버2가 `XPENDING`의 `IDLE` 옵션을 쓴다. FDS와 Shadow만 쓸 때는 5.0에서도 동작했다.
- 서버1과 서버2의 설정 파일은 각 `application.properties.example`을 복사해 만든다. 채울 값은 [루트 README](../README.md)의 실행 방법에 있다.

### `start.py`가 하는 일

|상황|동작|
|---|---|
|`AI_JOBS_REDIS_URL`이 있음|FastAPI와 `job_worker.py`를 함께 켠다|
|`FDS_SHADOW_ENABLED=true`도 있음|Shadow 작업자까지 켠다|
|`AI_JOBS_REDIS_URL`이 비어 있음|FastAPI만 켠다|
|`AI_WORKERS_AUTOSTART=false`|예전처럼 FastAPI만 켠다|
|작업자가 비정상 종료|2, 4, 8, 16, 30초 뒤 다시 켠다. 10분 안에 여섯 번 실패하면 그 작업자만 멈춘다|
|`job_worker.py`가 이미 따로 실행 중|기다렸다가, 그것이 끝나면 이어받는다. 두 번 켜도 된다|
|Ctrl+C 또는 서비스 종료 신호|FastAPI와 작업자를 모두 종료한다|

`uvicorn start:app --reload`나 `--workers`로 켜면 작업자는 켜지지 않는다. 이때는 터미널을 나눠 직접 켠다.

```powershell
python job_worker.py
python -m hybrid_fds.shadow_worker
```

## 3. 설정

|환경변수|서버1|AI 서버|뜻|
|---|:---:|:---:|---|
|`AI_JOBS_REDIS_URL`|○|○|FDS 작업 Redis. 기존 설정이며 **두 서버가 같은 값**|
|`FDS_SHADOW_ENABLED`|○|○|`true`일 때만 Shadow를 켠다. 기본 꺼짐|
|`FDS_SHADOW_REDIS_URL`|○|○|비워 두면 위 Redis를 함께 쓴다. 나눌 때만 적고 **두 서버가 같은 값**|
|`FDS_SHADOW_RESULT_SECONDS`||○|결과 보관 시간. 60~86400초, 기본 86400|
|`AI_WORKERS_AUTOSTART`||○|작업자 자동 실행. 기본 `true`|
|`AI_HOST`, `AI_PORT`||○|FastAPI 주소. 기본 `127.0.0.1`, `8000`|

|서버|적는 곳|예시 파일|
|---|---|---|
|AI 서버|`ai-server/.env`|`ai-server/.env.example`|
|서버1 (로컬)|환경변수 또는 `external-server/src/main/resources/application.properties`|같은 폴더의 `application.properties.example`|
|서버1 (배포)|`/etc/fink/server1.env`|`deploy/server1.env.example`, `deploy/external-server.properties`|

예전에 만든 `application.properties`에 Shadow 항목이 없어도 환경변수만으로 켜진다. 설정 파일에 적으려면 다음을 쓴다.

```properties
ai.jobs.redis.url=${AI_JOBS_REDIS_URL:}
fink.fds.shadow.enabled=${FDS_SHADOW_ENABLED:false}
fink.fds.shadow.redis.url=${FDS_SHADOW_REDIS_URL:}
```

서버1에는 기본값으로 충분한 세부 설정이 있다. 바꿀 때만 적는다.

|설정|기본|뜻|
|---|---:|---|
|`fink.fds.shadow.poll-ms`|500|V2 결과를 확인하는 간격(밀리초)|
|`fink.fds.shadow.retry-seconds`|5,30,120|실패한 뒤 다시 시도할 간격(초). 세 개까지|
|`fink.fds.shadow.max-watched`|10000|V2 결과를 기다리는 거래의 최대 수|

비밀번호가 든 주소는 `.env`나 환경변수에만 적고 저장소에 올리지 않는다.

**한쪽만 켜면** 검사하지 않을 뿐 이체는 정상이다. 서버1만 켜면 작업자가 없는 것을 보고 아무것도 등록하지 않는다. AI 서버만 켜면 작업자가 빈 큐를 기다린다.

### 환경별 Redis 연결

서버1과 AI 서버는 두 종류의 주소만 받는다. 같은 컴퓨터의 `redis://localhost`(또는 `127.0.0.1`)와, 인증서를 확인하는 `rediss://`다.

|환경|주소|
|---|---|
|로컬|`redis://localhost:6379/0`. 비밀번호가 있으면 `redis://:비밀번호@localhost:6379/0`|
|Docker의 Redis를 내 컴퓨터에서 사용|`redis://localhost:6379/0`. 컨테이너 포트를 `127.0.0.1:6379`로 연결해 둔다|
|서버1이나 AI 서버도 컨테이너로 실행|`redis://redis:6379`처럼 서비스 이름을 쓴 평문 주소는 **거부된다**. 인증서를 설정한 `rediss://`를 쓴다|
|서버 배포|`rediss://:비밀번호@Redis주소:포트/0`|

이 저장소에는 Dockerfile과 compose 파일이 없다. Docker와 AWS에서의 연결은 이번에 시험하지 않았다.

### Redis를 나눌 것인가

- **개발과 시연:** 기존 Redis를 함께 쓴다. 키는 FDS가 `ai:jobs:fds:*`, Shadow가 `fds:shadow:v1:*`로 나뉜다.
- **운영:** 따로 두는 것을 권한다. 두 서버의 `FDS_SHADOW_REDIS_URL`에 같은 주소를 적으면 된다.

함께 쓸 때는 다음 한도로 FDS를 보호한다.

|항목|한도|
|---|---|
|대기와 처리 중인 작업|50건, 작업당 1 MiB|
|작업 보관|10분. 검사가 끝나면 바로 삭제|
|결과 보관|24시간, 1건 약 1.3 KB|
|Redis 메모리|`maxmemory`를 설정했다면 70%부터 Shadow 등록만 중단|

## 4. 이체를 시험하기

실제 이체에는 기존 팀 설정이 더 필요하다. 모두 기본값이 꺼짐이고 이번 작업에서 바꾸지 않았다.

|필요한 것|설정|
|---|---|
|DB2 표|`internal-server/src/main/resources/db/init.sql`, `ledger-transfer-write.sql`|
|DB1 표|`external-server/src/main/resources/db/init2.sql`, `transfer-write.sql`|
|서버1 이체|`fink.transfer.write.enabled`, `fink.transfer.write.prerequisites-verified`|
|서버1과 서버2 연결|두 서버의 `fink.ledger.transfer-mtls.enabled`, 인증서 묶음, `FINK_LEDGER_PAYLOAD_KEY`|
|서버2 원장|`fink.ledger.store.enabled`, `fink.ledger.write.enabled`, `fink.ledger.account-auth.enabled`|
|원장 Redis|서버1은 **비밀번호와 TLS가 있는 연결**만 받는다(`spring.data.redis.ssl.*`)|
|V2가 정상으로 본 이체를 완료|`fink.fds.demo-policy.enabled`. 기본값 `false`이면 보류로 남는다|

`init.sql`은 표를 새로 만드는 파일이다. 이미 쓰는 DB에 다시 실행하지 않는다.

1. 앱에서 이체한다. API로는 로그인 토큰과 함께 `POST /api/customer/transfers/preflight`를 보낸다.

   ```json
   {"requestNo": "TEST-001", "accountId": 1, "requestType": "이체", "amount": 1000000, "toAccountNo": "받는 계좌번호"}
   ```

   V2가 정상으로 본 거래에는 검사 결과가 없다. 시험 자료에서는 평소 1만 원대로 이체하던 가상 고객의 100만 원 이체가 LOW로 나왔다. 고객의 이력에 따라 등급은 달라진다.

2. 처음 응답은 `FDS_PENDING`이다. V2 검사가 등록됐다는 뜻이다.
3. 같은 `requestNo`로 `POST /api/customer/transfers`를 보낸다. 본문에 `accountPassword`를 더한다. 결과는 완료나 보류다.
4. Shadow 결과를 본다. 3번을 하지 않아도 이상 거래라면 몇 초 안에 남는다.

   ```powershell
   python -m hybrid_fds.report --request TEST-001
   python -m hybrid_fds.report --recent 10
   ```

   ```text
   누적: 검사 완료 7, accepted 9
   보관 중인 결과 7건: 검사 완료 7
     고객 로그 검사 판단: 신호 없음 1, 신호 있음 2, 판단 보류 4
     고객 이력: 이력 부족 4, 이력 충분 3
   b42cba2f-…  V2 등급 LOW | 고객 로그 검사 신호 있음 | 이력 충분 | 규칙 TX01, TX06 | 3.0 ms
   ```

`V2 등급`은 거래 판정에 쓰인 모델의 결과다. `고객 로그 검사`는 그 거래가 고객의 평소와 다른지 따로 본 결과이며 V2 등급을 바꾸지 않는다.

|고객 로그 검사|뜻|
|---|---|
|신호 있음|고객의 평소 거래와 다른 점을 찾았다. 이상거래라는 뜻은 아니다|
|신호 없음|이력이 충분하고 다른 점이 없었다|
|판단 보류|이력이 부족해 판단하지 않았다. **정상이라는 뜻이 아니다**|

### 설정 없이 전체 경로 확인하기

임시 PostgreSQL과 Redis를 만들어 서버 세 개를 실제로 켜고, 가상 고객으로 이체한 뒤 모두 지운다. 기존 DB와 Redis는 건드리지 않는다. 지금은 Windows에서만 확인했고, PostgreSQL 17이 `C:\Program Files\PostgreSQL\17`에 있어야 한다.

```powershell
cd internal-server; .\gradlew.bat bootJar; cd ..\external-server; .\gradlew.bat bootJar; cd ..\ai-server
$env:FDS_SHADOW_TEST_REDIS_EXE="redis-server.exe의 경로"
python -B -m hybrid_fds.tests.service_check flow
python -B -m hybrid_fds.tests.service_check recovery
python -B -m hybrid_fds.tests.service_check failures
python -B -m hybrid_fds.tests.service_check restarts
```

명령 하나에 2~3분쯤 걸린다. 터미널을 나눠 동시에 실행해도 된다.

### FDS만 실행하기

서버1과 서버2 없이 V2만 보려면 `start.py`를 켜고 `http://127.0.0.1:8000/docs`에서 `/predict`를 쓴다. 이 경로는 모델 결과만 돌려주며, 고객 이력을 읽는 Shadow 검사는 하지 않는다.

## 5. 끄기와 되돌리기

- **Shadow만 끄기:** 두 서버의 `FDS_SHADOW_ENABLED`를 `false`로 바꾸고 다시 켠다. 남은 작업은 10분, 결과는 24시간 뒤 사라진다.
- **AI 서버 종료:** `start.py` 창에서 Ctrl+C.
- **예전 방식으로:** `AI_WORKERS_AUTOSTART=false`로 두고 `job_worker.py`를 따로 켠다.
- DB를 바꾸지 않았으므로 DB를 되돌릴 일은 없다.

## 6. 문제가 생겼을 때

|증상|확인할 것|
|---|---|
|`FDS_UNAVAILABLE`|`report`로 Redis 연결과 FDS Worker를 확인한다. 두 서버의 `AI_JOBS_REDIS_URL`이 같은지 본다|
|`FDS_PENDING`이 계속됨|FDS Worker가 꺼져 있다. `start.py` 로그에서 `job_worker`를 찾는다|
|Shadow Worker `신호 없음`|AI 서버의 `FDS_SHADOW_ENABLED`를 확인하고 다시 켠다|
|검사 결과가 없음|V2가 정상으로 본 거래는 검사하지 않는다. 이상이었다면 아래 `skipped` 이유를 본다|
|작업이 하나도 쌓이지 않음|서버1 로그에서 `FDS shadow`를 찾는다. 켜졌다면 `FDS shadow registration is on`이 있다|
|`skipped reason=NO_WORKER`|Shadow 작업자가 없거나 두 서버의 Redis 주소가 다르다|
|`skipped reason=REDIS_QUEUE_FULL`|검사가 밀려 자리를 기다리는 중이다. 이체에는 영향이 없다|
|`skipped reason=GAVE_UP`|네 번 실패했거나 10분이 지나 그 거래의 검사를 포기했다. 앞에 나온 이유를 고친다|
|`skipped reason=DUPLICATE`|이미 검사한 이체다. 서버1을 다시 켠 직후에는 정상이다|
|`skipped reason=NOT_THIS_DATABASE`|다른 환경의 작업이 같은 Redis에 있다. 환경마다 Redis나 DB 번호를 나눈다|
|`skipped reason=REDIS_MEMORY`|Redis 메모리가 70%를 넘었다|
|`stays off`|설정이 틀렸거나 실패가 반복됐다. 바로 위 로그를 보고 고친 뒤 `start.py`를 다시 켠다|

**`start.py`를 작업 관리자에서 강제로 끝냈다면** Shadow 작업자는 스스로 끝나지만 `job_worker.py`는 남아서 계속 일한다. 새 `start.py`는 그것이 끝나기를 기다린다. 코드를 고친 뒤라면 남은 `python job_worker.py`를 직접 끝낸다. 배포 서버에서 systemd를 쓴다면 서비스의 프로세스를 함께 종료하는 기본값(`KillMode=control-group`)을 바꾸지 않는다.
