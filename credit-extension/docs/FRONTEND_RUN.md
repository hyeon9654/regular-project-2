# PHASE 08 로컬 화면 구현 체크포인트

## FINAL RUNTIME — 현재 실제 실행 환경 (이 항목이 아래 조건부 안내보다 우선)

2026-12-27 사용자 추가 승인으로 별도 로컬 은행 환경을 실제 구성했다. 기존5432의 postgres/study_indexer는 변경하지 않았다. 신규 환경은 `.local/bank-runtime/pg18`·127.0.0.1:15433·DB1 fink_service·DB2 fink_bank_isolated_34e62152efa6423db8ddc330bcd1ba28이다. 팀 원본 초기화 SQL의 합성 seed를 사용했으며 운영/배포 회원이 복사된 것이 아니다. 은행 DB3는 현재 실행 중인 Spring/금융 분석 AI에 직접 필요한 연결이 없어 생성하지 않았다.

| 서비스 | 실제 주소 / 상태 |
|---|---|
| 새 은행 PostgreSQL | 127.0.0.1:15433, 전용 데이터 디렉터리/표식/앱 역할 |
| 기존 여신 PostgreSQL | 127.0.0.1:15432/fink_credit_dev, V028·기존 데이터 유지 |
| Memurai 로컬 Redis | 127.0.0.1:16379, 별도 AOF·ACL·DPAPI 암호, PING 및 무인증 거부 확인 |
| 기존 은행2 | https://127.0.0.1:18444, 실제 mTLS 상태 조회200, 잘못된 서비스CN403·인증서없음 TLS 거부 |
| 기존 은행1 | 브라우저 http://127.0.0.1:8080 및 내부 https://127.0.0.1:18443, CSRF200·미인증/HTTP 내부401 |
| Credit API | https://127.0.0.1:18080, fink-bridge/mTLS·Worker false |
| 금융 FastAPI | http://127.0.0.1:18000/health/ready 실제200 |
| 기존 고객 Flutter | **http://127.0.0.1:4000**, 실제 회원가입/기존 회원 진입 화면 |
| 기존 직원 React | **http://127.0.0.1:5173/login**, 기존 로그인·CSRF 연결 |

현재 모든 위 서버는 백그라운드에서 유지 중이므로 중복 실행하지 않는다. 자신의 기본 브라우저에서 열기:

```cmd
start "" "http://127.0.0.1:4000"
start "" "http://127.0.0.1:5173/login"
```

`.local/bank1.local.properties`, `bank2.local.properties`는 실제15433/16379·개발 mTLS bundle·전용 역할을 지정한다. 암호/JWT/연락처 HMAC/지급 승인/인증 위임/은행 결과 키는 `.local/bank-runtime-auth.dpapi`와 은행/여신 보호 키 테이블에 목적별로 분리했다. 앱에 관리자 암호를 전달하지 않는다. 운영 키/인증서를 복사하지 않았다. SMS는 **sms.enabled=false**와 credit.platform.sms-enabled=false로 송신 객체 생성/발송 전부터 차단한다. 기본 운영 SmsSender 동작은 true로 유지되며 이 로컬 환경에서만 거절한다. OTP를 성공 처리하거나 인증을 우회하는 설정이 아니다.

새 은행 DB2는 member10000/profile12000/account10000/ledger439067/restriction10000, DB1은 account10000/ledger429067/transfer359600/employee14/credential2/device2다. DB1 사본은 원본 초기화 SQL대로 완료 요청의 분개만 포함하므로 초기 예치금10000행이 제외된다. 별도 DPAPI 백업·실제 임시 DB 복원 검증 후 새 DB2에만 원본 guard가 있는 credit-funding.sql/ledger-transfer-write.sql, 새 DB1에만 transfer-write.sql을 적용했다. 기존 계좌 ACTIVE backfill0·새 계좌 개설 트리거·직접 승인 INSERT/키 SELECT 차단을 유지한다. 초기화/키 provisioning을 다시 실행하지 않는다.

아래 재시작 명령은 **현재 실행한 서버를 정상 종료한 뒤** 사용한다. 새 은행 PostgreSQL:

```cmd
cd /d C:\Users\pjoo6\regular-project-2
"C:\Program Files\PostgreSQL\18\bin\pg_ctl.exe" -D "C:\Users\pjoo6\regular-project-2\credit-extension\.local\bank-runtime\pg18" -l "C:\Users\pjoo6\regular-project-2\credit-extension\.local\bank-runtime\postgres.log" -w start
credit-extension\.local\tools\memurai-4.1.7\tools\memurai.exe credit-extension\.local\bank-redis\memurai.conf
```

