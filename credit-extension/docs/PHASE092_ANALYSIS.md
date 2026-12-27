# PHASE 09-2 기존 입출금·이체 읽기 전용 분석

## PHASE 09-2C — 소명 회귀 및 활성 거래 설정 검증

기준선 hyunmin/e1540fb. 이전 홈 수정은 사용자 커밋 상태로 보존했고 운영 코드는 이번에 수정하지 않았다. 변경은 explanation_case_test.dart, 명시 실행 전용 transfer_enabled_check.dart와 분석/진행 문서다.

### 소명 테스트 계약 정리

git 이력 ccdcbc7에서 awaitingExplanation getter와 canSubmit의 클라이언트 단계 필터가 제거되고 서버의 canSubmit 판정을 그대로 사용하는 변경을 확인했다. 현재 ExplainWriteScreen도 canSubmit을 사용하며 서버 ExplanationService는 탐지/소명요청/재소명요청을 처리한다. 운영 기능 누락이 아니라 테스트가 이전 getter를 참조한 오류다.

기존 3개 getter 검사를 실제 stage 보존 검사로 변경하고, 서버 canSubmit true/false를 검증하는 기존 조건은 유지했다. 탐지 단계에서 서버가 허용한 제출을 예전 단계 필터로 막지 않는 검사를 추가했다. 테스트를 삭제·skip하거나 운영 소명 정책을 바꾸지 않았다. 소명6건 통과.

### 최종 실제 실행 결과

- 전체 flutter analyze: 문제0건.
- 전체 Flutter 회귀: 명시적 예시 모드에서205건 통과/30건 skip/실패0. 별도 활성 거래 설정 검사는 아래 명령으로 실행하는 구성 검사이며 이205건에 합산하지 않는다.
- IS_EXAMPLE=false/SERVER_READS=true/SERVER_TRANSFERS=true에서 정식 TransferApi 생성자(MockClient HTTP만 대체)를 통한4건 통과. HTTPS만 활성, 비루프백 HTTP 거부, 입금 승인 참조/출금/이체 실제 계좌ID123 전달, 이체preflight, 같은 requestNo 결과 조회를 확인했다. 실제 계좌/승인/FDS/원장 검증이 아니다.
- 동일true 조합 Release Web build 성공. 이전false 조합 Release 성공 결과는 PHASE09-2B에서 재사용했다. 이번 Web 산출물은 거래 플래그true이므로 배포 승인 전 올리지 않는다. 빌드 성공은 원장 실행 성공이 아니다.
- 운영 DB/Redis/credit-extension DB·금융 데이터 변경, 외부 거래, AWS 배포, 기존 서비스 실행/종료, Git 변경 명령은 없다.

### skip 30건의 사유

| 범주 | 수 | 실행하지 않은 이유 |
|---|---:|---|
| account_reads_server | 1 | 격리 URL/JWT 미제공 |
| account_reads_web | 2 | VM 회귀이며 Chrome 전용 숫자 정밀도 검사 |
| deposit_screens_server | 9 | 격리 FINK_AUTH_URL 등 fixture 미제공 |
| streams_server | 3 | 전용 Streams 실행기/URL 미제공 |
| transfer_authentication_server | 7 | 격리 계좌 인증 서버 미제공 |
| transfer_recovery_server | 1 | 격리 복구 URL/제어 fixture 미제공 |
| transfer_screens_server | 6 | 격리 거래 화면 fixture 미제공 |
| notification_list | 1 | 예시 모드에서 서버 소명 알림 검사 제외 |

skip을 없애기 위해 테스트 조건을 제거하거나 임의 URL을 넣지 않았다. 특히 오래된 skip 문구만 보고 run.py --flutter-auth 등을 실행하면 안 된다. 현재 run.py main은 --streams만 허용하며 legacy 옵션은 parser.error로 거부한다.

### 실제 거래 설정별 확인 경로

실모드에서는 기존 AccountApi가 실제 계좌 ID를 읽는다. TransferApi(enableWrites:serverTransfers)와 HTTPS/루프백 제한을 모두 통과해야 POST 및 POST 복구가 가능하다. flag는 서버 권한을 부여하지 않는다.

- 입금: 승인 참조와 계좌ID/금액/일회 비밀번호 전달 → 기존 서버2 승인 원본 대조 필요. 클라이언트 검사만으로 입금을 승인하지 않는다.
- 출금: 동일 계좌ID/요청번호/비밀번호 전달 → 서버의 잔액/제한/비밀번호 검사 필요.
- 이체: preflight FDS → 명시적 승인 유효성 → 서버1·서버2 mTLS 실행. 플래그가 FDS_PENDING을 무시하게 만들지 않는다.
- 완료/미확정: 기존 GET 요청번호 조회와 동일 원본의 복구 사용. 원본/권한이 없으면 POST 복구를 차단한다. 계좌 잔액·내역 갱신은 기존 API이며 실제 금융 성공/일치 여부는 격리 통합 검증이 필요하다.

### 명령 (Windows CMD, 이미 실행한 검증)

