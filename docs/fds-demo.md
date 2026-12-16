# FINK 1차 발표용 FDS

## 적용 모델과 비교

임시 버전은 `demo-v2-tuned_6`이다. 동일한 Validation 45,000건(정상 44,550건과 이상 450건)에서 각각 이상 409건을 탐지한 지점을 비교했다.

| 후보 | 임계값 | AP | TP | FP | FN | TN | Recall | FPR | 이체 미탐 | 출금 미탐 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| LightGBM V2 tuned_6 | 0.6927625927972455 | 0.291513 | 409 | 1,260 | 41 | 43,290 | 90.89% | 2.83% | 16 | 25 |
| V3 REC-05_combined | 0.5747683453628444 | 0.271525 | 409 | 1,214 | 41 | 43,336 | 90.89% | 2.73% | 23 | 18 |

V3는 전체 오경보가 46건 적고 기존 추론 벤치마크 P95도 6.44ms로 V2의 8.64ms보다 낮다. 발표용으로는 이체 미탐이 적고 저장된 V2 피처를 DB1 거래요청 이력과 기존 연구 코드로 재현할 수 있는 V2를 선택했다. 위 숫자는 연구 폴더의 V2 `matched_recall.csv`, V3 `model_comparison.csv`, 공통 평가의 `ml_final_candidate_report.md` 기준이다. V2 모델 파일은 50,573바이트다.

검증 범위는 Validation 재채점과 격리 거래 테스트다. 같은 V2 임계값으로 별도 합성 환경 NOVEL-613을 평가한 연구에서는 이상 519건 중 22건을 탐지했다. 독립 Test 평가, 실제 금융 환경 검증, 입력 분포 변화에 대한 임계값 재검증과 출금·이체별 비용 평가는 후속 연구에 남아 있다. `riskScore`는 모델의 예측 점수다.

## 서버와 DB 계약

| 구성 | 역할 |
| --- | --- |
| external-server | 고객 요청과 계좌 소유권 검증, DB1 접수, Redis 판정 확인, 원장 전송 권한 확보, 사건·알림 저장 |
| ai-server | FastAPI와 Redis 워커가 각각 시작 시 모델 한 번 로드, DB1 이력 읽기, 연구 전처리 및 추론 |
| internal-server | DB2 원장 반영, 기존 잔액·동결 검사, 원장 거래 멱등 처리 |
| DB1 8번 `transfer` | `request_id`, `request_no`, `account_id`, `amount`, `request_type`, `to_account_no`, `created_at`, `processed_at`, `status`로 거래요청과 이력 조회 |
| DB1 10번 `incident` | 이상 요청과 사건을 `request_id`로 연결하고 `detection_rule`에 모델 버전 저장 |

Spring은 DB1 접수를 먼저 커밋하고 기존 Redis 큐로 추론을 제출한다. 동일 요청번호와 동일 내용으로 다시 요청하면 기존 판정을 조회한다. 진행 중에는 HTTP 503 `FDS_PENDING`, 평가 실패나 해석할 수 없는 응답에는 HTTP 503 `FDS_UNAVAILABLE`을 반환한다. 정상 판정은 기존 전송 권한 확보와 원장 승인 절차를 거쳐 HTTP 200을 반환한다. 이상 판정은 DB1에서 거래 거절, 사건, 탐지 진행 기록, 고객 알림을 한 트랜잭션에 저장하고 HTTP 409 `FDS_DETECTED`를 반환한다. 원장 반영 이전에 거절되므로 해당 건의 `involvement`에 연결할 원장 엔트리는 없다.

Redis의 기존 정책에 따라 워커는 실패한 작업을 최대 세 번 시도하고, 완료 또는 최종 실패 상태를 24시간 보관한다. 추론 점수·임계값은 이 작업 결과에 남으며 DB1 사건에는 적용 버전이 기록된다.

고객은 기존 `GET /api/customer/incidents`, `GET /api/customer/notifications`로 결과를 조회한다. 자동 계좌 동결, 관리자 화면, 소명·동결 해제는 이번 발표 경로에 연결하지 않았다. 모바일에는 기존 알림 조회 API와 거래 상태 재조회 경로가 있다. 이번 검증 범위는 백엔드 API까지다. 단일 탐지 임계값만 검증되어 사건 저장에는 기존 기본 등급인 `저위험`을 사용한다.