Redis는 공식 MemuraiDeveloper NuGet의 서명된 실행 파일을 Git 제외 경로에서 단독 실행한다. MSI/관리자/Windows 서비스/방화벽/PATH/WSL/Docker 설치를 하지 않았다. 위 Redis 명령은 해당 CMD에서 계속 실행된다. 공유6379 및 여신 Redis16380을 대체한다고 주장하지 않는다.

은행2는 `FINK_BANK_SERVICE=2`, 은행1은 **별도 CMD**에서 `FINK_BANK_SERVICE=1`로 아래 동일 명령을 사용한다. 기존 Java jar에 DPAPI 비밀을 child 환경으로만 전달하는 CMD이며 새 runner 파일은 없다. 원래 개발/운영 설정으로 fallback하지 않고 Git 제외 전용 properties만 읽는다.

```cmd
cd /d C:\Users\pjoo6\regular-project-2
set "FINK_BANK_SERVICE=2"
credit-extension\database\.venv\Scripts\python.exe -B -c "import sys,os,json,subprocess; sys.path.insert(0,'credit-extension/database'); from pg_runtime import ROOT,LOCAL,dpapi; n=os.environ['FINK_BANK_SERVICE']; assert n in ('1','2'); a=json.loads(dpapi((LOCAL/'bank-runtime-auth.dpapi').read_bytes(),decrypt=True)); env={k:v for k,v in os.environ.items() if k.upper() in ('PATH','SYSTEMROOT','WINDIR','TEMP','TMP','USERPROFILE','APPDATA','LOCALAPPDATA','COMSPEC','PATHEXT','SYSTEMDRIVE','HOMEDRIVE','HOMEPATH')}; env.update({'FINK_BANK'+n+'_DB_PASSWORD':a['bank'+n+'_db_password'],'FINK_BANK_REDIS_PASSWORD':a['redis_password'],'FINK_LOCAL_LEDGER_PAYLOAD_KEY':a['ledger_payload_key'],'AWS_EC2_METADATA_DISABLED':'true','AWS_SHARED_CREDENTIALS_FILE':str(LOCAL/'disabled-cloud-credentials'),'AWS_CONFIG_FILE':str(LOCAL/'disabled-cloud-config')}); env.update({'FINK_LOCAL_JWT_SECRET':a['jwt_secret'],'FINK_LOCAL_CONTACT_KEY':a['contact_key_base64']} if n=='1' else {'FINK_LOCAL_BANK_AUTH_KEY':a['bank_auth_key_base64']}); service='external-server' if n=='1' else 'internal-server'; subprocess.call(['C:/Program Files/Eclipse Adoptium/jdk-17.0.20.101-hotspot/bin/java.exe','-jar',str(ROOT.parent/service/'build/libs'/(service+'-0.0.1.jar')),'--spring.config.location='+(LOCAL/('bank'+n+'.local.properties')).as_uri()],env=env,cwd=ROOT.parent)"
```

기존 여신 PG/AI/Credit/Flutter/React 명령은 아래 PHASE09-5 FINAL의 서비스 단독 명령을 그대로 사용한다. 실제 금융 Worker는 아직 false다. SQL·키·Redis 연결을 확인했어도 실제 허용된 신규 계좌·PIN·인출 자격·약정/OTP의 검증 전 켜지 않는다.

### 실제 사용자 확인에서 남은 조건

- 새 DB는 팀 SQL의 합성 seed이며 배포 환경의 기존 회원/직원 계정과 동일한 데이터가 아니다. 예시 프론트 데이터나 별도 로그인으로 성공시키지 않았다.
- 실제 SMS0회. 신규 가입/기기 등록·직원 로그인·약정 OTP가 필요한 단계는 발송 승인 및 적법한 테스트 수신자/키 준비 전 완료되지 않는다. 무인증 로그인/JWT 생성/OTP 수동 성공 처리는 하지 않는다.
- 직원 PC 증명은 기존 Nginx 검증 결과/등록 PC 정책을 유지한다. 로컬8080 프록시에 해당 인증서 증명이 없어 직원 화면은 인증서 없음으로 표시될 수 있다. pc.check-on을 끄거나 X-Pc 헤더를 위조하지 않았다. 실제 직원 로그인에는 신뢰된 PC 인증 경로 준비가 필요하다.
- 초기 seed10000계좌는 lifecycle UNKNOWN이므로 여신 활성화/자금 실행 근거로 사용할 수 없다. 실제 기존 계좌 개설 경로로 새 계좌를 만들면 같은 DB 트랜잭션에서 ACTIVE가 등록된다. 계좌 개설의 신분증/얼굴/AWS 정책을 끄지 않았고 AWS 자격 검색을 격리했다. KYC 의존성이 미준비인 경우 그대로 거부된다.
- 기존 FDS V2 서버8000은 이번 실행 목록에 없으며 Shadow/금융 AI18000으로 대체하지 않았다. 실제 일반 금융 거래/FDS 판정 전체 흐름은 해당 실행 환경까지 준비한 뒤 별도 검증해야 한다.