```cmd
cd /d C:\Users\pjoo6\regular-project-2\front\member-app
C:\Users\pjoo6\develop\flutter\bin\flutter.bat test --no-pub test/explanation_case_test.dart
C:\Users\pjoo6\develop\flutter\bin\flutter.bat analyze --no-pub
C:\Users\pjoo6\develop\flutter\bin\flutter.bat test --no-pub --dart-define=IS_EXAMPLE=true
C:\Users\pjoo6\develop\flutter\bin\flutter.bat test --no-pub test/transfer_enabled_check.dart --dart-define=IS_EXAMPLE=false --dart-define=SERVER_READS=true --dart-define=SERVER_TRANSFERS=true
C:\Users\pjoo6\develop\flutter\bin\flutter.bat build web --release --no-pub --dart-define=IS_EXAMPLE=false --dart-define=SERVER_READS=true --dart-define=SERVER_TRANSFERS=true
```

transfer_enabled_check.dart는 실모드 설정 전용이므로 일반 *_test.dart 탐색에 포함하지 않고 명시한 명령으로 실행한다. 무조건적인 skip이 아니라 서로 다른 빌드 구성을 분리하기 위한 구성이다.

### 별도 실제 거래 환경과 승인 필요 사항

집 PC에서 redis-server/Docker 실행기를 확인하지 못했고 FINK_TEST_REDIS_SERVER의 유효한 실행 경로도 없다. WSL 실행 파일 존재만으로 사용 가능한 Linux/Redis가 있다고 가정하지 않는다. 설치/활성화·운영 주소 연결은 하지 않았다.

현재 기존 도구 internal-server/src/test/ledger-local/run.py --streams는 별도 임시 폴더·무작위 루프백 포트의 PostgreSQL/Redis와 테스트 전용 Spring 진입점, 임시 CA/mTLS 인증서를 사용한다. 기존 DB 초기화 없이 사용할 수 있는 후보이나 새 클러스터/DB/테이블/계정/승인fixture를 생성하고 실제 테스트 거래를 발생시키므로 이번에는 실행하지 않았다. FDS는 Mock, 입금 승인은 고정fixture이며 운영 인증 완료로 해석할 수 없다. 생성 스크립트의 임시 비밀파일/프로세스 인수 취급도 실행 전 점검해야 한다.

필요 준비: 별도 로컬 Redis 실행기(전역 설치 아닌 승인된 경로), 기존 PostgreSQL 바이너리·Java17·Gradle/테스트 classpath·Python psycopg/redis·인증서 생성 도구. 실제 실행 여부와 신규 임시 DB 생성/데이터 쓰기 범위는 승인받아야 한다. 그 뒤 사용할 후보 명령은 다음과 같고 이번 작업에서 실행된 명령이 아니다.

```cmd
cd /d C:\Users\pjoo6\regular-project-2
set "FINK_TEST_REDIS_SERVER=승인된_전용_redis-server.exe_절대경로"
set "FINK_STREAMS_FLUTTER=C:\Users\pjoo6\develop\flutter\bin\flutter.bat"
credit-extension\database\.venv\Scripts\python.exe -B internal-server\src\test\ledger-local\run.py --streams --transfer-preflight
```

위 명령은 기존 도구의 계약상 후보이며 Python 의존성과 Redis 경로가 없으면 실패한다. 이 환경이 준비돼도 실제 운영 FDS·입금 승인·배포 인증서/권한·실제 회원 로그인은 별도 증거가 필요하다. 기존 기동 코드의 INSERT/Worker 부작용 때문에 운영 설정 그대로 bootRun하지 않는다.

결론: PHASE09-2C의 테스트 계약/분석/빌드는 정리됐다. 실제 입출금·이체 성공은 아직 미검증이다. PHASE09-3은 환경/실행 승인 전 착수하지 않으며, 다음 재개는 위 신규 격리 환경 승인과 Redis 실행 방법 확정이다.

## 승인된 고객 홈 수정 결과 — PHASE 09-2 유지

수정 범위는 승인된 Flutter 운영4파일(client/auth_api/member_api/home)과 직접 관련 테스트2파일이다. 이전 문서 미커밋 변경을 보존했다. 새 서버 API/DB/Redis/배포 변경 및 실제 금융 거래는 없다.

- client.dart: 기본 IS_EXAMPLE=false, Release는 IS_EXAMPLE=true를 전달해도 예시 표시 불가. 실모드는 SERVER_READS=false를 전달해도 실제 조회를 선택한다. 명시적 비Release IS_EXAMPLE=true에서만 예시 조회 가능. SERVER_TRANSFERS는 기존 HTTPS/명시적 루프백·실모드·실조회 조건을 유지하고 기본false다. 가입/로그인 테스트 전환 joinExample은 기본false를 유지한다.
- auth_api.dart: 로그인 시작 때 이전 세션 제거, 실제 JWT 획득 후 기존 /api/customer/me로 실제 이름 확인. 회원조회 실패 시 부분 로그인 세션을 제거하고 오류를 전달한다. 로그인 중 다른 인증으로 바뀌면 이전 응답이 새 토큰/이름을 덮지 않는다. 이름 조회 실패를 샘플 성공으로 처리하지 않는다.
- member_api.dart: 동일 계정/인증 epoch에서만 응답을 이름 세션에 반영한다. 홈과 내정보 화면이 기존 같은 회원 API를 사용한다. 비정상/빈 이름 응답은 INVALID_RESPONSE다.
- home.dart: 실제 회원/계좌/잔액/이력을 기존 API로 조회. 인증 변경 감지 시 기존 계좌/거래를 즉시 비우고 새 계정으로 다시 조회한다. 각 비동기 단계에 generation+authEpoch 검사로 이전 계정 응답을 폐기한다. 계좌 없음+개설 안내, 거래 없음, 조회 오류/재시도 및 기존 카드/이동 구조 유지. 잔액은 기존 사본 출처 표시/원장 fallback 정책을 임의 변경하지 않았다.
- 실제 버튼 계좌 ID 전달은 기존 경로를 유지한다. 기존 account_read_screens_test의 선택 계좌 보존 검증을 포함해 회귀 검증했다. 미확정 거래 키 유실 문제나 여신 금융 엔진은 이번에 수정하지 않았다.