공유 환경의 Spring 구성은 원장 조회만 등록한다. 거래 쓰기에는 현재 격리 테스트 실행기의 `transfer_intent` 계약이 사용된다. 공유 환경을 연결하려면 팀이 해당 계약과 권한을 승인하고 운영 환경에 맞는 거래 실행 Bean을 등록해야 한다. 기존 DB 초기화·변경 없이 검증을 마쳤으며, 테스트용 테이블은 일회용 클러스터에서 생성된다.

## 피처와 전처리

모델 입력 순서는 다음과 같다.

```text
amount
request_type
night_flag
avg_amount_3m
count_3m
completed_count_3m
same_hour_count_3m
recent_count_1h
amount_ratio_3m
same_recipient_count_7d
same_recipient_amount_7d
is_new_recipient
last_deposit_amount
deposit_to_transfer_time
deposit_to_transfer_ratio
rejected_count_1h
unique_recipients_12h
time_since_last_transaction
transaction_count_10m
transaction_count_24h
```

금액은 원 단위 정수, 거래 유형은 `입금` → `출금` → `이체` 순서의 pandas 범주형이다. 파생변수는 연구의 `rebuild_legacy`와 `compute_features`를 재사용한다. 정의상 이력이 없어 계산할 수 없는 값은 학습과 동일하게 NaN으로 전달하며, 건수·합계 등 연구에서 0으로 정의한 경우에는 같은 계산을 적용한다. 거래요청 자체를 조회할 수 없거나 입력 스키마가 다르면 추론이 실패한다.

DB1에서는 접수 시각보다 앞선 동일 계좌 요청의 최근 3개월과 그 이전 마지막 요청을 조회한다. 완료·거절 이력은 처리 시각 역시 접수 시각보다 이른 건만 파생변수에 반영한다. 모델은 DB1의 시간대 정보 없는 `timestamp`를 학습과 같은 서울 현지 시각으로 해석한다. 공유 DB를 연결할 때 거래 기록을 쓰는 세션의 시간대와 과거 이력의 시각 기준을 먼저 확인한다. 감사에서 지적한 실제 커밋 가시 시각과 저장된 `processed_at` 사이의 차이까지 재현하려면 별도의 이력 계약이 필요하다.

## 파일 배치와 실행

V2 시연용 모델과 설정은 Git에 포함되어 있다. `ai-server/fds-demo.model.json`이 가리키는 `ai-server/models/FINK_FDS_V2` 아래에 다음 두 파일이 있으면 별도로 다운로드할 필요가 없다. 로컬 사본이 있다면 아래 SHA-256 값과 비교한다.

| 파일 | SHA-256 |
| --- | --- |
| `models/tuned_6.txt` | `36610afbf69029bb8cf126d0df3fe70add65dd7625182893f719745ca7490cd1` |
| `config/model_config.json` | `f61ec92c67ef278fd5056f27f6c41e2aa47ee7d7873505466b0369fcefee1908` |

저장소 루트의 PowerShell에서 격리 시연을 실행한다. PostgreSQL과 Redis 실행 파일 경로는 테스트 PC의 설치 경로를 지정한다. 실행기가 새 PostgreSQL 클러스터, 원장 서버, 외부 서버, 전용 Redis, AI 워커를 시작하고 종료한다. FastAPI 요청은 동일 앱의 테스트 클라이언트로 확인한다.

```powershell
.\ai-server\.venv\Scripts\python.exe -m pip install -r ai-server/requirements.txt
$env:PG_BIN = 'C:/Program Files/PostgreSQL/17/bin'
$env:FINK_TEST_REDIS_SERVER = (Resolve-Path 'ai-server/models/local-tools/redis-test/redis-server.exe').Path
$env:FDS_MODEL_MANIFEST = (Resolve-Path 'ai-server/fds-demo.model.json').Path
.\ai-server\.venv\Scripts\python.exe -X utf8 internal-server/src/test/ledger-local/run.py --fds
```

위 Redis는 이번 Windows 격리 테스트에서 사용한 로컬 경로다. 별도 테스트 PC에서는 설치한 Redis 실행 파일의 절대 경로를 지정한다.

독립 AI 서버를 띄우는 경우 DB1 읽기 전용 계정의 `FDS_DB_DSN`과 기존 `AI_JOBS_REDIS_URL`을 먼저 프로세스 환경에 주입한다. DB1 계정에는 연결·스키마 접근과 위 `transfer` 컬럼에 대한 SELECT 권한을 부여한다. 원격 DB 연결에는 `sslmode=verify-full`을 사용한다. 각 AI 명령은 별도 터미널에서 실행한다. FDS 상태 조회는 모델과 설정의 로딩 상태를 나타내며, DB 조회 성공 여부는 추론 요청에서 확인한다.

