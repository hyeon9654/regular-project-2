# Python 작업 큐

외부 서버는 FDS 예측과 시황 이슈 묶기 요청을 전용 Redis에 등록합니다. `python start.py`를 실행하면 HTTP 서버와 `job_worker.py`가 별도 프로세스로 함께 켜집니다. 따로 관리하려면 `AI_WORKERS_AUTOSTART=false`로 두고 `job_worker.py`를 직접 실행합니다. 켜고 끄는 방법은 [FDS 실행 가이드](fds-shadow-guide.md)에 있습니다. 기존 헬스 체크와 시황 자료 조회·Gemini 호출에는 기존 HTTP 설정을 사용합니다.

| 기능 | 준비 List | 결과 Hash | 외부 서버 결과 처리 |
| --- | --- | --- | --- |
| FDS | `ai:jobs:fds:ready` | `ai:jobs:fds:job:<id>` | 동일한 거래 요청번호로 재조회할 때 결과를 확인합니다. 미평가 결과는 거래 보류로 처리합니다. |
| 시황 | `ai:jobs:market:ready` | `ai:jobs:market:job:active` | 외부 서버의 전용 스케줄러가 결과를 읽고 DB 트랜잭션이 커밋된 뒤 Hash를 제거합니다. |

FDS 워커 두 개와 시황 워커 한 개가 별도 실행 흐름에서 동작합니다. 시황은 Gemini 사용량을 고려해 한 건씩 처리합니다. 시황 등록 시 기존 `market.run.run_id` 시퀀스에서 ID를 가져옵니다. 회차와 이슈, 원문 연결을 한 트랜잭션으로 저장하며, 커밋과 Redis 확인 사이에 서버가 중단되어도 동일 ID로 재시도합니다. 배포 계정에는 기존 테이블 쓰기 권한과 시퀀스의 `nextval`을 호출할 권한이 필요합니다.

## 복구와 보관

- 등록과 가져오기, 처리 결과 기록을 각각 Lua 스크립트 한 번으로 수행합니다. 가져올 때 List에서 ID를 꺼내면서 Hash에 처리 상태와 소유 토큰을 쓰고, 만료 시각을 기능별 Sorted Set에 등록합니다.
- 워커가 30초 임대를 갱신하지 못하면 다른 워커가 같은 ID를 다시 처리할 수 있습니다. 이전 임대의 결과는 토큰과 만료 시각 검증에서 차단됩니다. 예외와 워커 중단을 포함해 최대 3회 실행하며, 소진되면 실패로 기록합니다.
- FDS는 같은 요청번호와 동일 입력을 중복 등록하지 않습니다. 완료 또는 실패 Hash는 24시간 보관합니다. 시황은 활성 Hash를 DB 반영 완료까지 보관합니다. 재처리 시 시황 자료 조회와 Gemini 호출은 반복될 수 있습니다.
- 워커 중단과 Redis 서버의 저장소 장애는 복구 범위가 다릅니다. 승인된 쓰기의 유실을 줄이려면 전용 Redis에 영속 볼륨, `appendonly yes`, `appendfsync always`, `maxmemory-policy noeviction`을 설정합니다. 이 구현은 Redis 인스턴스 전체나 디스크의 유실에 대한 복제를 구성하지 않습니다.

## 연결 설정

외부 서버의 `ai.jobs.redis.url`과 Python의 `AI_JOBS_REDIS_URL`을 같은 전용 Redis 인스턴스 및 DB에 연결합니다. 기존 원장용 `spring.data.redis.*` 연결과 독립적으로 설정하며, 두 프로세스의 URL과 자격 증명은 각각 주입할 수 있습니다. 원격 연결은 서버 인증서와 호스트를 검증하는 `rediss://`를 사용합니다. 루프백 개발 환경만 `redis://`를 허용합니다. 클라이언트 인증서와 명령별 ACL은 후속 단계에서 이 연결에 적용할 수 있습니다.

격리 환경에서는 별도 Redis를 루프백 포트에 연결하고 두 프로세스에 예를 들어 `AI_JOBS_REDIS_URL=redis://127.0.0.1:16379/0`을 설정합니다. Python은 `ai-server/requirements.txt`를 설치한 다음 `python ai-server/start.py`로 실행합니다. 작업자만 켤 때는 `python ai-server/job_worker.py`를 씁니다. 시황 워커가 사용하는 기존 토큰 및 자료 조회 API 설정도 테스트 환경 값을 사용합니다.

## 검증

- Python의 Lua 및 병렬 실행 테스트는 테스트 환경에 `fakeredis[lua]`를 설치한 후 저장소 루트에서 `python -m unittest discover -s ai-server -p test_job_worker.py -v`로 실행합니다.
- 외부 서버의 큐 등록, 결과 반영, 거래 보류 테스트는 `external-server`에서 `gradlew.bat test --tests "external.market.*" --tests external.transfer.FdsClientTest`로 실행합니다.