현재 실제 진입 캡처: `.local/runtime-ui/customer-entry.png`, `staff-entry.png` (Mock 없음). 상품/활성/미확정/AI이력부족/직원 심사 **기존 HTTP fixture 검사** 캡처는 `.local/phase095-ui/member-product.png`, `member-active.png`, `member-pending.png`, `member-insufficient.png`, `staff-credit.png`다. 상환 전용 실제 사용자 캡처는 아직 없다. 화면 검사 자료를 실회원 금융 실행 성공으로 표시하지 않는다.

자체 실행 PID와 로그는 `.local/runtime-processes.json`, 새 은행 DB/백업/SQL 상태는 `.local/bank-runtime/state.json`, 실제 연결 결과는 `.local/runtime-connection-check.json`에 기록했다. 서버는 사용자가 확인할 때까지 유지한다. 현재 백그라운드 서버를 종료해야 한다면 이 기록으로 자신이 실행한 프로세스만 식별해 정상 종료하고, 다른 팀 서버/DB/Worker에 전체 taskkill을 사용하지 않는다. 수동 CMD로 실행한 서비스는 해당 CMD의 Ctrl+C로 종료한다.

## PHASE 09-5 FINAL — 기존 Fink 앱 실행 (이 항목 우선)

고객은 `front/member-app`, 직원은 `front/staff-web`을 실행한다. 아래 과거 `analysis_demo.py run --ui`는 독립 TEST 서비스이며 **기존 Fink 통합 실행 방법이 아니다**. 별도 로그인·새 demo runner는 추가하지 않았다. 서비스용 `ai`와 `bridge` 명령만 기존 실행기에 추가해 TEST load/observe/계정 생성을 하지 않도록 했다.

현재 확인: 전용 여신 PostgreSQL15432/V028 및 개발 mTLS 인증서·기존 분석 모델은 준비됐다. 실제 은행 DB1/DB2/DB3의 안전한 로컬 대상과 전용 Redis 실행기는 확보되지 않았다. 기존 PostgreSQL 시스템 데이터 디렉터리를 독립 DB로 간주하지 않았고5432/공유6379에 접속하지 않았다. 따라서 아래 은행 실행은 **격리 대상·역할·SQL·키가 준비된 후의 명령**이다. 지금 전체 금융 흐름이 실회원 로그인으로 시연 가능하다는 뜻은 아니다.

### 먼저 준비할 은행 설정

Git 제외 `.local/bank1.local.properties`, `.local/bank2.local.properties`를 담당자가 검증된 독립 로컬 환경에 맞게 준비해야 한다. 현재 이 두 설정 파일을 생성하거나 임의 값으로 채우지 않았다. DB1/DB2/필요 DB3의 데이터 디렉터리·포트·전용 역할·표식·백업/복원 및 실제 스키마를 확인하고, 신규 은행 SQL은 원래 임시 guard 또는 명시적 로컬 guard를 유지해야 한다. 기존 init.sql 재실행/ACTIVE backfill은 금지다. 서비스의 시작 INSERT와 Redis Worker가 있어 연결 정보만 추정해 기동하면 안 된다.

- 두 서버: 실제 로컬 datasource와 Redis, JWT 등 기존 인증 설정. JPA는 validate, SQL 자동 초기화 never. 비밀은 Git 제외 설정/프로세스 환경으로 공급하며 콘솔에 출력하지 않는다. 기존 팀/원격 DB와 공유 Redis는 사용하지 않는다.
- 서버2: `server.address=127.0.0.1`, `server.port=18444`, `server.ssl.enabled=true`, `server.ssl.client-auth=need`, `server.ssl.bundle=bank-local`. bank-local bundle은 `.local/fink-tls/server2.crt`, `server2.key`, `ca.crt`의 절대 file URI. 기존 원장 store/write/account-auth/transfer-mtls 및 `fink.ledger.credit.enabled=true`는 해당 SQL·최소 권한·실제 PIN Redis가 준비된 후만 켠다.
- 서버1: primary18443/loopback/SSL need/bundle `platform-local`, HTTP8080은 `credit.local-http.enabled=true`, `server.forward-headers-strategy=none`. platform-local bundle은 platform-server.crt/key와 ca.crt. 내부 HTTP 경로는 차단된다.
- 서버1의 client bundle `internal`: server1.crt/key와 ca.crt. `internal.url=https://127.0.0.1:18444`, `credit.identity.enabled=true`, `credit.identity.url=https://127.0.0.1:18080`, `credit.funding.enabled=true`. 연락처 HMAC, 계좌 비밀번호 payload key, JWT key는 기존 인증 계약에 맞는 독립 로컬 비밀이어야 한다.
- CREDIT_APPROVAL/BANK_AUTH/BANK_RESULT는 목적별로 다른 키와 제한 DB 역할에 provisioning한다. 여신 OTP pepper와 연락처 HMAC도 별도다. 기존 키/운영 인증서는 복사하지 않는다. 실제 SMS는 `credit.platform.sms-enabled=false`를 유지하며 유료 발송 승인 전 켜지 않는다. SMS 미구성 시 실제 신규 약정 완료는503으로 차단된다.
- 기존 전용 Redis 실행기가 없어 실제 PIN 실패 횟수·잠금 검증은 미완료다. Docker/WSL/관리자 설치를 하지 않았다. 금융 AI는 direct-local이므로 여신 Redis16380은 필수가 아니다.