### 실제 검증 결과

- 신규 home_service_test: 기본 실서비스 모드13건 통과. 실로그인 이름/회원 실패/계정 전환·지연 응답, 신규 무계좌·계좌1개/여러개·실제 거래·빈 거래, 회원/계좌/잔액/이력 오류 시 샘플 금지 포함.
- 기존+신규 Flutter 전체 회귀(명시적 IS_EXAMPLE=true): 199건 통과, 30건 skip, 1개 테스트 파일 로드 실패. skip은 격리 서버 환경 등이 제공되지 않은 테스트이며 통과로 계산하지 않는다.
- 실패는 기존 test/explanation_case_test.dart:18,24,36이 존재하지 않는 ExplanationCase.awaitingExplanation을 참조하는 컴파일 오류. HEAD에도 동일 참조3개 및 실제 API 정의0개로 확인했다. 범위 밖 소명 운영 코드/테스트를 수정하거나 삭제/skip하여 통과시키지 않았다.
- 전체 flutter analyze: 위 기존 소명 테스트 오류3개로 실패. flutter analyze lib: 문제0건. Release Web build는 성공. 따라서 전체 정적 분석/회귀를 모두 성공으로 기록하지 않는다.
- 테스트 초기에 추가한 MockClient 비동기 형식/오류 UI 탐색 기대값 오류는 테스트 코드에서 수정했고 최종13건을 다시 확인했다. 앱의 오류 처리를 완화해 통과시키지 않았다.
- 실제 운영 로그인/무계좌/다계좌의 배포 화면은 아직 미검증이다. MockClient/위젯으로 HTTP 계약과 상태 분리를 검증했으며 운영 거래를 실행하지 않았다. 세부 실행 로그는 Git 제외 credit-extension/.local/phase092-*.log.

### 검증된 명령과 배포 설정 계약 (Windows CMD)

아래는 이번 로컬에서 실행한 빌드이며 실제 배포 파이프라인 명령을 확인했다는 뜻은 아니다. 기존 배포 작업의 원 명령은 저장소에서 확보하지 못했다.

```cmd
cd /d C:\Users\pjoo6\regular-project-2\front\member-app
C:\Users\pjoo6\develop\flutter\bin\flutter.bat test --no-pub test/home_service_test.dart
C:\Users\pjoo6\develop\flutter\bin\flutter.bat test --no-pub --dart-define=IS_EXAMPLE=true
C:\Users\pjoo6\develop\flutter\bin\flutter.bat analyze
C:\Users\pjoo6\develop\flutter\bin\flutter.bat analyze --no-pub lib
C:\Users\pjoo6\develop\flutter\bin\flutter.bat build web --release --dart-define=IS_EXAMPLE=false --dart-define=SERVER_READS=true --dart-define=SERVER_TRANSFERS=false
```

배포 웹의 API_URL 빈 값은 기존 같은 출처 /api 프록시를 사용한다. 다른 서버를 지정한다면 승인된 HTTPS API 주소로 API_URL을 명시하되 인증값은 dart-define에 넣지 않는다. 실제 거래 플래그는 검증/승인 전false 유지한다. 개발 예시 실행은 flutter run -d chrome --dart-define=IS_EXAMPLE=true --dart-define=SERVER_READS=false --dart-define=SERVER_TRANSFERS=false이며 Release 예시 배포는 허용하지 않는다.

설정만으로 기존 실조회 분기를 선택할 수는 있었지만 기본 샘플 방지·실제 이름 재조회·계정 전환 응답 격리는 코드 수정이 필요했다. 이번 변경은 서버 권한/계좌 인증/FDS를 변경하지 않는다. 기존 이체 장애 해결 또는 백엔드 정상 판정은 아니다.

남은 항목: 소명 테스트 계약 불일치 수정은 별도 승인 필요, 배포 빌드 설정/새 산출물 확인과 캐시 갱신 후 실제 조회 화면 확인, 거래 엔진은 이전 PHASE09-2의 로그/환경 증거 확보 후 별도 검증. PHASE09-3 미착수, Git 스테이징/커밋/푸시/병합 없음.

## 추가 제보 분석 — 고객 홈 샘플 표시 (최신 체크포인트)