```powershell
$env:FDS_ENABLED = 'true'
$env:FDS_MODEL_MANIFEST = (Resolve-Path 'ai-server/fds-demo.model.json').Path
.\ai-server\.venv\Scripts\python.exe ai-server/start.py
# 동일 환경을 설정한 별도 터미널
.\ai-server\.venv\Scripts\python.exe ai-server/job_worker.py
```

## 발표 순서와 API 예시

저장된 Validation 45,000건을 다시 채점해 TP 409, FP 1,260, FN 41, TN 43,290을 재현했다. 별도로 Validation 표본 50건의 피처를 원본 요청 이력에서 접수 시점 기준으로 다시 계산했고, 저장 피처를 사용한 점수와 최대 절대 오차는 0이었다.

격리 FDS 통합 검사 79개를 통과했다. 정상 출금은 점수 `0.025586875039`로 원장 잔액이 500원에서 498원으로 한 번만 줄었다. 이상 출금의 점수는 임계값과 같은 `0.6927625927972455`였다. 잔액 2,000,000원이 있는 계좌의 원장에 출금이 전달되지 않았고, 고객 사건 및 알림 API에 각 한 건이 나타났다. 워커 미실행, 모델 미설정·파일 누락, 입력 누락·오류, DB 이력 조회 타임아웃, Redis 연결 단절과 중복 요청도 확인했다.

Windows 한글 경로에서는 LightGBM이 파일명을 직접 열지 못해 Python에서 UTF-8 텍스트를 읽어 모델을 로드하도록 수정했다. 격리 원장 검증은 DB1 사본과 DB2 계좌의 생성 시각까지 비교한다. 시연 계좌도 기존 복사 함수를 사용해 두 값을 일치시켰다.

1. `--fds`를 실행하고 워커 미실행 상태에서 최초 요청에 `FDS_PENDING`이 나오는 것을 보여준다.
2. 개발 계좌 출금 2원의 정상 점수를 확인한 후 같은 요청을 다시 보내, 원장 반영과 반복 요청의 동일 결과를 확인한다.
3. 별도 개발 계좌 출금 1,000,000원의 이상 점수와 임계값을 확인하고, 원장 미반영, 사건·알림 각 1건, 재요청 시 중복 생성 방지를 확인한다.
4. 모델 파일 누락, DB 이력 조회 타임아웃, 잘못된 입력을 각각 시연한다.

AI 경로 `POST /predict`는 이미 접수된 요청번호와 금액을 받는다. 다음 예시는 격리 테스트의 정상 요청이다. `inferenceTimeMs`에는 DB 조회부터 점수 산출까지의 시간이 포함된다.

```json
{"requestNo":"RQ-FDS-NORMAL","amount":"2"}
```

```json
{
  "requestNo": "RQ-FDS-NORMAL",
  "status": "evaluated",
  "isAnomaly": false,
  "riskScore": 0.02558687503918085,
  "threshold": 0.6927625927972455,
  "modelName": "lightgbm",
  "modelVersion": "demo-v2-tuned_6",
  "inferenceTimeMs": 30.0
}
```

`inferenceTimeMs`는 예시 값이다. 금액 누락이나 0 이하 금액은 HTTP 422, 모델 미준비나 해당 요청의 이력 조회 실패는 HTTP 503이다. 고객 거래는 `POST /api/customer/transfers`에 아래 본문을 보낸다.

```json
{"requestNo":"RQ-FDS-NORMAL","accountId":501,"requestType":"출금","amount":2}
```

## 모델 교체

같은 전처리 계약을 따르는 LightGBM은 새 아티팩트 디렉터리에 모델과 연구 설정을 배치하고 매니페스트의 후보, 임계값 키, 버전을 변경한다. 스키마 및 범주가 모델과 일치하는지 확인한 후 FastAPI와 워커를 함께 재시작한다. 처리 중인 큐는 기존 버전으로 마무리하고 새 요청에서 교체 버전을 확인한다. 다른 모델 계열이나 신규 피처를 사용하면 AI 서버에 해당 추론·피처 구현을 추가하고 Spring에 반환하는 JSON 계약을 유지한다.