### Windows CMD — 각 서비스는 별도 터미널

여신 PostgreSQL(기존 데이터 유지):

```cmd
cd /d C:\Users\pjoo6\regular-project-2
credit-extension\database\.venv\Scripts\python.exe -B credit-extension\database\pg_runtime.py start
credit-extension\database\.venv\Scripts\python.exe -B credit-extension\database\pg_runtime.py status
```

서버2 및 서버1: **위 로컬 설정이 준비되기 전에는 실행하지 않는다.** `--spring.config.location`으로 저장소 내 다른 설정으로의 fallback을 방지한다. 기존 일반 서비스를 재시작하거나 종료하지 않는다.

```cmd
cd /d C:\Users\pjoo6\regular-project-2
"C:\Program Files\Eclipse Adoptium\jdk-17.0.20.101-hotspot\bin\java.exe" -jar internal-server\build\libs\internal-server-0.0.1.jar --spring.config.location=file:credit-extension/.local/bank2.local.properties --spring.jpa.hibernate.ddl-auto=validate --spring.sql.init.mode=never
```

```cmd
cd /d C:\Users\pjoo6\regular-project-2
"C:\Program Files\Eclipse Adoptium\jdk-17.0.20.101-hotspot\bin\java.exe" -jar external-server\build\libs\external-server-0.0.1.jar --spring.config.location=file:credit-extension/.local/bank1.local.properties --spring.jpa.hibernate.ddl-auto=validate --spring.sql.init.mode=never
```

기존 모델 FastAPI 단독 실행(재학습·TEST 계정 생성 없음):

```cmd
cd /d C:\Users\pjoo6\regular-project-2
credit-extension\database\.venv\Scripts\python.exe -B credit-extension\database\analysis_demo.py ai
```

모델/의존성 오류는 명시적으로 실패한다. 실제 준비 상태 `http://127.0.0.1:18000/health/ready`. Python3.15.0 검증,3.12 미검증. AI 장애가 금융 거래 승인을 대체하거나 금융 트랜잭션에 결합되지 않는다.

Credit API(18080 HTTPS/mTLS): 다음 cap/rate는 직원 승인과 분리된 명시적 교육용 추천 설정의 예다. 실제 한도·금리를 프론트에서 결정하지 않는다.

```cmd
cd /d C:\Users\pjoo6\regular-project-2
set "FINK_CREDIT_RECOMMENDATION_CAP=3000000"
set "FINK_CREDIT_RECOMMENDATION_RATE=0.06"
set "CREDIT_FINK_WORKER_ENABLED=false"
credit-extension\database\.venv\Scripts\python.exe -B credit-extension\database\pg_runtime.py bridge
```

이 명령은 DPAPI DB 암호/AI 토큰/별도 OTP pepper를 child 환경으로 전달하고 `.local/credit-bridge.log`에 기록한다. V028·전용 DB/인증서가 없으면 거부한다. TEST_FiXTURE 관측/테스트 예금은 만들지 않는다. **실제 은행 SQL·키·계좌 PIN/Redis·서버1 snapshot이 검증된 후에만** `CREDIT_FINK_WORKER_ENABLED=true`로 바꾸고 해당 bridge를 다시 실행한다. false에서는 금융 Worker/FinanceJobs가 실행되지 않으므로 예약이 자동 완료되지 않는다. 실제 계약의 금융 실행에 필요한 키 provisioning은 이 명령이 대신하지 않는다.

기존 고객 Flutter(4000, 같은 주소에서 기존 회원별 로그인):

```cmd
cd /d C:\Users\pjoo6\regular-project-2\front\member-app
C:\Users\pjoo6\develop\flutter\bin\flutter.bat run -d web-server --release --web-hostname=127.0.0.1 --dart-define=IS_EXAMPLE=false --dart-define=SERVER_READS=true --dart-define=SERVER_TRANSFERS=true
```