이번 기준선 hyunmin/61ddecf, 시작 clean. 새 제보의 문자열/값과 홈·회원정보·계좌 API 경로만 읽었다. 기존 코드/DB/배포/거래는 변경·호출하지 않았다. 이전 거래 전체 분석과 테스트는 반복하지 않았다.

### 확인된 직접 출처

- front/member-app/lib/data/sample.dart:8 회원 이름, :14 첫 계좌번호, :21 원금 표시값1284500, :22 거래 목록, :28~32 ID1/ID2의 입출금 통장 두 개와 두 번째 잔액0, :36~43 beforeDeals의 고정 거래. 제보와 모두 일치한다. format.dart:5/:17의 숫자는 형식 설명 주석이며 표시 데이터의 원본이 아니다.
- api/client.dart:15 IS_EXAMPLE 기본true, :17 SERVER_READS 기본!isExample, :18~19 SERVER_TRANSFERS는 !isExample && serverReads && 별도flag, :20 joinExample=false. 따라서 실로그인/내정보 + 샘플홈 조합이 가능하다.
- api/account_api.dart:13 useServer=serverReads, :18 false면 Sample.accounts를 반환, :105~108 false면 Sample.deals를 반환한다. 홈 home.dart:44~60은 이 API를 호출하고 :76은 Session.memberName을 표시한다.
- api/auth_api.dart:17~26 실제 로그인 JWT를 저장한 뒤 이름이 비었고 isExample이면 Sample.memberName을 넣는다. :47 가입 직후 이름은 form에서 넣지만 앱 재시작/로그아웃 후 이름을 실제 회원 API로 다시 채우지는 않는다. data/session.dart:39 초기 이름은 빈 값이고 :84~86 clear에서 토큰/이름을 비운다.
- screens/me/my_info.dart:35는 memberApi.readMyInfo의 반환값을 별도 info에 저장해 표시한다. api/member_api.dart:35~38은 joinExample=false라 GET /api/customer/me를 사용한다. 읽은 실제 이름을 Session.memberName과 동기화하지 않는다. 따라서 내정보는 실제 회원인데 홈은 샘플 이름일 수 있다.

실서버 조회 분기에서 API 실패 시 Sample로 바꾸는 fallback은 확인되지 않았다. 잔액은 사본404일 때 DB2 원장으로, 거래는 제한된404/원장조회 조건에서 실제 원장으로 이동한다(account_api.dart:40~95, :112~130). 이는 샘플 fallback과 다르다. HomeScreen은 오류와 재조회 및 빈 계좌/빈 거래 상태를 이미 가진다. 따라서 DB에 가짜 계좌가 생겼다는 증거가 아니라 화면이 샘플 분기를 사용하는 증상과 일치한다.

### 기존 API와 버튼의 실제 연결

1. GET /api/customer/me: external/member/MemberController.java:14, 기존 JWT 회원정보. 재사용 가능.
2. GET /api/customer/accounts: external/account/AccountReadController.java:23. AccountApi.readAccounts가 이미 호출한다. 실응답 accountId/accountNo → Account(readOnly:true), 샘플은 ID1/ID2 → Account(readOnly:false).
3. GET /api/customer/transfers/accounts/{id}/balance/copy 및 /balance: 기존 TransferController, AccountApi.readBalance가 출처/404 조건에 따라 사용한다. 기존 사본 정책과 원장 fallback을 무조건 변경하지 않는다.
4. GET /api/customer/transfers/accounts/{id}/history 및 원장 /entries: 기존 TransferController, AccountApi.readDeals가 이미 사용한다. 새 최근거래 API는 불필요하다.
5. home.dart:90~100은 accounts[0]을 입금/출금/이체 진입으로 전달한다. 따라서 샘플 모드면 ID1의 임시 Account가 전달되고 실조회 모드면 실제 응답 Account다. 계좌번호 문자열만 보고 실제 소유 계좌라고 판단해서는 안 된다.
6. api/transfer_api.dart:28~56의 send는 writesAllowed일 때 전달 Account.id로 prepare/submit한다. writesAllowed=false이고 readOnly/serverReads/!isExample이면 READ_ONLY, 순수 예시 상태면 Sample.send로만 동작한다. transfer_recovery.dart:30~37은 flag 외에도 HTTPS/명시적 루프백 조건을 검사한다. 샘플홈 증상만으로 운영 금융 POST가 실행됐다고 볼 수 없다.

### 소스·배포 및 이체 장애 구분

로컬 HEAD와 저장된 origin/main의 front/member-app 전체 diff는0이다. Sample/Session/API/관련 화면도 동일하다. origin/main을 fetch하지 않았고 배포 SHA·Flutter 빌드 define·브라우저 캐시/서비스워커 버전은 미확인이다. 현재 배포가 이 소스를 기본 옵션으로 빌드했다면 제보를 설명하지만 배포 산출물의 실제 값을 확정한 것은 아니다.

홈 샘플 표시는 높은 신뢰도의 원인 경로를 확보했다. 이체도 isExample=true에서는 serverTransfers가 항상false여서 실제 금융 전송이 비활성화될 수 있다. 그러나 실모드 전환 이후의 FDS/승인/비밀번호/Redis/mTLS/원장 오류는 별도다. 이름·샘플 표시 수정만으로 실제 이체가 해결됐거나 백엔드가 정상이라고 보고하지 않는다.

