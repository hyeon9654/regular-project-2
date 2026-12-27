# 다른 PC에서 마이너스통장 격리 환경 만들기

팀 DB와 기존 PostgreSQL(5432)은 쓰지 않는다. 이 문서의 도구는 `127.0.0.1`의 15432(여신)·15433(은행)만 다룬다.
비밀값은 `credit-extension/.local`에 Windows DPAPI로 묶여 남고 Git에는 올라가지 않는다. 그래서 다른 PC로 복사해도 쓸 수 없고 PC마다 새로 만든다.

## 1. 필요한 것

- PostgreSQL 17 또는 18, JDK 17, Docker Desktop, Node, Flutter
- `credit-extension/database/.venv`(requirements-tools-lock.txt), `credit-extension/credit-ai/.venv`(requirements-py312-ml.txt), `ai-server/.venv`

```powershell
$env:FINK_PG_BIN = "C:/Program Files/PostgreSQL/17/bin"
$env:JAVA_HOME = "JDK 17 폴더"
$env:FINK_CREDIT_RECOMMENDATION_CAP = "3000000"
$env:FINK_CREDIT_RECOMMENDATION_RATE = "0.06"
$env:CREDIT_FINK_WORKER_ENABLED = "true"
```

`external-server`, `internal-server`, `credit-extension/credit-api`에서 각각 `gradlew bootJar`로 빌드한다.

## 2. DB 준비 (처음 한 번)

`credit-extension/database`에서 `.venv`의 python으로 차례로 실행한다.

```text
python pg_runtime.py initialize
python pg_runtime.py start
python pg_runtime.py provision
python pg_runtime.py migrate          V001~V031
python local_bank.py certificates
python local_bank.py initialize       은행 DB1·DB2 (10~30분)
python local_bank.py keys
python local_bank.py redis
```

## 3. 시험 고객 만들기 (여신 API를 켜기 전)

```text
python analysis_customers.py create   A 안정, B 불안정, C 기간 부족
python analysis_customers.py flow     D 자동 납부, E 잔액 부족, F 종료, N 계약 없음
```

- 여신 API(18080)가 켜져 있으면 실행을 거절한다. 자동 처리기가 과거 날짜의 거래를 기한이 지난 거래로 보기 때문이다.
- 점수는 넣지 않는다. 신청·승인·인출·상환·이자·청구 이력만 기존 DB 함수로 만들고, 점수는 실제 분석이 계산한다.
- B·D·E는 **만든 날이 납부일**이다. 하루가 지나면 B는 연체 상태가 되어 점수가 나오지 않는다. 발표하는 날 다시 만든다. 매월 29일 이후에는 만들 수 없다.
- 로그인용 기기 번호와 비밀번호는 `.local/analysis-customers.json`, `.local/flow-customers.json`에 있다. 고객 앱은 브라우저 저장소의 `flutter.deviceUuid`를 그 기기 번호로, `flutter.joined`를 `true`로 바꾸고 새로 고치면 로그인 화면이 나온다.

## 4. 서버 켜기 (창을 하나씩)

```text
python local_bank.py server2          https 18444
python local_bank.py server1          http 8080, 내부 https 18443
python local_bank.py ai               이체에 필요한 FDS 작업
python analysis_demo.py ai            위험 분석 18000
python pg_runtime.py bridge           여신 API https 18080
```

고객 앱(4000)과 직원 웹(5173)은 다음과 같이 켠다.

```text
flutter run -d web-server --release --web-hostname=127.0.0.1 --dart-define=IS_EXAMPLE=false --dart-define=SERVER_READS=true --dart-define=SERVER_TRANSFERS=true
VITE_SERVER_LOGIN=true 로 npm run dev -- --host 127.0.0.1
```

- 문자는 기본으로 꺼져 있다. `FINK_LOCAL_SMS_ENABLED`와 `FINK_CREDIT_SMS_ENABLED`를 `true`로 켜면 약정 인증과 직원 로그인에 문자가 필요하므로 발송 전에 팀과 상의한다.
- 직원 PC 인증서 검사는 기본으로 켜져 있다. 로컬 확인에서만 `FINK_LOCAL_PC_CHECK=false`로 끌 수 있다.

## 5. 맞는지 확인

```text
python analysis_customers.py copies   DB1 사본이 실제 조회로 채워지는지, 두 번 불러도 중복이 없는지
python analysis_customers.py check    DB1·DB2·여신 원장 대조
```

## 자주 막히는 곳

- "거래 요청 저장소의 준비 상태를 확인하세요"(TRANSFER_STORE_NOT_READY): `fink.transfer.write.enabled`가 꺼져 있을 때 나온다. 켜려면 TLS와 비밀번호가 있는 원장 Redis가 필요하다. `local_bank.py redis`와 `server1`이 둘 다 준비한다.
- 이체가 "거래 사전 검사가 끝나지 않아 보류"(FDS_PENDING)로 남음: `local_bank.py ai`가 꺼져 있다.
- 여신 DB만 새로 만들었을 때: `local_bank.py keys`를 다시 실행한다.