`http://127.0.0.1:4000` → 기존 로그인 → 홈의 마이너스통장 보기. 기존 web_dev_config.yaml의 동일 출처 `/api/` 프록시는127.0.0.1:8080을 사용한다. 별도의 API_URL을 입력해 JWT를 다른 서버로 보내지 않는다. SDK/PATH 재설치 불필요. 새 브라우저/기기는 기존 회원가입·기기 인증 정책을 따른다.

기존 직원 React(5173):

```cmd
cd /d C:\Users\pjoo6\regular-project-2\front\staff-web
set "VITE_SERVER_LOGIN=true"
npm.cmd run dev -- --host 127.0.0.1
```

`http://127.0.0.1:5173/login` → 기존 직원 로그인 → 마이너스통장 관리. 기존 서버가 확인한 TEAM_LEADER/CREDIT_APPROVER만 승인·확인 복구 가능. 체험 계정은 승인 주체로 사용하지 않는다. Vite preview는 실제 API 프록시를 제공하지 않으므로 사용자 통합 실행에 쓰지 않는다. npm/Flutter 패키지는 현재 설치본을 재사용한다.

종료는 각각 시작한 CMD에서 Ctrl+C. ai/bridge는 자신이 시작한 자식만 종료한다. PG는 자동 삭제/초기화하지 않으며 종료가 필요하면 저장소 루트에서 `credit-extension\database\.venv\Scripts\python.exe -B credit-extension\database\pg_runtime.py stop`을 별도로 실행한다. 기존 팀 서버/Worker에 전체 taskkill을 사용하지 않는다.

### 실제 검증 범위

Flutter analyze0 / 관련88테스트 / 실제 Release build, React 실제 build 및 Chrome2 suite 통과. Chrome은 기존 로그인·고객 상품/대시보드/미확정→완료/AI이력부족, 직원 심사/계약/확인 복구와 CSRF를 검사했으며 HTTP 데이터는 **테스트에만 있는 fixture**다. 실제 사용자 거래를 수행했다는 뜻이 아니다. `.local/phase095-ui/` 스크린샷은 Git 제외다. DDC flutter test --platform chrome은 iframe 로더 정지로 완료되지 않았고 Release 앱 Playwright 검사로 화면을 확인했다.

실제 격리 세 Spring·mTLS·두 PG·FastAPI 금융 통합 Python7메서드도 통과했다. 기존 회원/직원DB/PIN/FDS/SMS 공급자는 fixture다. 실제 로컬 기존 로그인/계좌 개설/SMS/금융 버튼 전체 흐름은 위 은행 환경과 문자 승인 준비 후 사용자가 검증해야 한다. 독립 분석/시연 도구의 성공을 이 완료로 대신하지 않는다.

## PHASE 09-5 독립 UI 개선 — 최신 실행 범위

고객 상태별 화면·Fink 로고/하단 메뉴·금융 카드, 직원 흰 사이드바/선택형 심사·관리 화면을 보완했다. 고객 UUID/내부 상태 입력을 없앴고 서버 조회 내역에서 자동 선택한다. 인증은 아직 **독립 local-demo**의 메모리 Basic/CSRF이며 기존 앱 JWT/직원 쿠키 통합 완료가 아니다. 금융 미확정키만 검증된 회원 범위별 저장하고 비밀번호/인증 토큰은 저장하지 않는다. 만기·미납·이력 부족/null 점수와 금액을 정상/0으로 가장하지 않는다.

지정 Flutter SDK로 analyze 문제0·테스트6·Web release build, React build에 성공했다. 새 디자인 검증은 별도 정적 포트14001/15174와 명시적 브라우저 fixture만 사용했다. 원래 PHASE08의 실제 local-demo API 20검사와 이번 화면 fixture 검사를 혼동하지 않는다. 아래 기존 전체 실행은 독립 데이터에서만 사용하며 V018~V021 개발 migration은 별도 승인 전 실행하지 않는다.

금융 연결 없이 현재 빌드 디자인만 Chrome에서 재검증:

```cmd
cd /d C:\Users\pjoo6\regular-project-2\credit-extension\frontend\staff-web
node ui-review.mjs
```