### 최소 수정안 — 승인 대기

- api/auth_api.dart와 api/member_api.dart: 실제 로그인 후 기존 readMyInfo로 이름을 설정하고 이전 계정 값은 폐기. 실패 시 샘플 이름 대신 오류/일반 인사, 서버 JWT·회원/만료 검증은 유지. 회원조회 실패를 로그인 성공/실패 어느 UX로 처리할지 일관되게 정한다.
- api/client.dart 및 배포 빌드 설정: 실배포의 샘플 선택을 방지하고 샘플은 명시적 개발/테스트 옵션으로 제한. 우선 IS_EXAMPLE=false/SERVER_READS=true로 기존 조회를 연결하는 빌드 계약을 확인한다. SERVER_TRANSFERS를 무조건 켜지 않는다. 거래 환경 검증·별도 승인 후 활성화한다.
- screens/home/home.dart: 기존 카드/레이아웃을 유지하면서 실제 회원명·보유계좌·빈 계좌의 개설 안내/빈 거래/오류를 표시하고 계정 전환 시 이전 데이터가 남지 않도록 한다. 실제 API 목록을 재사용하며 새 API는 만들지 않는다.
- api/account_api.dart: 현재 기존 API 연결이 있으므로 우선 수정 불필요. 실환경에서 샘플 불가 guard가 필요할 때만 최소 보완. 내정보 화면도 실제 API를 이미 쓰므로 원칙적으로 수정 불필요하다.
- 거래 진입부는 기존 실제 Account.id 전달을 유지한다. 입출금·이체 전체 재작성/가짜 ID를 실제 ID로 치환하는 임시 코드는 만들지 않는다.
- 관련 기존 Flutter 테스트에 실제 로그인 이름·신규 무계좌·실계좌와 빈 거래·API 실패 시 샘플 금지·로그아웃/타계정·전송flag 비활성화를 추가/보완한다. 현행 실제 거래 회귀는 환경 준비 후 별도 수행한다.

예상 범위는 Flutter 핵심3~4파일(auth_api/member_api/client/home), 필요한 기존 테스트와 실제 배포 빌드 설정이다. 기존 서버/DB 스키마 신규 구현은 이 화면 문제 해결에 필요하지 않다. 소스 보완 및 한정 테스트는 반나절 정도의 계획 범위이며 배포·실계좌 API 준비 여부에 따라 늘어날 수 있다.

다음에 팀원이 제공할 자료: 배포 Flutter 빌드 명령의 비밀값 없는 IS_EXAMPLE/SERVER_READS/SERVER_TRANSFERS 값, 배포 SHA/빌드 시각, 신규 회원 홈 진입 시 Network의 /me·/accounts·잔액·history 호출 여부와 상태만(Authorization/Cookie/실제 개인정보 제외). API 호출이 없으면 샘플 분기 근거가 강해지고, 실API가 호출된다면 응답/캐시·구버전 산출물을 분리 조사한다. 사용자 승인 전에는 위 수정 및 배포를 진행하지 않는다.

## 체크포인트와 결론

hyunmin/4c48978f91a3ef3d997bffcd1339161a658504ef, 시작 작업 트리 clean. 사용자에 따르면 문제 대상은 팀원이 배포한 https://3.36.149.255/login 이며 과거 로컬 오류와 현재 배포 장애가 같은 원인인지는 미확인이다. 이번에 배포 주소 호출·거래 재현·DB/Redis 접속·코드 수정·프로세스 종료·fetch·빌드·테스트를 하지 않았다.

현재 배포 장애의 단일 원인은 확정할 수 없다. 최근 HTTP 상태/업무 코드/request-id/서버 로그·배포 버전이 없기 때문이다. 다만 아래 코드상 발생 조건과 로컬 실행 장애 요인은 확인했다. 미확인이라는 이유로 분석을 생략한 것은 아니며 이후에는 해당 증거만 추가 대조하면 된다.

## 1. Git과 실행 환경 — 확인됨

- HEAD와 로컬 origin/hyunmin은 4c48978, 로컬 origin/main은 b8bf407. origin/main...HEAD 이력은 main 쪽44/HEAD 쪽22다. fetch하지 않았으므로 원격 최신 상태를 뜻하지 않는다.
- 두 ref 간 external/transfer, internal/ledger, front/member-app, ai-server/start.py, job_worker.py의 파일 내용 차이는 없다(git diff --quiet 종료0). 전체 팀 경로 차이는 rule 챗봇/직원 RuleHelper 등으로 제한된다. 이력 차이를 거래 코드 차이로 해석하지 않는다.
- 최근 관련 통합 cf66d5b(이체 FDS 사전 검사 및 거래 검증), 8db3cca(이체 오류수정) 등이 현재 로컬 코드에 포함된다. 배포 산출물에 포함됐는지는 별도 확인 필요.
- 리스닝: 기존 PostgreSQL5432/PID7360, 독립 PG15432/PID24440, credit-api18080/PID5024, credit-ai18000/PID25636, 고객14000/PID20764, 직원15173/PID3404. 기존 서버 기본8080/8081, AI8000, Redis6379에는 리스너가 확인되지 않았다. 다른 포트/원격 Redis/컨테이너·배포 상태는 이 결과만으로 단정하지 않는다.
- 다른 Java 두 프로세스는 VSCode Java 확장 경로다. 실행 중 credit Python 경로도 확인했다. 기존 서버 코드가 실행 중이라는 증거는 없다. 현재 집 PC와 배포 런타임 버전 비교는 불가능하다.
- 전용 credit 포트와 기존 기본 포트의 직접 충돌은 없다. 동일 PC의 CPU/메모리 공유는 있지만 장애를 일으켰다는 증거는 없다. 기본 PostgreSQL5432의 DB 이름/데이터는 조회하지 않았다.
- 로컬 front03*.log는 과거 컴파일/테스트 기록이다. 현재 배포 장애의 거래 로그로 사용할 수 없다.

## 2. 실제 금융 경로

공통 진입: TransferController /api/customer/transfers (JWT의 회원 및 ROLE_CUSTOMER 검증, :127 이후) → TransferService.validateCreate(:39) → 선택적 TransferExecution. 실행 Bean이 없으면 TRANSFER_STORE_NOT_READY 또는 CORE_NOT_CONNECTED로 거부한다. Flutter 실행 모드는 api/client.dart:15~26의 IS_EXAMPLE/SERVER_READS/SERVER_TRANSFERS/API_URL로 구분된다. 배포 웹의 빌드 당시 값은 미확인이다.

| 업무 | 서버1 처리 | 서버2 실행/결과 |
|---|---|---|
| 계좌·잔액·수취인 조회 | LedgerClient.accounts/recipient/balance | Redis LedgerQueue의 FIND_* → QueueWorker/각 Handler |
| 입금 | DB1 요청 예약 → 비밀번호/전송권한 → 암호화 SEND_MONEY | Redis → LedgerService.create → 소유권·계좌 비밀번호·입금 승인 대조 → DB2 원장/요청 링크 |
| 출금 | DB1 요청 예약 → 비밀번호/전송권한 → 암호화 SEND_MONEY | Redis → 출금 계좌 잠금·소유권·비밀번호·제한·잔액 검증 → DB2 원장/링크 |
| 이체 | preflight 예약·FDS → 전송권한 → LedgerTransferHttpClient.post | mTLS HTTPS /internal/ledger/transfers → LedgerService.create → 양 계좌 원장/링크 원자적 반영 |
| 세 거래의 완료 확인 | TransferExecution.submit → LedgerClient.readPosting → TransferJournal.complete | 실행 경로와 별개로 Redis FIND_POSTING으로 확정 원장을 조회한 후 DB1 사본/요청 완료 반영 |

LedgerClient:164~194는 이체만 HTTP로 분기한다. 따라서 이체 HTTPS가 성공해도 Redis 결과 조회 장애로 RESULT_UNCONFIRMED가 될 수 있다. 이를 원장 실패나 새 거래 허용으로 처리하면 안 된다.

DB2 LedgerService.create(:59)는 SERIALIZABLE/REQUIRES_NEW. 기존 requestNo 링크가 있으면 동일 내용·소유권을 확인해 기존 결과를 반환한다. 신규 요청은 계좌 인증 이후 원장/요청 링크를 같은 트랜잭션으로 기록하고 이체는 출금/입금 원장을 함께 처리한다. 계좌 인증의 실패 카운터는 별도 Redis 상태이므로 DB2 롤백만으로 잠금이 해제된다고 볼 수 없다.

DB1 TransferJournal reserve(:44)/claimDispatch(:112)/complete(:171)와 DB2는 분산 단일 트랜잭션이 아니다. DB2 성공 후 DB1 반영 실패는 TransferExecution:50~58에서 RESULT_UNCONFIRMED와 requestId/sqlState 로그로 남긴다. 기존 requestNo로 복구해야 한다. LedgerCopySync:31은 활성 시 서울 자정 배치이며 현재 로컬 properties에는 copy-sync.enabled=false다. 거래별 complete와 배치 사본 동기화는 다른 경로다. 실제 DB1·DB2 불일치를 조회한 것은 아니다.

## 3. 오류별 정확한 발생 조건과 판정

### DEPOSIT_NOT_APPROVED (서버2 403 → 서버1 동일 업무 오류)

LedgerService.verifyDeposit:253~265에서 LedgerDepositVerifier가 승인 채널을 반환하지 않으면 발생한다. JdbcEducationalDepositVerifier:12~36은 educational.enabled=true일 때 등록되며 32자리 소문자 hex 참조, 회원·계좌·금액, expires_at을 educational_deposit_approval의 해시와 대조한다. 공급자 자체가 없으면 LEDGER_NOT_READY로 구분된다. 승인 참조를 아무 문자열로 입력해도 입금할 수 있는 구조가 아니다. Flutter deposit_check.dart:47~72는 승인 참조를 입력/전달하지만 승인 발급 원본을 만드는 것은 아니다. 입력 길이 허용만으로 서버2 승인을 충족하지 않는다.

확인 필요: 당시 승인 공급자/승인 발급 절차, 참조 형식·일치 여부·만료·요청 재사용. 실제 참조·개인정보는 공유하지 않는다. 임의 INSERT로 승인을 만들거나 검증을 끄는 것은 수정안이 아니다.