스크린샷/결과는 `credit-extension\.local\ui-review\`에 저장한다. static preview 자체는 API에503을 반환하며 금융 프록시가 아니다. 테스트가 만든 서버/브라우저만 종료한다. 자세한 구현/남은 기존 앱 연결 파일별 승인안은 [PHASE094CD_UI.md](PHASE094CD_UI.md)를 따른다. 아래 미완료 목록은 PHASE08 당시 기록이다.

## 재개 후 최종 상태 (아래 이전 체크포인트보다 우선)

Flutter 3.50.4/Dart3.14.4, 지정 SDK로 pub get/analyze(문제0)/Web build 성공. 기존 앱과 같은 material_ui를 사용한다. React build 성공. Chrome에서 고객 Flutter 렌더링을 확인하고 직원 로그인·승인을 화면 조작으로 검증했다. 동일 출처 브라우저 API로 신청→승인 조건→동의→OTP→활성화→인출1000원→일반 상환1000원→원금0/가용한도50만원→이자 조회→분석 저장/조회까지 20개 검사를 통과했다. 고객/직원 교차 접근403도 포함한다. 전체 고객 Flutter 화면의 클릭 흐름을 자동 검증한 것은 아니다.

고객 홈 원금/한도/소진율 카드, 실제 관측 원금 차트, 필드별 금융 내역, 선택형 계약/신청/연장 내역, 연장 조건 동의/OTP/활성화, 종료 결과 및 동일 키 이전 요청 확인을 보완했다. 원금 차트는 실제 보고서 일별 관측 순서이며 가짜 데이터를 채우지 않는다. 직원 금리 예약·지연 청구 검토·실패 작업 재대기/스케줄러 요청 입력을 추가했다. 직원 전용 금리 전체 이력/청구 목록 API가 없는 범위는 전체 조회를 제공한다고 주장하지 않는다.

기존 경로에서 IBM Plex Sans KR ttf/otf 자산을 찾지 못했다. 없는 파일을 참조하지 않으며 브라우저 대체 폰트를 사용한다. 기존 색·흰색 레이아웃·하단 메뉴·직원 사이드바/각진 테이블을 계승하지만 기존 서비스의 모든 디자인·화면 이동을 완전히 복제한 것은 아니다.

### 통합 실행 (저장소 루트, Windows CMD)

사전 조건: 기존 전용 DB/모델/계정 준비, 고객 flutter build web, 직원 npm ci 완료. SDK는 C:\Users\pjoo6\develop\flutter\bin\flutter.bat을 사용할 수 있다.

```cmd
credit-extension\database\.venv\Scripts\python.exe -B credit-extension\database\analysis_demo.py run --ui
```

기존 supervisor가 PostgreSQL15432를 확인하고 API18080/AI18000/고객14000/직원15173을 시작한다. 이미 점유된 포트는 거부한다. Ctrl+C는 시작한 자체 4개 서버만 종료하며 PostgreSQL과 데이터는 보존한다. 전용 PG도 종료하려면 기존 pg_runtime.py stop을 별도로 사용한다. Redis는 direct-local로 미구성 상태를 유지한다. 브라우저 검증은 새 독립 테스트 세션에서만 다음 명령으로 수행한다. 기존 세션/검증 자료는 삭제하지 않고 보존한다.

```cmd
credit-extension\database\.venv\Scripts\python.exe -B credit-extension\database\demo.py setup --new-session
credit-extension\database\.venv\Scripts\python.exe -B credit-extension\database\analysis_demo.py run --ui --check --browser-check
```

setup --new-session은 현재 로컬 테스트 계정을 새 UUID로 전환한다. 이미 실행 중인 서버를 종료한 뒤 사용한다. 브라우저 검증은 기존 Chrome 경로와 playwright-core를 사용하며 새 브라우저를 설치하지 않는다. 결과와 로그인 화면 캡처는 .local/phase08-browser.json 및 phase08-*-login.png에만 저장한다. 인증값은 DPAPI helper에서 메모리로 전달하며 출력/스크린샷에 남기지 않는다.

고객/직원 비밀번호는 기존 demo.py credential customer 또는 credential staff로 클립보드에 전달받는다. OTP는 실제 SMS가 아니라 기존 demo.py otp CHALLENGE_UUID로 전달받으며 사용 후 clear-clipboard를 수행한다. 운영 인증/FDS/SMS/Redis 연동과 Python3.12 검증은 여전히 미완료다. 페이지를 새로 고치면 메모리 요청 키가 사라지므로 미확정 금융 요청은 재입력 전 거래 이력을 반드시 확인한다.

PHASE 09에서 남은 실제 고객 화면 전체 클릭·모바일 크기·연장/종료 장기 시나리오·교차 탭/새로고침 복구 UX를 직접 확인할 수 있는 상태다. UI 전용 변경이므로 기존 백엔드 전체 회귀 테스트는 반복하지 않았다. 아래 내용은 재개 이전의 기록이다.

## UI 근거

- front/member-app/lib/main.dart, common/colors.dart, common/frame.dart, common/go.dart: IBM Plex Sans KR, #D6006F, 흰색 바탕, 제한된 화면 폭, Material 화면 이동 및 하단 메뉴.
- front/staff-web/src/components/staff/StaffLayout.jsx, css/common.css, css/staff.css: 흰색 헤더/사이드바, #0C6B5E, 각진 입력·테이블·상태색, #F0F2F4 바탕.
- 기존 React 19.2.8/Vite 8.3.0을 독립 설치했다. 실제 Node22.15.1/npm10.9.2. 기존 node_modules를 런타임 의존성으로 사용하지 않는다.
- 폰트 파일은 아직 독립 프로젝트에 포함하지 않아 설치되지 않은 환경에서는 sans-serif로 대체된다. 기존 카드·아이콘·폰트·화면 이동을 완전히 계승했다고 주장하지 않는다.

## 실제 구현 범위

고객 Flutter 소스: 메모리 Basic 로그인/고객 역할 확인, 내 신청/계약 조회, 희망 한도·납부일 신청, 승인 조건/약관 조회·동의·OTP·활성화, 인출 확인, 일반 상환 미리보기/확인, 이자·납부·금리·거래/연장 내역 조회, 연장 신청, 종료 요청, 분석 요청/리포트/이력. 현재 상세 결과는 원본 필드 표시 초안이며 최종 상품 카드/차트 화면이 아니다. 요청 키는 같은 경로/내용에 재사용하고 새 거래는 별도 확인을 받는다. 자동 재시도는 없다.

직원 React: 메모리 Basic 로그인/승인 역할 확인, 신청 목록/상세/추천/심사 이력, 한도·금리·사유 승인/거절, 계약 목록/금융 상세, 연장 목록/승인/거절, 스케줄러 상태/알림 기록, 위험 구간·모델 평가·고객 분석 이력·분석 요청. 원본 API 결과 기반 테이블이며 가짜 집계는 없다.

Basic/CSRF와 서버 소유권은 유지한다. 비밀번호는 로컬 실행 도구로 클립보드에 전달받고 브라우저 메모리에서만 사용한다. localStorage/sessionStorage/URL/번들에 인증값을 넣지 않는다. OTP는 기존 demo.py otp 절차로만 확인하며 화면 응답에서 생성하지 않는다. 일반 운영 JWT/FDS/SMS 연결은 없다.

## Windows CMD 실행

기존 PostgreSQL/모델/테스트 계정 준비 절차는 ML_DESIGN.md와 TALEND_LOCAL_DEMO.md를 따른다. 아래 서버는 루프백 전용이다.

```cmd
cd /d C:\Users\pjoo6\regular-project-2
credit-extension\database\.venv\Scripts\python.exe -B credit-extension\database\analysis_demo.py run
```

별도 CMD의 직원 웹:

```cmd
cd /d C:\Users\pjoo6\regular-project-2\credit-extension\frontend\staff-web
npm.cmd ci --cache ../../.cache/npm --ignore-scripts --no-audit --no-fund
npm.cmd run dev
```

http://127.0.0.1:15173 사용. vite preview는 API 프록시를 제공하지 않으므로 로그인 시연에 사용하지 않는다. 각 CMD의 Ctrl+C로 해당 실행만 종료한다.

Flutter는 사용자가 준비한 실행기가 있는 환경에서 다음 명령을 검증해야 한다. 이번 PC에서 실행된 것으로 기록하지 않는다.

```cmd
cd /d C:\Users\pjoo6\regular-project-2\credit-extension\frontend\member-app
flutter pub get
flutter analyze
flutter build web
node serve.mjs
```

http://127.0.0.1:14000 사용. Flutter dev server 자체로 실행하면 상대 API 프록시가 없으므로 위 빌드/전용 프록시를 사용한다. 고객 프록시는 18080의 /api/credit만 전달하며 인증값 주입/CORS 허용을 하지 않는다. 직원도 Vite의 동일 출처 프록시를 사용한다. 전용 데이터/서버는 기존 팀 환경과 공유하지 않는다.

## 미완료 및 다음 작업

1. Flutter 실행기 확보 후 analyze/build 및 실제 응답 필드 검증. 시스템 설치는 이번 작업에서 하지 않았다.
2. 고객 계약 카드·금액 형식·차트·상태별 화면·연장 조건 동의/OTP/활성화·미확정 거래 결과 조회 UX 보완. 수동 ID 입력을 선택형 내역 탐색으로 대체.
3. 직원 금리 관리·지연 청구 검토·작업 복구 입력 화면 및 고객별 기간 추이 보완.
4. 공통 인증/통신 모듈 분리·접근성·모바일 레이아웃·폰트 자산 보완. 단순 빌드 통과와 UI 완성은 구분.
5. 실제 브라우저 고객→직원 심사→약정→인출/상환→분석 및 오류·권한 검증. 전체 통합 실행 도구는 아직 없으며 기존 백엔드 supervisor와 별도 UI 명령만 있다.

백엔드/마이그레이션을 변경하지 않았으며 기존 전체 회귀 테스트는 반복하지 않았다. 실제 Redis 및 Python3.12 미검증 상태는 그대로다.
# 2026-12-27 최종 중단 인수인계

현재 실행본은 기존 Fink 고객4000·직원5173/등록PC8443, 서버1 8080/18443, 서버2 18444, Credit API18080, AI18000, 여신PG15432, 격리 은행PG15433, Memurai16379를 사용한다. 이전 독립 UI14000/15173도 수신 중이며 통합 검증 주소로 사용하지 않는다.

- 실제 인출·상환은 완료됐으나 DB1 사본 보정은 소스 작성 상태다. 이 보정을 빌드·검증·재시작하기 전에는 DB1 조회가 최신이라고 보장하지 않는다. 재개 시 PROGRESS.md 최종 안전 중단 항목을 먼저 확인한다.
- 여신은 V031까지 필요하다. 기존 V001~V031을 수정·재실행하지 않는다. 은행은 새 격리 DB에서 base SQL을 한 번 적용한 후 `credit-funding-recovery.sql`을 적용한 상태다. 기존 init.sql 재실행 및 기존 계좌 일괄 ACTIVE 등록은 금지한다. 현재 SQL guard는 로컬 검증용이므로 팀/AWS 적용안을 별도로 검토해야 한다.
- DB1 사본 복구는 확정 거래의 기존 요청번호 조회로 수행한다. DB1 사본 오류 때문에 은행 입출금을 재실행하지 않는다.
- JDK 선언17, 은행 서버1 실행은 PATH의21이었고 서버2/Credit는17이다. 팀원은 JAVA_HOME을 명시한다. pg_runtime은 JAVA_HOME/PATH와 FINK_PG_BIN/설치 경로를 사용하도록 보완했다. 특정 사용자 디렉터리를 복사하지 않는다.
- 필수 비밀 환경변수는 `FINK_BANK_REDIS_PASSWORD`, `FINK_BANK1_DB_PASSWORD`, `FINK_BANK2_DB_PASSWORD`, `FINK_LOCAL_CONTACT_KEY`, `FINK_LOCAL_JWT_SECRET`, `FINK_LOCAL_LEDGER_PAYLOAD_KEY`, **서버2의 `FINK_LOCAL_BANK_AUTH_KEY`**다. 현재 값은 기존 `.local/bank-runtime-auth.dpapi`와 Git 제외 bank1/bank2.local.properties에서 공급한다. 값 자체를 명령행·Git·문서에 넣지 않는다. DPAPI는 현재 Windows 사용자 전용이므로 다른 PC에 그대로 복사해 사용할 수 없다.
- bridge 실행 전 `FINK_CREDIT_RECOMMENDATION_CAP=3000000`, `FINK_CREDIT_RECOMMENDATION_RATE=0.06`, `CREDIT_FINK_WORKER_ENABLED=true`가 현재 시연 설정이다. `FINK_CREDIT_SMS_ENABLED=true`와 서버1의 SMS 스위치는 현재 켜져 있으나 추가 발송은 별도 승인 대상이다. 금융 Worker는 은행 SQL·키 일치·정상 PIN Redis·실제 계좌 snapshot·mTLS가 확인된 환경에서만 켠다.
- 확인 버전은 PostgreSQL18.1/JDBC42.7.14/Flyway12.11.0, Spring Boot4.2.0, Flutter3.50.4/Dart3.14.4, Node22.15.1/npm10.9.2, React19.3.0/Vite8.3.0, Python3.15.0/FastAPI0.168.5/Uvicorn0.58.0, Memurai4.1.7(Redis API7.2.11), Nginx1.31.11이다. Python3.12 및 다른 PC/AWS 실실행은 미검증이다. PowerShell에서는 정책을 바꾸는 대신 npm.cmd를 사용한다.
- 개발 인증서와 PC 프로필은 이 PC용이다. 다른 PC는 자체 신뢰 체인·PC 등록·서비스 CN 및 서버 신원 검증을 정상 준비해야 한다. 인증서 검증을 끄거나 현재 개인키를 공유하지 않는다. 기존 고객 로그인·기기·PIN을 유지하고 테스트용 별도 JWT를 만들지 않는다.
- 새 기능이나 실행기를 만들지 않고 기존 서비스 명령을 재사용한다. jar를 다시 빌드할 때 해당 JVM을 중지한 뒤 교체·재기동한다. 실행 중 jar 덮어쓰기는 클래스 로딩 오류를 유발했다.