### ACCOUNT_PASSWORD_LOCKED (423)

LedgerAccountAuthentication:50~52 기본 활성false/최대실패5회/잠금30분. verify:75~99의 Redis Lua BEGIN/FINISH가 잠금 상태2를 반환하면 발생한다. 비밀번호 대조는 DB2의 소유 계좌 BCrypt hash에 대해 수행된다. 실제 카운터·TTL·배포 설정을 읽지 않았으므로 잘못된 비밀번호/누적 호출/키 충돌 중 어느 것이 당시 원인인지 미확인이다. 반복 재현 자체가 잠금을 연장·유발할 수 있으므로 무작위 비밀번호 요청을 하지 않는다. 키 삭제/잠금해제 우회도 하지 않는다.

### UNRESOLVED_TRANSACTION

Flutter transfer_api.dart:41 및 transfer_recovery.dart:119~171에서 계좌의 기존 미확정 요청 또는 다른 draft가 있을 때 발생하는 클라이언트 오류다. HTTP 서버 오류라고 단정하지 않는다. RESULT_UNCONFIRMED(서버 원장 결과 불명확)와 구분하고 원 requestNo의 GET 결과·attempted/dispatch_stage를 연결해야 한다. 앱 저장값을 지워 없애면 이전 성공 거래의 재실행 위험이 있다.

### FDS_PENDING (503)

FdsClient:23~81: 300초 고정 시간창으로 jobId를 만들고 신규/QUEUED/RUNNING은 PENDING이다. 특히 demo-policy.enabled=false(기본)면 incidentService=null이므로 SUCCEEDED+정상 결과라도 :81에서 PENDING을 반환한다. 이것은 코드로 확인된 Fail-Closed 조건이며 운영에서 demo 플래그를 켜라는 권고가 아니다. 승인/소명 연결 경계가 준비됐는지 확인해야 한다. 실제 배포 값과 작업 결과가 없으므로 현재 배포 장애 원인으로 확정하지 않는다.

TransferExecution.preflight:34는 승인 만료까지15초 초과가 남아야 하고 Flutter transfer_check.dart:75~83은 PENDING일 때 최대20회 사전검사를 시도한다. 5분 창 끝/worker 지연/작업 상태에 따라 계속 보류될 수 있다. worker 미실행은 후보지만 아직 배포 Redis/worker heartbeat 증거가 없다.

## 4. Redis·mTLS 구성 계약

- LedgerQueue:24~27: stream:ledger / reply:<queueId> / result:<queueId>, 기본 대기5초. QueueWorker:35~40: group ledger-workers, 결과7일 보존. :64~91은 오래된 pending claim과 XREADGROUP, 결과/응답 저장 뒤 ACK·삭제 경로가 있다. Redis 큐ID와 업무 requestNo를 혼동하지 않는다.
- AI job queue는 위 원장 queue와 다른 경계다. job_worker.py는 ai:worker:heartbeat, lease30초/최대3회 및 fds 처리 경로를 사용한다. 로컬 start.py는 현재 API 라우터/uvicorn 진입이며 worker 자동기동을 완료했다고 가정하지 않는다. 과거 팀원 예정사항을 현재 코드와 혼동하지 않는다.
- TransferWriteConfiguration:79~102: write.enabled=true만으로 충분하지 않고 prerequisites-verified, AiJobs 활성, Redis TLS/peer FULL 검증, DB1 컬럼·권한·유일키를 검사한다. 초기 설정만 켜고 보안 검사를 우회하면 안 된다.
- LedgerTransferHttpClient:28~43: internal.url은 HTTPS, internal SSL bundle, connect2초/request5초, redirect 금지. 서버2 SecurityConfig:22~58: 전용 경로 + secure request + 검증된 클라이언트 인증서 CN external-server, 서버 TLS client-auth need. 서버 인증서 SAN/호스트·만료·CA·클라이언트 keypair 모두 맞아야 한다.
- 현재 로컬 properties 기본8080/8081, Redis6379, DB ddl-auto=none. 일부 인증/접속 비밀값이 있는 로컬 설정은 내용 출력하지 않았다. 실제 배포의 환경변수/외부 설정 우선순위와 같다고 볼 수 없다.

## 5. 기존 데이터를 변경하지 않는 로컬 준비

중요: ddl-auto=none만으로 전체 앱 기동이 읽기 전용이 되지 않는다. ChannelDefaults.run:29~59 → ChannelService.saveDefaults:122는 시작 시 기본 채널 INSERT를 시도한다. MarketRequestWorker도 설정 시 공유 큐를 소비하고 MarketScheduler/소명 작업이 실행된다. 따라서 현재 DB/Redis 주소를 둔 채 bootRun을 실행하는 명령은 이번 분석에서 제공·실행하지 않는다. read-only 계정만으로 정상 쓰기 검증이 되는 것도 아니다.

필요 조건: 승인된 별도 로컬 DB1/DB2 사본/fixture(실제 개인정보 제외), 쓰기/소비 가능한 별도 Redis와 TLS·CA, 서버2 인증서(SAN에 로컬 접속 호스트 포함)/서버1 client CN, JWT 테스트 계정, 신규 쓰기/계좌인증/승인 공급자 및 모델/Worker 설정. 기존 저장소의 내부 테스트 진입점은 일반 배포 JAR와 다르다. internal-server/src/test/ledger-local/run.py는 임시 클러스터/DB 생성과 DDL·금융 거래·트리거 시험을 하므로 읽기 전용 분석 명령이 아니며 이번에 실행하지 않았다. 새 환경 준비·실행은 별도 승인 후 결정한다.

Windows CMD에서 지금 가능한 비밀값 없는 확인:

```cmd
cd /d C:\Users\pjoo6\regular-project-2
git status --short
git rev-parse HEAD
git rev-parse origin/main
git rev-list --left-right --count origin/main...HEAD
git diff --name-only origin/main HEAD -- external-server internal-server ai-server front
netstat -ano | findstr LISTENING
java -version
if exist C:\fink-certs\ca.crt (echo CA_FILE_PRESENT) else (echo CA_FILE_MISSING)
```

netstat 결과를 공유할 때 관련 포트만 전달한다. set/env 전체 출력·application.properties 전체 공유·브라우저 Authorization/Cookie 복사·인증서 private key 출력은 하지 않는다. 서버 기동 전에는 외부 설정 파일을 저장소 밖/이미 제외된 로컬 경로에 준비하고 대상 DB/Redis/시작 작업의 격리를 검토받아야 한다.

## 6. 조건부 최소 수정 계획 — 아직 승인/구현하지 않음

| 확인된 장애 조건 | 최소 대상/방법 | DB 스키마 | 검증 |
|---|---|---|---|
| 배포 환경에서 flag/worker/연결 누락 | 우선 배포 설정·worker 가동 계약만 수정 검토. 소스 변경 불필요할 수도 있음 | 보통 불필요, 현 상태 확인 필요 | 마스킹 설정/같은 jobId 상태/heartbeat/사전검사 |
| 승인 발급 경로 없이 입금 UI만 활성 | deposit_amount.dart/deposit_check.dart, LedgerDepositVerifier 구현·발급 경계 연결 또는 준비 전 안내. 검증 제거 금지 | 기존 승인 테이블 충족 시 불필요; 새 공급자 계약은 별도 설계 | 유효/만료/타회원/금액 불일치/중복 승인 |
| 계좌 비밀번호 입력/재시도 중복으로 잠금 | Flutter 비밀번호 화면·transfer_recovery.dart 및 LedgerAccountAuthentication 관련 범위만 증거 후 변경 | 일반적으로 불필요 | 실패 횟수/동시 요청/잠금 TTL/정상 비밀번호 |
| PENDING 승인 정책 미구성/시간창 경계 | FdsClient, TransferExecution, transfer_check.dart. 실제 IncidentService 정책 계약 후 검토; demo 플래그를 운영 해법으로 삼지 않음 | 필요한 기존 incident/job 계약 확인 후 판정 | pending→normal/held, 만료15초/창 전환, worker 지연 |
| DB2 성공 후 결과 조회/DB1 사본 실패 | LedgerClient/TransferExecution/TransferJournal/복구 UI의 해당 단계만 | 기존 링크/unique 계약 충족 시 보통 불필요 | 응답 유실/DB1 커밋 실패/동일키 복구·중복 방지 |

설정 누락이면 팀원 거래 소스 수정 없이 해결될 수 있다. 코드 수정은 각 소유 팀원에게 해당 경계·정책·검증 결과를 공유하고 승인 후 진행한다. 대략 설정/로그 대조30~60분, 격리 환경 준비 반나절 이상, 한정 코드 수정·관련 검증 반나절~1일 수준의 계획 범위이며 인증서/배포 권한/실제 증거에 따라 달라진다. 원인 확정 전 작업 시간 보장은 불가능하다.

## 7. 다음에 필요한 증거와 중단 지점

사용자가 추가 확보할 최소 자료: (1) 배포 빌드 SHA/배포시각 또는 실행 JAR 식별 해시, (2) 실패 동작과 최근 시각/시간대·HTTP 상태·업무 코드·X-Request-Id, (3) 같은 request-id의 서버1 로그와 서버2 원장 수신/응답 여부, (4) 팀원이 확인한 write/store/account-auth/transfer-mtls/demo-policy 활성 여부(비밀값 제외), (5) 관련 jobId의 상태·완료 시각·worker heartbeat 및 원장 queue pending/응답 존재 여부. 실제 요청 JSON의 비밀번호/계좌번호/개인정보/토큰을 보내지 않는다. Redis 큐 payload나 DB 전체 dump는 필요 없다.

기존 DB/Redis 조회가 필요하면 팀원·사용자가 승인한 읽기 전용 범위와 접속 환경을 먼저 확정한다. 운영에서 신규 POST 거래로 재현하지 말고 기존 실패 요청의 관측 증거를 우선한다. 이번 단계는 원인 후보·확인 조건·수정 계획까지 종료하며 실제 수정과 최종 여신 통합은 미착수다. 새 증거가 오면 위 표의 해당 단계만 추가 분석하고 전체 저장소를 재조사하지 않는다.
