# 여신 확장 진행 기록

## FINAL RUNTIME — 실제 로컬 서비스 실행 완료 체크포인트

기존37개 변경을 보존했다. 사용자가 pgAdmin에서5432에는 postgres/study_indexer만 존재한다고 확인했고 study_indexer는 졸업작품으로 절대 변경 금지다. Windows PostgreSQL18 서비스·데이터 C:/Program Files/PostgreSQL/18/data·포트5432는 메타데이터로 확인했지만 기존 Fink 앱 설정의 인증은 거부됐다. 관리자 암호 추측/초기화/권한 변경 없이 중단했으며5432의 DB 목록·내용을 직접 조회했다고 주장하지 않는다.

사용자의 추가 신규 환경 승인에 따라 별도15433·`.local/bank-runtime/pg18` 클러스터와 새 DB1 fink_service, DB2 fink_bank_isolated_34e62152efa6423db8ddc330bcd1ba28 및 비관리자 앱 역할을 구성했다. 기존 named-pipe initdb/DPAPI 도구 재사용. 원래5432·study_indexer·credit15432를 초기화/수정하지 않았다. 팀 초기화 SQL은 새 DB에서만 사용하며 데이터는 기존 팀 SQL의 합성 seed이고 실제 고객 데이터가 아니다.

DB2 원본 init.sql 끝의 고정 fink_ledger DB명으로 첫 생성 트랜잭션이 전체 롤백됐다. 원본 파일은 변경하지 않고 메모리에서 DB 식별자만 새 guard 대상명으로 지정해 재실행 성공: member10000/profile12000/account10000/ledger439067/restriction10000. DPAPI custom dump 백업→이번 작업에서 만든 별도 복원 DB의 실제 복원/동일 건수 검증→그 복원 DB만 제거했다. 원본 guard를 그대로 유지한 credit-funding.sql과 ledger-transfer-write.sql 적용 및 목적별 CREDIT_APPROVAL/BANK_AUTH/BANK_RESULT 키 provisioning 완료. 원장/계좌 건수 보존, 기존10000계좌 lifecycle backfill0·UNKNOWN 유지, 신규 개설 트리거 활성, 앱 signing_key SELECT 및 승인 INSERT 차단. 여신 쪽 빈 키 테이블에도 새로운 로컬 검증/승인 키만 추가했으며 계약·원장·예약은 변경하지 않았다.

MemuraiDeveloper4.1.7 공식 NuGet 배포를 `.local/tools`에만 압축 해제하고 Janea Systems Authenticode Valid를 확인했다. MSI/관리자/서비스/방화벽/PATH/WSL/Docker 변경 없음.127.0.0.1:16379·별도`.local/bank-redis`·AOF·암호 ACL·DPAPI 구성, 실제 authenticated PING 성공/무인증 거부/실행 PID 일치 확인. 공유6379 미접속. 실계좌 PIN 실패 횟수/잠금 기능의 성공을 이 PING 검사로 대신하지 않는다.

DB1 팀 init2.sql 완료: account10000/ledger429067/restriction10000/transfer359600/employee14/credential2/device2. DB1 사본은 원본 SQL의 완료 거래 필터대로 초기 예치금10000행을 제외하므로 DB2 ledger439067과 다르다. 새 DB1도 별도 DPAPI custom dump·실제 임시 복원 DB의 건수 검증 후 transfer-write.sql 적용, 기존 seed 보존을 확인했다. DB1/DB2 초기화의 병행 작업이 상태 파일의 오래된 스냅샷을 기록한 것을 실제 DB/키 개수·백업 증거로 병합했으며 SQL/키를 반복 적용하지 않았다. 앱 두 역할의 실제 접속/관리자 플래그 모두false 확인. 새 은행 DB3는 현재 Spring/금융 AI에 직접 필요한 연결이 없어 생성하지 않았다.

현재 실행: 실제 AI18000 readiness200, Credit18080 mTLS401(주체 미인증 정상), 기존 고객4000·직원5173 HTTP200. 은행2는 새15433/16379/개발 mTLS18444로 기동해 실제 상태 조회200/lifecycle UNKNOWN/frozen false를 확인했다. 잘못된 서비스CN403·인증서 없음 TLS거부. 은행1은 HTTP8080+HTTPS/mTLS18443 기동 성공. CSRF200, 무인증 고객/직원 여신401, HTTP 내부 경로401. 실제 credit 인증서→서버1→새 Redis Queue→실제 은행2/JDBC snapshot200, source FINK_LIVE·계좌UNKNOWN·실제 seed 사건/소명 RESTRICTED·실제 연락처 버전 결합 확인. 이 검증은 서비스/DB/Redis/mTLS에 Mock을 사용하지 않았으며 조회 데이터만 팀 합성 seed다. 기존 사용자 로그인/실제 금융 실행 성공을 뜻하지 않는다. 금융 Worker는 계속false.

새 Git 제외 bank1.local.properties/bank2.local.properties는 별도 mTLS·환경변수 비밀·validate/자동SQL초기화never·SMS비활성·실제 기존 인증 정책 유지 설정이다. 비밀은 DPAPI로 보호하고 앱에는 전용 역할만 전달한다. AWS 자격/metadata 검색도 분리해 운영 키를 사용하지 않는다. 운영 SMS키를 복사하지 않았다. 문자 API의 비활성 local guard 외 기존 인증·PC·KYC·FDS 정책 변경 없음. 실제 은행/JWT/CSRF가 기동하는 것을 확인했고 기존 테스트 전체를 재실행하지 않았다.

최소 운영 결함 보완: 기존 SmsSender는 키 없이 외부 송신을 확실히 금지하는 설정이 없었다. sms.enabled 기본true를 유지하고 이 로컬 실행만 false로 지정해 회원가입/직원/기기/여신 SMS를 발송 객체 생성 전부터 차단했다. OTP를 성공시키지 않으며 기존 SEND_FAILED로 거절한다. 관련 테스트3건(SmsSenderTest1/CreditAgreementSmsIntegrationTest2) 및 서버1 bootJar 성공. 추가 변경 SmsSender.java/SmsSenderTest.java 외 기존 구현 재작성 없음.

최종 여신 보존 점검: 계약182/분개325/분개행686, FINK 계약/신청 binding0·HELD0. 새 은행 seed가 기존 TEST 계약/분석으로 위장 연결되지 않음을 확인했다. 최초37개 보존+SMS guard/source test2개로 전체39개(신규16/수정23/삭제0). 정확한 경로는 FILES.md 최상단. 실제 Chrome 현재 진입 화면은 `.local/runtime-ui/`이며 별도 API fixture 없이 캡처했다. 이전 `.local/phase095-ui/`의 상품/활성/거래/분석/심사 캡처는 HTTP fixture 검사 자료로 구분한다.

다음 재개: 모든 서비스를 사용자를 위해 유지한다. `.local/runtime-processes.json`, `.local/bank-runtime/state.json`으로 실제 PID/대상/SQL 완료를 확인하고 초기화·키 provisioning·서버 시작을 중복 실행하지 않는다. 정확한 재시작 CMD는 FRONTEND_RUN.md 최상단이다. 기존5432/study_indexer 및 원래 credit15432를 중단하지 않는다. 실제 SMS0·자금 실행0·Git 변경 명령0. 새 환경은 배포 계정의 복사본이 아니며 실제 등록/직원·기기 OTP, 신뢰된 PC 인증 경로, 새 계좌 KYC는 별도 준비/승인 전 완료되지 않는다. 기존 FDS V2 서버8000도 미기동이며 금융 AI로 대체하지 않았다. 금융 Worker는 허용된 새 계좌·PIN·약정·인출 자격까지 검증된 뒤에만 별도 활성화한다.

## PHASE 09-5 FINAL — 최종 체크포인트 (아래 과거 기록보다 우선)

기준 hyunmin/eb74c141068c26d23aa0a0a6680229abdb2203c6, 기존 미커밋16개를 보존하고 기존 Fink 고객 Flutter·직원 React에 여신 화면을 실제 인증/API 경계로 연결했다. 신규 기능·공급 한도·신청 시간·AI 재학습·AWS·Git 변경 명령은 수행하지 않았다. 별도 앱/로그인/demo runner는 추가하지 않았다.

### 실제 완료

- V028: 승인된127.0.0.1:15432/fink_credit_dev·전용 데이터 디렉터리·표식·역할을 재검증하고 V001~V027 체크섬 확인 → DPAPI custom archive 백업 → 별도 임시 클러스터 실제 복원 확인 → 기존 Flyway 실행기로 적용했다. 성공28개/소스 체크섬 일치. 계약182/분개325/분개행686/party228/분석24, 전체 차변86157112·대변86156932, HELD0을 보존했다. 기존 NONPOSTED18건의180원 차이는 과거 검증 자료이며 확정 원장 양쪽86155132 일치 상태를 바꾸지 않았다. 공통 party FK·미검증 제약0·disabled trigger0·앱 superuser/createrole/createdb/replication/bypassrls false 확인. 증거 `.local/phase095-final-v028.json`, `.local/phase095-final-postcheck.json`; 백업은 json에 명시한 database/backups DPAPI 파일. 기존 데이터 삭제·초기화0.
- 고객 기존 홈 메뉴 → CustomPainter 분홍 카드/금색 코인 상품 소개 → 실제 보유 계좌/희망 한도/납부일 신청 → 상태별 심사/약정·SMS·활성화. 실제 승인 조건을 표시하며 고객에게 UUID 입력을 받지 않는다. 기존 Session/authEpoch/Go/Frame/로고/색/폰트를 재사용한다. 없는 Material 아이콘 폰트는 기존 CustomPainter AppIcon으로 대체했다.
- ACTIVE 대시보드에 실제 한도/원금/가용/금리/누적 계산 이자/확정 청구·미납/납부일/만기를 표시한다. 누적 계산 이자는 daily_interest의 실제 합계이며 현재 채무/예상 청구와 다르다. 계산 이력이 없으면 null→미확정, 차기 미확정 청구를0원으로 만들지 않는다.
- 인출/일반 상환 전용 화면·금액 키패드·빠른 입력·서버의 충당 조건 확인·계좌 PIN·처리/결과 화면. 회원별 requestKey를 첫 POST 전에 영속 저장하고 operationId로 복구한다. command는 서버 원본 그대로 인증에 전달하고 PIN/OTP/JWT/command는 복구 저장소에 넣지 않는다. UNKNOWN/REVIEW_REQUIRED는 성공/확정 실패로 만들지 않으며 새 키로 대체하지 않는다. 완료 후 실제 계약·계좌/내역을 다시 조회한다. 회원 전환·지연 응답 격리, 중복 클릭 차단.
- 이자/청구/납부/거래/금리 이력, 자동 출금 약정/PENDING 재확인/철회, 별도 추가 차입 동의·철회, 연장 신청/승인 조건/동의/목적 OTP/적용, 종료 요청·정산 상태, AI 요청/결과/이력·실제 추이·이력 부족/현재 연체/null 점수 처리 연결.
- 직원 기존 StaffLayout/사이드바·쿠키·axios·CSRF 안에 신청 필터/심사/추천/승인·반려/이력, 계약·청구/이용/금리/연장 상세·팀장 연장 심사/확인 복구 연결. 예시 직원 데이터 fallback 없음. 서버가 확인한 CREDIT_APPROVER를 사용하며 체험 직원/사원 권한은 서버 경계를 유지한다.
- 최소 백엔드 보완: 계약 조회의 실제 연결 계좌/적용 금리/누적 계산 이자, 자동 납부 동의 조회, 직원 계약 상세 section, 분석 JSON 직렬화와 서버1 고정 허용 목록만 확장했다. 기존 금융/인증/FDS 정책 및 기존 서버2/은행SQL은 변경하지 않았다.
- 기존 도구의 `analysis_demo.py ai`는 모델 서비스만, `pg_runtime.py bridge`는 실제 fink-bridge API만 실행한다. TEST load/observe/계정 생성 없음. DPAPI/child env와 mTLS를 재사용하며 Worker는 기본 false. 두 명령의 실제 기동/AI Readiness·credit mTLS 인증 차단을 확인하고 해당 자체 서버만 종료했다. 정확한 준비 조건·CMD는 FRONTEND_RUN.md 최상단 참조.

### 최종 실행 검증

| 검증 | 결과 / 구분 |
|---|---|
| Flutter analyze | 전체 문제0 |
| 관련 Flutter test | credit_integration_test/home_service/transfer_recovery/transfer_pending/transfer_authentication: **88통과/실패0**, 신규 여신13 포함 |
| 기존 이중 클릭 테스트 | transfer_pending_test의 서버 미설정 fixture가 과거 예시 기본값에 의존해 실패한 원인을 명시적 RefreshQueries fixture로 최소 수정. 원래1회 화면 이동 assertion 유지·운영 코드 변경 없음 |
| Flutter Web Release | IS_EXAMPLE=false/SERVER_READS=true/SERVER_TRANSFERS=true, --no-web-resources-cdn 실제 빌드 성공. 기존 flutter run -d web-server --release 명령의4000 기동·HTTP200도 확인하고 q로 자체 실행만 종료 |
| React build | VITE_SERVER_LOGIN=true npm.cmd run build 성공. bundle 크기 경고만 존재 |
| Chrome 실제 화면 | node --test 두 suite 통과. 기존 고객 PIN 로그인→상품/활성 대시보드→서버 command/PIN→미확정→완료 복구→AI INSUFFICIENT, 직원 기존 세션/CSRF→심사/계약/연장/확인 복구를 클릭했다. **HTTP 응답은 테스트 fixture이며 실회원·실계좌 거래 검증 아님** |
| 실제 격리 금융/분석 통합 | test_bank_boundary.py Python7메서드 통과. 실제 세 Spring·mTLS·임시 은행/여신 PostgreSQL·FastAPI, 은행 Java14·credit JVM 재시작 전후 각1·서버1client1. 중첩 suite 합산 금지. 회원/직원DB·PIN/FDS/SMS 공급자는 fixture. 최신 금융 A~G/재시작 검증 보존·직원 상세200/고객403 추가 |
| credit-api test bootJar | **90통과/18조건부skip/실패0**, bootJar 성공. 위 실제 native 검증과 별개 |
| 서버1 credit/security test bootJar | FINK_LOCAL_TLS_DIR 지정, **32통과/4조건부skip/실패0**, bootJar 성공. 실제 dual listener/mTLS와 기존 JWT·쿠키·CSRF 경계 포함 |

실패/해결 기록도 보존: Flutter Chrome DDC test runner는 iframe JS loader 정지로 완료되지 않아 성공으로 기록하지 않았다. 실제 Release 앱+Chrome Playwright로 별도 렌더링 검증했다. Windows Python 정적 서버가 canvaskit.js를 text/plain으로 보내던 테스트 인프라 오류는 테스트 안 MIME 매핑을 바로잡았고 실제 앱 보안/금융 조건을 완화하지 않았다. 최종 DB 읽기 점검의 reservation.state 오기는 실제 status로 고쳐 재조회했으며 실패 SELECT는 롤백되고 데이터 변경은 없었다. `.local/phase095-ui/`의 product/active/pending/insufficient/staff 스크린샷과 결과 JSON은 Git 제외다.

### 남은 실제 실행 차단 조건 / 사용자 검증

기존 은행 DB1/DB2/DB3·Redis의 안전한 로컬 대상이 미확정이고 기존 Windows PostgreSQL 디렉터리는 독립 환경 증거가 아니어서 접속하지 않았다. 기존 Redis 실행기 없음. 공유6379/팀DB를 사용하거나 Docker/WSL/관리자 설치를 하지 않았다. 은행 로컬 스키마·역할·guard·백업/복원·분리 키 provisioning·실제 Redis PIN 및 기존 가입/기기/직원 인증이 필요하다. V028은 더 이상 차단 조건이 아니다. 실제 SMS0회, 송신은 비활성·별도 승인 대상이며 약정 OTP 미구성 시 활성화는 차단된다. 실제 로그인·계좌 개설부터 금융/연장/자동 납부까지의 사용자 브라우저 전체 시나리오와 교차 탭/여러 기기 복구는 미검증이다. AI 모델/전처리/순서/최소60일·INSUFFICIENT 정책 보존, 실제 Redis 연동 및 Python3.12 미검증. DB1 FDS 관측과 DB2 실행 사이의 분산 경쟁은 기존 잔여 위험으로 유지한다.

다음 실행: FRONTEND_RUN.md의 기존 서비스용 CMD를 사용하고 은행 로컬 대상/설정·Redis·키 준비 후 Worker만 명시적으로 활성화한다. 실패/미확정 금융 예약을 강제 해제하지 않는다. 기존16개를 포함한 전체 변경은 신규15·수정22·삭제0=37개이며 FILES.md 최상단에 정확한 경로를 기록했다. git diff --check, 신규 포함 UTF-8 strict/공백/개인키 패턴·실제 DPAPI 비밀값의 소스 미포함 검사 통과. 개인키/백업/빌드/node_modules/스크린샷은 Git 제외다. 기존 V001~V027/init.sql/은행 credit-funding.sql/모델·배포는 보존, Git 스테이징·커밋·푸시0. 별도 사용자 검증 단계에 자동 착수하지 않는다.

## PHASE 09-5 A~E 실행 체크포인트

최종 상태: **A 완료 / B 조사 완료·은행 적용 및 Redis 준비 보류 / C 구현·격리 실제 통신 검증 완료 / D 구현·실제 모델 연결 검증 완료, 개발DB V028 적용 대기 / E 최신 API·UI 연결 조건 정리 완료**. 새로운 시연기/로그인/UI는 만들지 않았다. 전체 실제 회원·직원/운영 FDS/PIN/은행DB 통합 완료를 의미하지 않는다.

최종 검증 결과:

- 승인 개발DB V022~V027: 실제 Flyway 성공27개·체크섬 일치·계약182/분개325/분개행686/합계/HELD0 보존. 신규 포함 모든 credit 제약 validated, disabled trigger0, 앱 superuser/createrole/createdb/replication/bypassrls false. V028 이력0개를 확인했다.
- 새 임시 V001~V028: 기존 경계와 추가 분석 party/실제 draw_count/미관측 cash null/타회원 거부 포함96검사 통과. `.local/phase095-analysis-source.json`.
- 실제 서버1·은행·credit Spring/mTLS·두 임시 DB·기존 FastAPI를 연결한 Python native7메서드 통과. 내부 은행 Java14건과 credit beforeRestart/afterRestart 각1건·서버1 client1건 통과. HTTP8080 기존 고객 JWT 접근200·내부경로401, 기존 금융 정상/자동 납부/응답 유실/JVM재시작 검증을 포함한다. 신규 FINK 요청은 실제 모델의 SUCCEEDED+INSUFFICIENT/score=null/model_version 결과를 저장·조회했고 동일키 job_id 유지, 타인403을 확인했다. 회원/직원DB·PIN/FDS/OTP 전달은 fixture이며 네트워크/TLS/원장/Booking/FastAPI는 실제다.
- 새 로컬 인증서의 실제 dual-listener Java 테스트: HTTPS 올바른 fink-credit200, 다른 서비스CN401, 인증서없음/잘못된CA handshake 거부, HTTP 내부401, HTTP 고객JWT200. 서버1 관련 전체32통과·4조건부skip·실패0, bootJar 성공. 실제 인증서 테스트는 FINK_LOCAL_TLS_DIR=.local/fink-tls 환경을 명시하여 실행했으며 일반 운영 서버/DB를 기동하지 않았다.
- credit 최종 전체 Java90통과·18조건부skip·실패0, bootJar 성공. 조건부 PG/mTLS 클래스는 위 native에서 별도 실행했으므로 중첩 수치를 합산하지 않는다. 기존 전체 PostgreSQL194건은 변경 영향이 없는 과거 성공 근거로 재사용했고 이번에 다시 실행하지 않았다. FastAPI 모델 재학습/평가 반복 없음.

실제 통신 증거 `.local/phase094-cluster-6b65add4d54240729e38baefc7836a2a/bank-results.json`, bank-junit.xml, bank-tls/credit-live-beforeRestart-junit.xml 및 afterRestart-junit.xml. 이 XML의 beforeRestart에는 실제 분석 결과/소유권 검증이 포함된다. 최종 보존된 bank-results의 scope 문구는 이전 경계 형식이고 상세 실제 AI/HTTP 범위는 해당 테스트 메서드와 이 기록을 함께 확인한다. 모든 자체 테스트 PG/서버/AI는 종료했고 원래 실행 중이던 개발PostgreSQL은 유지했다.

전체 변경 신규4·수정12·삭제0=16개는 FILES.md 최상단에 기록했다. git diff --check/UTF-8 strict/문서목록 일치·개인키/DPAPI백업 제외·스테이징0 검사 통과. 기존 V001~V027·은행 credit-funding.sql/init.sql·Flutter/React·기존 AI/FDS/배포/루트gitignore 변경0. HEAD eb74c141 유지. 다음 실제 실행 차단 조건은 **은행DB 대상·SQL/역할/키 적용 승인, 실제 Redis/PIN, V028 개발DB 적용 승인, 실제 로그인·직원DB·SMS 검증**이다. 서버1/서버2 일반 기동은 시작 INSERT·Worker가 있어 승인된 로컬 격리를 확인하기 전 실행하지 않는다. UI 통합 시 localhost가IPv6로 해석되는 프록시는 loopback HTTP127.0.0.1:8080으로 명시하는 설정을 함께 검토한다.

기준 hyunmin/eb74c141068c26d23aa0a0a6680229abdb2203c6 clean에서 시작. 승인된 독립15432/fink_credit_dev·credit-extension-dev-v1 표식·runtime/pg18·전용 역할 및 V001~V021 Flyway checksum 일치를 확인했다. 계약182/분개325/분개행686, pending funding0/HELD0. 기존 NONPOSTED18개로 전체 차대변 합계에180원 차이가 있지만 확정 원장은 양쪽86155132원으로 일치하며 기존 검증 자료를 수정하지 않았다.

DPAPI custom archive 백업을 `.local/phase095-backup.json`에 기록한 database/backups 파일로 보존했다. 새 랜덤 포트 임시 클러스터에 실제 pg_restore 후 기존 건수와 Flyway21개를 확인하고 임시 클러스터만 종료했다. 이후 기존 pg_runtime.py migrate로 개발DB V022~V027 적용 성공. 27개 이력/원본 checksum·계약/원장 건수·전체합계·HELD0 보존 및 앱의 private key SELECT/booking INSERT 권한 차단 확인. 증거 `.local/phase095-preflight.json`, `.local/phase095-backup.json`, `.local/phase095-after.json`, 기존 sanitized flyway 로그. 팀 DB/Redis 접근 및 초기화 없음.

C는 기존 브라우저8080을 보존하는 opt-in 루프백 HTTP 보조 connector+기본 HTTPS/mTLS primary 구성과 HTTP 내부경로 차단을 구현/검증 중이다. 기존 인증서 PowerShell 도구는 PC execution policy로 실행 거부되어 정책을 변경하지 않았다. 이미 검증한 OpenSSL 발급 방식으로 Git 제외 `.local/fink-tls`에 새 로컬CA/server1/server2/credit client/server 인증서를 생성하고 체인을 검증했다. 운영 인증서를 읽거나 변경하지 않았다.

D의 실제 장애 원인: 기존 analysis_job 회원FK와 집계가 TEST 전용이다. V028 초안으로 공통 party FK와 FINK 확정 booking의 실제 거래 건수/금액/이자 충당/기간별 미납·연체 집계를 연결하고 기존 JWT→서버1→mTLS 고객 분석 요청/결과 API를 구현했다. V028 개발DB 적용은 승인 범위 밖이라 미적용. 외부 은행 전체 현금흐름 원본이 현재 snapshot에 없어 cash_in/out을 null로 보존한다. 기존 모델의 결측값 처리·특징 순서·최소60일 정책을 그대로 재사용한다. 새 모델/재학습/가짜 입력은 없다. 전체 은행 현금흐름이 없는 한계를 context.scope에 표시하고 실제 이력 부족 고객은 모델의 INSUFFICIENT/score=null을 저장·조회한다. local-demo API/Basic이나 TEST 회원·예금을 FINK 고객에 연결하지 않는다.

실행 중 확인: 기존 Python3.15 모델 synthetic-cashflow-v1/logistic이 실제 FastAPI18000에서 Readiness UP/LOCAL_DIRECT_ONLY, 인증된 /v1/model 조회 성공. 이 단독 검증은 자체 AI 프로세스만 종료했다. 최신 임시 V001~V028 SQL96검사 통과. 실제 세 Spring+은행/credit PG+mTLS+HTTP8080 및 모델 분석 저장/소유권 검증은 최종 실행 중이다. 먼저 실시한 실제 dual listener+세 금융 서비스 검사도 통과했고, 별도 로컬 인증서 native test에서 인증서없음/잘못된CN/잘못된CA 및 HTTP 내부접근을 차단했다. 이력 부족을 서버에서 일률 실패시키던 중간 코드는 제거하고 기존 모델의 null/중앙값 전처리를 보존했다.

B 결과: 설치된 PostgreSQL Windows 서비스의 registry상 data 경로는 C:/Program Files/PostgreSQL/18/data다. 이 경로의 팀 프로젝트 DB가 로컬 전용 검증 데이터라는 증거가 없으므로5432 DB1/DB2/DB3에 접속하지 않았다. CIM 조회는 OS 권한 거부, registry 읽기로 경로만 확인했다. Redis/docker 실행 명령은 발견되지 않았고 WSL 실행 파일 존재만으로 Linux 환경이 준비됐다고 판단하지 않았다. 공유6379/16380 접속·소비·설치/관리자 변경 없음. 실제 PIN/Redis 검증은 미구성 상태다.

다음 승인 경계: 로컬 은행 대상DB의 별도 식별표식/데이터 성격/백업/실행 역할 확정 후 별도 적용본(SQL guard는 정확한 loopback/DB/port/marker/owner 및 기존 스키마 지문을 검사; 원본 임시 guard 제거 금지) 승인. 기존 역할 fink_ledger_app과의 일치 및 최소 SELECT/제한 EXECUTE만 검증하고 key 읽기·직접 승인INSERT/DDL 권한은 금지한다. 신규 lifecycle/authorization/delegation/result/leg/mandate 표와 account INSERT/credential 변경 트리거가 대상이며 기존 계좌 ACTIVE backfill0. 실제 계좌 개설로 만든 신규 계좌에서 시작할 수 있지만 DB2 적용 전에는 실행하지 않는다. 운영 키는 복사하지 않고 승인/인증/결과/연락처/OTP 키를 목적별 provisioning해야 한다. 은행 SQL·init.sql 변경/실행 없음.

SMS는 아직0회. 최소 성공 시나리오의 예정량은 이미 가입·기기 등록된 고객 기준 직원 로그인1회+고객 약정1회=2회이며, 신규 회원 인증/별도 기기 인증이 필요하면 단계별1회씩, 연장 시연은1회 추가다. 재발송/실패 없이 단계당1회라는 계획 수치이며 실제 발송 승인·수신자·계정 상태 확인 전 확정 발송량이 아니다. UI는 디자인 시안 및 별도 변경 승인 이후 기존 Session.authEpoch/Client와 직원 쿠키·CSRF를 재사용한다. 현재 Flutter/React·AWS·팀DB·공유Redis·실SMS·AI재학습·Git 변경 명령은 실행하지 않았다.

최소 로컬 통신 설정(실제 은행DB/Redis 격리 승인 전 일반 서버를 기동하는 명령이 아님): 서버1 primary HTTPS18443/loopback, `server.ssl.enabled=true`, `server.ssl.client-auth=need`, `server.ssl.bundle=credit-local-platform`, `credit.local-http.enabled=true`, `server.forward-headers-strategy=none`; bundle은 .local/fink-tls/platform-server.crt/key와 ca.crt를 사용한다. 브라우저 프록시는 기존 http://localhost:8080, credit.platform.url은 https://127.0.0.1:18443이다. 서버1 internal client bundle은 새 로컬 server1.crt/key, 서버2는 server2.crt/key, credit 서버는 credit-server.crt/key, credit backchannel client는 credit-client.crt/key를 같은 로컬CA로 검증한다. 운영 인증서·CA와 섞지 않는다. credit는 fink-bridge 단일profile/18080/SSLneed/인프라·DBenabled, worker는 의존성 준비 전 비활성을 유지한다. analysis는 direct-local과 기존 FastAPI 서비스 토큰을 자식 env로 전달하며 금융 transaction과 분리한다. 전체 서비스를 한꺼번에 켜는 기존 analysis_demo run은 TEST load/observe/launch가 있어 실제 FINK 실행에 재사용하지 않는다. 독립 PostgreSQL 관리·FastAPI launch 함수·기존 Gradle jar/CLI만 재사용한다.

검증 중 발견한 실패도 보존: 최초 connector 컴파일은 Boot4 API 이름 변경(addAdditionalConnectors)으로 수정했다. PowerShell 인증서 스크립트는 execution policy 거부여서 OS정책을 변경하지 않고 직접 OpenSSL 방식으로 발급했다. 새 DB 환경이 Gradle test 입력으로 추적되지 않아 UP-TO-DATE 처리되고 새 증거 XML이 없었던 실행은 실패로 기록했으며, native 격리 호출에 --rerun-tasks를 명시하여 실제 실행을 강제했다. 기대값/조건부skip으로 금융 테스트를 통과시키지 않았다.

## G-2/G-3/H 최종 통합 결과 — 최신 체크포인트

이 항목이 아래 과거 부분 완료 기록보다 우선한다. hyunmin/1a4fb385003f402ccf89ad01d8bf7582556910cd와 기존 미커밋35개를 보존했다. V022~V027은 새 임시 PostgreSQL에만 적용했고 개발15432/팀DB에는 적용하지 않았다. 실제 예약 서명 명령, FinkBankBooking, 현재 lease를 검증하는 동일 금융 트랜잭션의 분개·원금·충당·예약 소비·CREDIT_COMMITTED, FinanceJobs FINK 분기, 실제 계좌 출금 약정과 별도 추가 차입 동의, 연장·최종 종료 및 확인된 은행 결과만의 팀장 복구 경로를 구현했다.

최신 새 임시 credit DB 검증: V001~V027 경계/금융92검사 통과, 기존 금융 pytest194통과·2deselect·실패0. 이를 함께 실행한 최상위93검사는 기존 회귀 실행 성공1건을 포함하므로 합산하지 않는다. 기존194건의 기대값은 변경하지 않았다. 두 제외 항목은 개발15432/Flyway 실행에 종속되며 임시 SQL 적용을 Flyway 이력 검증으로 표현하지 않는다. 증거는 `.local/phase094g-final-credit-regression.json`, `.local/phase094g-final-credit-regression.xml`이다.

연장 후에는 기존 자동 출금 약정을 해제하고 새 조건·기간으로 계좌 인증과 동의를 다시 받아야 한다. 종료 요청은 원금0만으로 완료하지 않고 종료일 이자·최종 청구와 채무0을 확인한 뒤 처리한다. REVIEW_REQUIRED 복구는 실제 은행 조회 결과의 서명/원본 결합이 확인된 성공에만 허용하고, 은행 POST 재전송이나 미확정 예약 해제를 제공하지 않는다. 실제 Redis/PIN/실회원 로그인·직원DB·FDS 원본·실SMS·운영 인증서 검증은 이 격리 환경과 구분한다. 일일 공급 한도·신청 시간 기능은 추가하지 않았다.

완료 판정: **G-2 구현·격리 통합 완료 / G-3 구현·격리 통합 완료 / H 격리 검증 완료, 운영 환경 검증은 미완료**. 실제 세 Spring 서버1·은행·credit, 격리 CA/mTLS, 같은 임시 클러스터 안의 서로 다른 은행/여신 DB를 사용했다. credit JVM은 은행 성공·응답 유실 이후 실제 종료/재시작했다. 기존 운영 서비스는 종료하지 않았으며 이번 테스트의 PG/서버/자식 프로세스만 종료했다. 회원/직원/프로필/FDS·소명 공급자와 은행 PIN 검증기는 명시적 fixture/Mock이고, HTTP·TLS·인증 필터·SQL·원장·여신 Booking은 실제 코드다. 실제 기존 로그인·팀 직원 DB·Redis 비밀번호 실패 횟수/잠금·운영 FDS·실SMS는 검증하지 않았다.

| 검증 | 실제 결과 |
|---|---|
| 정상 인출/상환 | 은행300000→800000→600000, credit 원금0→500000→300000, 가용500000→700000. 양쪽 SQL/원장 참조/예약 소비 확인 |
| 이자 우선 일반 상환 | 추가 출금100000 중 연체10000·일반20000·원금70000. 원금230000, 이자 미납0. 이후 전액 원금 상환 후에도 ACTIVE 유지, 종료 요청은 최종 정산 대기 |
| 자동 A | 현금100000→70000, 납부30000, 원금 증가0, 미납0 |
| 자동 B | 현금10000→0, 납부10000, 원금 증가0, 미납20000 |
| 자동 C | 별도 대출 입금20000+이자 출금30000, 은행0, credit 원금20000·미납0. 은행2legs와 credit 대출/납부2분개 확인 |
| D 제한 | 동결·UNKNOWN·CLOSED 신청/실행 차단, 철회 후 신규 자동 출금 차단. 계좌 인증수단 변경 후 옛 위임/약정 거부. FDS·소명 제한은 별도 SQL/Mock 경계 검사이며 실제 FDS 호출 아님 |
| E 로컬 실패 | 은행 성공 후 credit UPDATE 실패 주입: 분개/채무/예약 소비 rollback, REMOTE_CONFIRMED/HELD 유지. 장애 제거 후 은행 재출금 없이 동일 증거로 기장 |
| F 재시작 | 은행 성공 응답을 테스트에서 유실, REMOTE_UNKNOWN/미납 유지. 실제 credit JVM 재시작 후 같은 요청번호 조회·기장·대사. FinanceJobs 재실행 시 분개/출금 중복0 |
| G 수동/자동 경합 | 별도 연결의 실제 HTTP 수동 상환과 AUTO 예약 경합: 공통 채무 예약1건만 성공, 나머지409. 잔여 채무만 후속 납부, 음수 미납/원금·중복 소멸0 |
| 은행 기존 거래와 경합 | 일반 출금/이체와 상환의 잔액 초과 방지, 일반 입금+여신 인출 SERIALIZABLE 경합 후 같은 원래 요청번호로 양쪽 결과 유지. 동결 배타 advisory lock과 여신 실행 충돌 및 동결 후 신규 기장0 |
| 내부 fencing/권한 | 만료·대체 token으로 Booking 차단, 직접 원금/단독 기장·승인 INSERT/위조 서명 차단. 실제 잘못된 client CN·서버 CA 거부 |
| 연장·종료·복구 | 실제 HTTP 팀장 연장→조건 동의→목적 OTP fixture→APPLIED, 새 자동 출금 약정 재인증. 최종 종료 SQL은 종료일 이자/청구 전 거부·정산 후 CLOSED. 3회 로컬 실패 후 REVIEW_REQUIRED는 팀장만 은행 조회/서명 확인으로1회 복구, 사원403 |
| AI 독립성 | AI 서버를 실행하지 않은 전체 금융 경로가 성공. 기존 분석 SQL 회귀 포함; 이번에 AI 재학습/신규 FINK 분석 기능을 추가하지 않음 |

최종 테스트 명령과 개수(중첩 suite는 합산하지 않음):

- credit-api: `gradlew.bat --gradle-user-home ..\.cache\gradle --no-daemon --offline test bootJar` → **90통과/18조건부skip/실패0**, bootJar 성공. 실제 PG/플랫폼 mTLS/새 재시작 테스트는 해당 환경 변수가 없는 기본 실행에서 skip이며 아래 격리 실행과 구분한다.
- 서버1: `gradlew.bat --gradle-user-home ..\credit-extension\.cache\gradle --no-daemon --offline test --tests external.credit.* --tests external.security.* bootJar` → **28통과/4조건부skip/실패0**, bootJar 성공. 기존 JWT·직원 쿠키·CSRF/권한 경계 포함.
- 서버2: 같은 옵션의 `test --tests internal.ledger.* --tests internal.account.* --tests internal.member.* bootJar` → **27통과/31조건부skip/실패0**, bootJar 성공. 실제 PG suite는 아래 독립 실행에서 검증했다.
- database: `.venv\Scripts\python.exe -B -m unittest discover -s tests -p test_bank_boundary.py -v` → **Python7메서드 통과**. 내부 실제 은행 Java14건 및 credit beforeRestart/afterRestart 각1건·서버1 client1건 통과/skip0/실패0. 실제 서버1 coordinator가 위 credit 두 실행을 포함한다. 전용 격리 CA/키만 사용했다.
- 새 임시 credit DB: 기존 `phase094b_full_check.main(max_version=27,extra=...,include_http=False)` 안에서 `tests/live_funding_cases.run`과 기존11개 금융 pytest 모듈을 실행 → 위92검사+194통과. 전체 회귀는 단계별 반복하지 않고 최종1회 수행했다.

실제 통신 증거: `.local/phase094-cluster-33d40e03cd004e76b84adf07f8f08e79/bank-results.json`, `bank-junit.xml`, `server1-client-junit.xml`, `bank-tls/credit-live-beforeRestart-junit.xml`, `bank-tls/credit-live-afterRestart-junit.xml`, 해당 로그. 산출물은 Git 제외다. 테스트는 기대값을 완화하지 않았다. 새 금융 원본 등록 후 lookup이 실행 전 NOT_EXECUTED와 UNKNOWN을 구분하지 못했던 실제 연결 결함을 수정했다. 최초 POST는 PREPARED에 한정하고 전송 전 REMOTE_UNKNOWN commit/이후 조회 우선 정책은 유지한다.

남은 운영 조건: (1) 개발 DB V022~V027의 별도 백업·적용 승인, (2) 실제 DB2 sidecar/제한 함수/키 provisioning 적용 승인 및 실제 운영 역할 권한 검토, (3) 기존 계좌 lifecycle의 공식 backfill/해지 원본 정책, (4) 격리 Redis 기반 실제 PIN 잠금·운영 회원/직원DB/FDS 원본/SMS 공급자 검증. 은행 SQL은 여전히 임시 DB 전용 guard를 유지하므로 팀 DB에 그대로 실행하지 않는다. 계좌 존재를 ACTIVE로 추정하지 않는다. DB1 제한 조회와 DB2 실행 사이 경쟁, 약정 철회와 진행 중 원격 실행의 분산 순서는 남아 있다. 이미 확정된 거래는 조회/복구만 하고 되돌리지 않는다. 은행 결과조차 미확정인 REVIEW_REQUIRED의 예약은 자동 해제하지 않는다. 신규 원격 거래가 확정적으로 미실행임을 증명하는 취소·예약 해제 정책은 별도 운영 결정 대상으로 유지한다. 이번 작업에서 개발/팀 DB·Redis·AWS·실SMS·실자금·Flutter/React·AI 소스·V001~V021·루트 gitignore는 변경하지 않았다.

최종 전체 신규25·수정26·삭제0=51개는 FILES.md 최상단과 일치한다. 기존35개 변경을 보존하고 새 범위16개 파일을 더했다. Git staged0, 커밋/푸시/병합/브랜치 변경 없음. 다음 단계는 위 운영 의존성 및 DB 적용 승인 후 실제 환경 검증이며, 프론트엔드에는 API_SPEC.md의 비동기 intent 상태·영속 요청번호·충당/복구 응답을 연결해야 한다. 이번 단계에서 프론트 수정이나 공급 한도/신청 시간 기능은 진행하지 않았다.

## G-2/G-3/H 계속 구현 체크포인트

기존35개 변경을 보존하고 V024/V025를 추가했다(개발 DB 미적용). 새 임시 PostgreSQL에서 기존 경계와 실제 FINK 활성화·원금·이자 우선 충당·AUTO A/B/C·예약 소비·Booking 내부 fencing·로컬 실패 rollback/동일 결과 재기장까지62검사 통과. 은행 확정 결과는 이 SQL 단계에서 명시적 서명 fixture다. V019 보호는 삭제하지 않고 private transaction-bound OLD/NEW row image가 일치하는 활성화/기장 함수만 허용하도록 대체했다. TEST 원장 트리거 본문은 유지했다.

실제 FinkBankBooking/고객 금융 Controller·서버1 승인/약정/철회·스케줄러 경로를 연결했고, 실제 3개 Spring/mTLS/양 DB 및 credit JVM 재시작 검증을 기존 테스트 도구 안에서 구성 중이다. 일일 대출 공급 한도·신청 시간 기능은 추가하지 않았다. 금융/권한 테스트 기대값은 완화하지 않는다. 기존 경계 fixture의 전역 no-activation 검사는 그 원래 fixture ID 전체에 그대로 적용하고, 승인된 새 활성화 시나리오는 별도 UUID 자료로 분리했다. 현재 Java 재검증 및 실제 3서비스 검증 전이므로 전체 완료로 보지 않는다.

## PHASE 09-4G-2/G-3/H 승인 후 구현 — 재개 가능한 현재 지점

2026-12-27 최종 체크포인트: **G-2 부분 완료 / G-3 부분 완료 / H 부분 완료**. 기준 HEAD 및 기존 변경을 유지했다. 현재 신규15·수정20·삭제0, 전체35개 목록은 FILES.md 최상단이다. 개발 DB V022/V023·팀 DB SQL 적용 없음. 새로운 추가 승인이 필요한 것이 아니라 아래 미완료 구현이 남은 상태다. 다음 작업에서도 이미 승인된 범위를 다시 질문하지 않고 이어간다.

이번 재개에서 추가 확인·보완한 내용:

- 기존 11개 변경을 보존하고 은행 SQL 변수/컬럼 충돌 수정 상태를 확인했다. 신규 계좌 INSERT/rollback과 ACTIVE 생성 원자성, 실제 password_hash 변경 시 credential UUID 교체, 기존 credential/위조 서명/직접 INSERT 차단을 검증했다. 기존 계좌 backfill은0건이다.
- 실제 서버1 CreditFundingClient → HTTPS/mTLS → 은행 Spring Controller/Service/JPA/JDBC → 새 임시 PostgreSQL 지급·조회·재전송 성공. 은행 원장 300000→800000→600000 및 영속 부모/하위 요청번호 확인. 계좌 PIN/Redis·credit 승인 원본·기존 직원 DB는 명시적 fixture/Mock이며 실제 기존 로그인/팀 계좌 검증이 아니다.
- 은행 결과 전용 BANK_RESULT 키와 proof를 추가했다. 결과 INSERT와 같은 미커밋 트랜잭션에서는 proof를 발급하지 않으며 commit 이후 조회에서 실제 HMAC 일치를 검증했다. V023은 현재 lease를 계약→intent 잠금 순서로 검사해 서명 결과를 불변 수신한다. **이는 Booking/금융 기장이 아니며 원금·청구·예약 소비를 변경하지 않는다.** 미확정 예약은 HELD로 유지한다. FencedBooking 포트/프로토콜 검사도 추가했으나 실제 Booking 내부의 금융 commit 구현은 미완료다.
- 직원 체험 계정 정책/직원 조회 Bean 누락까지 fail-closed 처리. 고객 계좌 인증 요청 DTO의 toString은 비밀번호·본문을 노출하지 않는다. 연락처 proof는 실제 회원 profile version과 서버1 HMAC에 결합하며 OTP 검증 전 최신 proof를 재조회한다.

최종 실행 결과 (서로 포함 관계가 있으므로 테스트 수를 합산하지 않는다):

| 명령/대상 | 결과 | 범위/한계 |
|---|---|---|
| credit-api `gradlew.bat --gradle-user-home ..\.cache\gradle --no-daemon --offline test bootJar` | 90통과·16조건부skip·실패0, bootJar 성공 | 실제 PG 조건부 Java는 이 실행에서 미구성; native PG 검증은 아래 별도 |
| 서버1 `gradlew.bat --gradle-user-home ..\credit-extension\.cache\gradle --no-daemon --offline test --tests external.credit.* --tests external.security.* bootJar` | 28통과·3조건부skip·실패0, bootJar 성공 | 실제 SecurityConfig/JWT·직원 쿠키/CSRF 경계, DB/일부 통신 fixture |
| 서버2 같은 Gradle 옵션 `test --tests internal.ledger.* --tests internal.account.* --tests internal.member.* bootJar` | 27통과·28조건부skip·실패0, bootJar 성공 | 조건부 실제 은행 테스트는 아래 별도 실행 |
| database `.venv\Scripts\python.exe -B -m unittest discover -s tests -p test_bank_boundary.py -v` | 7메서드 통과·실패0 | 그중1개가 실제 Spring 은행11건 및 별도 서버1 실제 client1건을 실행. 실제 PG/mTLS, source/PIN 인증 fixture |
| 새 임시 credit 클러스터 V001~V023 직접 SQL + 기존 pytest 회귀 | 경계68검사와 금융 회귀194건 통과, 실패0. 최상위69검사는 회귀 실행 성공1개를 포함 | 15432/Flyway 실행 종속2건은 명시적 deselect. 실제 Flyway 이력 검증/개발 DB migration 아님 |

마지막 회귀 실행은 기존 `phase094b_full_check.main(max_version=23,extra=...,include_http=False)` 안에서 `phase094cd_check.extra` 및 기존 tests/test_postgres·contracts·drawdown·repayment·workflow·interest·billing·finance_payment·finance_lifecycle·analysis·fink_identity.py를 실행했다. `pytest -q -k "not test_server_identity_and_flyway_history and not test_wrong_target_flyway_is_rejected_before_connection" -p no:cacheprovider`로 개발 대상 강제 실행을 제외했다. 기존 test 함수/기대값은 변경하지 않았다. 최초194건 중2실패는 임시 클러스터의 TEMP 권한 미제한과 Flyway 권한 검사 관계 부재 때문이었다. 새 임시 DB에서 실제 role hardening을 맞추고 **버전/성공 행이 없는 빈 권한 fixture**를 제공한 뒤194건 모두 통과했다. 이를 실제 Flyway 실행으로 보고하지 않는다.

증거: `.local/phase094g-credit-regression.xml`, `.local/phase094g-credit-regression.json`, `.local/phase094-cluster-58c0a562cc0645b18f7c829726dc4ee2/bank-results.json` 및 bank/server1-client JUnit·로그. private context가 생성한 PG/Spring/자식 테스트 프로세스는 정상 종료했고 기존 서비스는 종료/재시작하지 않았다.

은행 자동 납부 검증: A 현금100000→70000/출금30000/차입0, B 현금10000→0/출금10000/차입0, C 현금10000+별도 입금20000→출금30000/잔액0/차입20000을 **은행 측 실제 원장**에서 확인했다. 철회/동결의 신규 출금 거부와 성공 결과 복구, 중복 AUTO의 부모1건/하위2건, 기존 출금·이체와 상환의 SERIALIZABLE 경합을 확인했다. **credit 원금20000 증가·청구 미납20000·E/F의 은행 성공 후 credit 복구·G 동일 채무 충당 경합은 아직 검증하지 않았다.** 기존 TEST 금융 엔진의194건 통과가 실제 FINK 자동 납부 통합을 의미하지 않는다.

재개 우선순위: (1) 실제 계약 활성화 조건과 V019 보호를 대체하는 V024 이후 제한 함수, (2) 실제 credit 예약/불변 충당 원본에서 서명 명령 생성 및 approvalHash 결합, (3) Bank/Booking 구현과 **같은 로컬 금융 트랜잭션**의 lease/분개/채무/예약 소비/CREDIT_COMMITTED, (4) 서버1 고객 mandate 설정·철회, (5) FinanceJobs TEST/FINK 분기·공통 채무 예약·자동 출금과 회복, (6) 실제 양쪽 DB 정상 시나리오 및 E~G/재시작·대사 통합. 기존 V019 ACTIVE 차단과 미구성 Bank/Booking/Worker 차단을 그대로 유지했다. 승인된 일반 상환의 이자 우선 정책을 원금 전용 V021 REPAY로 우회하지 않는다. 기존 FinanceJobs·이자/청구/연체/만기/연장 및 AI 구현은 변경하지 않았다.

실제 Redis/PIN 잠금·실회원 로그인/직원 DB·실SMS·운영/개발 DB 새 migration·실계좌 자금·AWS·Flutter/React는 미실행/미수정이다. 기존 FDS V2의 실제 제한과 Shadow는 혼합하지 않았고 DB1 관측과 DB2 실행 사이 분산 경쟁은 남아 있다. Git diff --check/UTF-8/전체35개 목록 일치·산출물 제외 검사를 통과했고 staged0이다.

기준 hyunmin/1a4fb385003f402ccf89ad01d8bf7582556910cd, 시작 clean·중단 직전11개 구현 보존. 인증 위임 SQL 변수/컬럼 충돌은 이미 credential 인수로 수정돼 있었고 기본 PG6검사를 재사용했다. 중단 원인은 jjwt0.12.6 오프라인 캐시 부재와 크레딧 승인 검토 실패였다. 충전 후 프로젝트 전용 캐시에 의존성을 확보해 빌드·검증을 재개했다. 팀 DB/공유Redis·운영 설정·AWS·실SMS·Git 변경 명령 없음.

현재 완료한 하위 구성요소:

- 은행 신규 credit-funding.sql: 새 INSERT 트리거로 계좌 개설과 같은 트랜잭션에서 ACTIVE/credential UUID 생성, 기존 계좌 backfill0. 실제 password_hash 변경 시 credential version 갱신. 승인/위임/약정/부모 결과/별도 입출금 leg 표와 제한 함수·GRANT. 원본 서명 key registry는 앱 읽기/직접 INSERT 차단. CREDIT_APPROVAL과 BANK_AUTH 키를 분리하고 canonical HMAC을 DB에서 검증한다. mTLS로 전달됐다는 이유만으로 임의 승인 본문을 허용하지 않는다. 키는 실제 운영 키가 아닌 격리 난수 fixture만 사용했다.
- 은행 전용 Service/Controller: 최초 실행은 승인·5분 이내 계좌 위임·현재 credential/lifecycle·탈퇴·동결을 검사하고, 기존 LedgerService/RequestStore와 같은 SERIALIZABLE 트랜잭션에 실제 원장·링크·위임 소비·성공 결과를 확정한다. 부모30자 requestNo 유지, child CI/CD30자는 operation으로 결정·영속 저장. 일반 입출금/이체 create 경로 검증은 보존한다. 이미 성공한 결과 조회/재전송은 credential 변경·약정 철회 후에도 원본 성공을 반환한다.
- 은행 AUTO_INTEREST: 현금 우선/부분 납부/서명된 차입 한도/60초 미만 관측 조건을 적용해 같은 은행 트랜잭션에서 별도 입금·출금 leg를 남긴다. 목적 제한 mandate는 계좌 인증과 계약 기간/회당 상한/조건 버전/credential에 결합하고 철회·만료를 검사한다. INTEREST_CREDIT_V1의 실제 credit 동의 검증·차입 예약은 아직 credit 쪽 연결 전이므로 운영 완료가 아니다.
- 서버1 고정 funding 중계와 계좌 인증 요청: 실제 고객 JWT 주체·credit identity UUID·계약 소유 조회를 거치며 내부 실행/조회는 전용 X509 경로만 허용. 기본 비활성·lazy client로 기존 기동 보존. 실제 은행 lifecycle을 선택적으로 조회하며 미구성 시 UNKNOWN 유지. 현재 직원 DB/사번을 기존 EmployeeRepository로 읽고 DemoAccount.isListed 체험 계정은 여신 권한을 거부한다. 기존 직원 로그인/감사 정책은 변경하지 않는다.
- 연락처 증거: 실제 ProfileEntity.version을 ProfileResponse/MyInfoResponse에 추가하고 기존5인자 생성자 유지. 서버1 contactVersion은 별도 설정 HMAC key로 회원·profileVersion·전화번호에 결합한다. 미설정/증거 없음은 null 및 fail-closed. V022로 OTP contact_version을 한 번만 바인딩하고, 검증 시 현재 연락처 증거와 비교한다. 실제 SMS 미발송. 개발 DB V022 미적용.

실행한 검증과 정확한 범위:

- `database/.venv/Scripts/python.exe -B -m unittest discover -s tests -p test_bank_boundary.py -v`를 database 경로에서 실행: 새 랜덤 포트/DB fink_bank_isolated_UUID에만 bank SQL 적용. Python6개 보안/lifecycle 검사와 조건부 실제 Spring Java 은행 검사를 묶는다. 마지막 결과는 .local/phase094-cluster-*/bank-java-test.log 및 internal-server JUnit XML로 확인한다. 실제 은행 기본 300000→800000→600000, 중복/조회복구, 자동 납부 A/B/C, 철회/동결, 기존 출금/이체와 상환 경합·자동 납부 중복을 검증했다. 계좌 인증 및 입금 승인/credit 서명 근거는 **명시적 fixture/Mock**이며 실제 Redis/PIN 또는 실제 credit reservation 증명이 아니다.
- 같은 테스트의 실제 HTTPS/mTLS: 잘못된 client CN 거부, 잘못된 서버 CA 신뢰 거부, 올바른 서버1 인증서로 은행 Controller/JPA/PG 성공. 별도 external-server 조건부 JUnit을 실제 은행 서버가 살아 있는 동안 실행하여 **실제 CreditFundingClient** 지급·조회·재전송·소유 계좌 상태200을 확인했다. SSL bundle 생성만 mock이고 실제 TLS 검증은 켜져 있다. 운영 인증서·로그인·팀 DB는 사용하지 않았다.
- `phase094cd_check.py`: 새 임시 credit DB 전체 V001~V022 **61검사 통과**, 기존 보호+연락처 타회원/재바인딩 차단. 최초 contact 바인딩 실패는 delivery 컬럼명 오타였으며 delivery_state로 수정하고 재검증했다. V001~V021 원본 수정0.
- credit Java 전체/bootJar 성공. 서버1 관련 회귀/bootJar 성공 후 직원 demo 차단 및 연락처 필드를 추가했으므로 최종 재검증 결과를 후속 기록으로 남긴다. 초기 은행 SQL 변수 충돌/CASE 파서 오류, fixture Controller 누락, 상태 조회 권한 실패는 수정 후 통과했으며 테스트 삭제·완화하지 않았다.

**전체 G-2/G-3/H는 아직 미완료**다. 다음 작업은 (1) V023 이후 실제 FINK 활성화와 불변 원장 보호를 만족하는 예약/영속 충당·서명 명령 생성, (2) 실제 Bank/Booking 및 Booking 트랜잭션 내부 fencing/은행 성공 후 credit 실패 복구, (3) FinanceJobs의 TEST/FINK 자금 분기와 공통 이자/청구·미납/연체·만기·연장 연결이다. 현재 FinkFundingConfiguration의 미구성 Bank/Booking과 V019 ACTIVE 차단을 그대로 유지했다. 은행 단독 성공을 실제 FINK 계약의 원금·청구 충당 성공으로 보고하지 않는다. 자동 납부 A/B/C는 은행 측 검증만 완료, E/F의 credit 복구·G의 동일 채무 이중 충당 및 전체 생애주기 연결은 남아 있다.

재개 시 현재 변경을 보존하고 .local 테스트 로그/위 체크포인트를 사용한다. 새로운 데모 실행기/로그인 화면을 만들지 않았다. bank SQL은 격리 DB 이름/루프백/15432제외 guard가 있는 초안이며 팀 DB 적용 승인이 아니다. 운영 승인 키·mandate·실제 PIN 검증을 fixture로 대체해서 켜지 않는다. 개발 DB migration/팀 DB·Redis/실자금/실SMS·배포·Git 작업은 금지 상태를 유지한다.

## PHASE 09-4G-1 — 실제 원장 변경 승인 경계

추가 통합 요구 반영: PHASE05 FinanceJobs·이자/청구/납부/연체/만기/연장을 보존하고 실제 FINK 자동 이자 납부도 필수 합격 기준으로 추가했다. 기존 pay_finance는 독립 customer_account 잔액을 쓰며 INTEREST_CREDIT_V1 동의는 은행 자동 출금 mandate가 아님을 확인했다. 별도 출금 약정과 차입 동의, 현금 우선/부분 납부, 이자용 차입의 DB2 입금·출금 및 credit 분개 원자성/분산 복구, 스케줄러 영속 키·전일 UNKNOWN 보호·미납 전환 검증을 PHASE094G_LEDGER_PLAN.md 9절에 기록했다. 추가 서버2 파일·DB2 mandate/납부 결과 및 API/GRANT는 승인 대기다. 실제 은행 자동 출금 미구현·미검증, 이번에 코드/DB/테스트를 변경·실행하지 않았다.

기준 hyunmin/6569ea5ea79eedb35042c1180ca57dceb8159ca3 clean, 저장된 origin/hyunmin0/0 확인(fetch 없음). 기존 E/F는 커밋된 상태로 보존했다. 실제 LedgerService/Repository/요청 매핑/계좌 인증/보안 및 서버1 TLS 호출, V021/Worker/Repository를 집중 확인했다. 기존 lockDebit는 공유 advisory 동결 잠금이며 배타 잔액 행 잠금이 아니다. V021 REPAY는 전체 금액=원금 감소 조건이므로 이자 우선 일반 상환에 그대로 연결할 수 없다. 추가 기장 함수의 lease 검증은 기장 전에 같은 트랜잭션 안에서 필요하다.

정확한 파일/신규 API/DB2 sidecar·GRANT/서버1 경유 mTLS/은행 및 여신 트랜잭션/일반 상환·연락처·체험 직원·계좌 상태 gap/격리 검증 합격 기준은 [PHASE094G_LEDGER_PLAN.md](PHASE094G_LEDGER_PLAN.md)에 작성했다. Bank/Booking의 wire contract와 로컬 원자적 함수 준비 범위를 확정했고 미승인 endpoint나 Mock 성공 Bean은 추가하지 않았다. 서버2/DB2/서버1/credit 운영 코드 및 migration 미변경, DB·Redis 접속·서비스 실행/중지·새 테스트/빌드·Git 변경 명령 없음. 이번 변경은 문서3개뿐이다. 실제 정상 금융 시나리오 미실행, G-2/H 미완료. 다음은 G-1 파일·DDL·계좌 lifecycle/인증 위임 및 상환 충당 경합 계약 승인 후 구현이다.

## PHASE 09-4E~H — 최신 main 병합 후 체크포인트

최종 서버1 검증: `gradlew.bat --gradle-user-home ..\credit-extension\.cache\gradle --no-daemon --offline test --tests external.credit.* --tests external.security.* bootJar` 성공. 26항목 중24통과/2조건부skip/실패0. 새 X5093개·SMS2개 포함. credit은 `gradlew.bat --gradle-user-home ..\.cache\gradle --no-daemon --offline test bootJar`, PostgreSQL은 기존 `phase094cd_check.py`를 실행했다. 실제 서버1 backchannel TLS/실회원 로그인·팀DB·SMS 제공자·실제 자금은 실행하지 않았다. 소스 변경은 FILES.md의11개뿐이며 Git diff --check 통과, staged0. 실제 미완료 상태를 유지하고 승인 경계에서 보고한다.

시작 hyunmin/9b3ff0732ea1fc5d6366f1336135d9786535a6e4, clean 확인. main f6fd995 병합의 FdsClient는 실제 V2 결과로 HIGH/소명 사건을 반영하며 ShadowJobs.offer는 별도 기록/연구 작업이다. ShadowHistory는 완료 거래90일 조회/비식별화이며 여신 차단 기준으로 쓰지 않았다. 직원 로그인/로그아웃 감사와 체험 계정 정책은 미수정. 고객 AuthApi는 Client DI·회원 조회·authEpoch/실패 Session.clear를 유지하고 Session.deviceUuid(DEVICE_UUID 포함)를 사용한다. DB2 init.sql은 회원 코드 보정 SQL을 포함하지만 실행하지 않았다.

09-4E 완료: 127.0.0.1:15432/fink_credit_dev/전용 데이터 경로/표식 확인, V001~V017 Flyway CRC 일치, 진행중 요청0. 기존 NONPOSTED 분개18개는 과거 검증 기록으로 보존하고 강제 확정/삭제하지 않았다. pg_dump custom archive를 메모리에서 작성하고 pg_restore --list/DPAPI 복호화 바이트 일치를 검증했다. 실제 복원 실행은 미실행이다. 암호화 백업 database/backups/before-v018-v021-20261227-131537.dump.dpapi, 사전 기록 .local/phase094e-before.json. 최신 jar migration 원본 일치 후 기존 pg_runtime.py migrate 실행, V018~V021 성공. 계약182/분개325/분개행686/미확정18 보존 확인. 기존 팀 DB/Redis 접근 없음.

09-4F 부분 완료: 서버1 고정 backchannel GET /internal/credit-platform/customers/{member}, POST /internal/credit-platform/agreements/sms를 추가했다. 별도 SecurityFilterChain은 서버 SSL client-auth=need/bundle 및 인증서 CN=fink-credit만 허용하고 브라우저 JWT/쿠키/임의 헤더로 내부 권한을 얻지 못한다. 응답 오류는 기존 SecurityErrorHandler의 {code,message}다. 기존 고객 JWT/직원 쿠키·CSRF/현재 DB 팀장 검증은 변경하지 않았다. 신청별 terms/consents/otp challenges/verify를 기존 허용 목록 프록시에 연결했다. SmsSender.sendCreditAgreement는 기존 비노출 발송 경로를 사용하며 실제 발송은 credit.platform.sms-enabled 기본false로 차단한다. 등록 전화번호는 서버의 FIND_PROFILE로만 조회하고 사용자 지정 수신자는 받지 않는다. Mock SmsSender만 검증했으며 실제 유료 문자 미발송이다.

회원 탈퇴는 서버2 MemberService.findNowProfile의 최신 withdrawn 검사에서 실패하여 snapshot이 거부된다. 그러나 AccountSummary/AccountEntity에는 계좌 lifecycle/해지 원본이 없어 UNKNOWN을 유지한다. 정상이라고 추정하지 않았으므로 실제 신청/승인/OTP/ACTIVE 성공 통합은 차단된다. 가입 OTP3분/재전송30초와 여신 OTP5분/30초/실패5회는 목적별 기존 정책이며 임의 통일하지 않았다. 실제 연락처 변경의 검증 근거와 체험 직원 식별/운영 승인 차단 경계는 후속 확인 대상이다.

09-4G 승인 대기: 서버2/DB2 미변경. LedgerService.create는 REQUIRES_NEW/SERIALIZABLE, LedgerAccountAuthentication의 비밀번호/Redis 잠금, LedgerDepositVerifier의 승인 원본을 요구한다. readRequest/readPosting은 회원·계좌·30자 요청번호 기반 조회다. V021 영속30자 CF번호/예약/lease/UNKNOWN 조회 우선 구조는 유지하며 실제 Bank/Booking 미구성으로 지급 성공을 반환하지 않는다. 기존 일반 입금을 여신으로 위장하거나 직접 원장 DML을 하지 않았다. 서버2의 신뢰 계좌 lifecycle 조회, 여신 전용 승인/계좌 인증 위임/영속 DB2 요청 매핑/기장 결과 조회가 추가 승인 대상이다.

09-4H 부분: credit Java 전체104항목 중88통과/16조건부skip/실패0, bootJar 성공. 새 임시 PG 전체 V001~V021 기존 도구58검사 통과. 서버1 기존 경계/보안과 신규 X509·SMS Mock 검증 수행(최종 결과는 아래 후속 기록). 최초 신규 X509 fixture2실패는 mock certificate.getSubjectDN 누락이며 fixture만 보완해 해당3테스트 통과했다. 실제 TLS handshake는 이번 새 서버1 backchannel에서 미검증이며 X509 MockMvc를 실제 mTLS로 표현하지 않는다. 이전 단계 TLS 성공 기록과 구분한다.

Flutter analyze0. 관련4파일 테스트56통과/3실패/skip0. 실패는 account_read_screens_test.dart의 M20 입금/출금/이체 선택계좌 검증이며 대표186행 state.account가 null이라 Account cast 실패를 재현했다. 회원/AuthApi/홈 관련 테스트 통과와 별개이며 이체 장애 해결을 주장하지 않는다. 승인 범위 밖 Flutter 코드/테스트를 변경하지 않았다. 전체 원래 금융 HTTP/운영 로그인/팀DB/FDS/SMS/실자금/정상 자금 예시 검증은 미실행이다.

다음: 기존 서버2 계좌 상태 원본과 전용 금융 경로/DB2 sidecar 승인, 실회원/직원 격리 환경 및 등록 연락처 검증 정책, Flutter 3실패 별도 수정 승인을 받아야 한다. 개발DB는 이제 V021이므로 재개 시 V018~V021을 수정/초기화하지 않는다. 새 데모 실행기/시연 서버/AI 재학습/프론트 수정/Git 변경 명령 없음. 기존 실행기/테스트만 재사용했다.

## 외출 중 연속 작업 — 09-4C/09-4D/09-5 독립 범위

최종 체크포인트: `hyunmin/1eaa2e2`, 전체 신규34·수정17·삭제0=51개(09-4B의17개 포함). [FILES.md](FILES.md) 최상단에 정확한 전체 경로를 기록했다. 아래 중간 체크포인트보다 이 결과가 우선한다. 09-4B 구현·39검사/mTLS 결과 보존 후, C의 실제 전송 client/제한 reader/목적별 OTP와 D의 영속 요청·예약 SQL/lease/복구 프로토콜 부분 구현, 09-5 독립 화면 개선까지 진행했다. C 실제 서버1 backchannel/SMS·활성화, D 실제 기장/자동 Worker, 기존 앱 메뉴·로그인 통합은 승인 대기다.

최종 검증: 임시 PG V001~V021 총58검사, 후속 Java9개 및 앞서 관련24개 통과, 별도 실제 mTLS1개(로컬 가짜 gateway/조회3·모의전달1), credit bootJar 성공. Flutter analyze0·테스트6·release Web build와 React production build 성공. Chrome fixture18검사 및 스크린샷11개 저장. 고객 활성/분석·직원 심사 이미지를 직접 확인했다. 추가 분석 화면의 읽기 전용 선택 텍스트가 접근성 트리에 값을 제공하지 않아 일반 Text로 보완했고, 이력 부족/미확정 점수 표시를 최종 브라우저 검사에서 확인했다. 기존 전체 금융/AI 회귀는 반복하지 않았다.

검증 범위: 58검사는 이전 기반 SQL35개를 포함한다. 실제 ACTIVE FINK 계약의 PG 양성 예약/한도 경합은 미검증이며, metadata fixture의 claim/lease와 Java 모의 Bank/Booking의 응답 유실·중복 처리만 검증했다. 실제 FDS/SMS/기존 계좌 거래 및 기존 계정 로그인은 검증하지 않았다. 화면은 아직 local-demo Basic/CSRF이고 기존 JWT/직원 쿠키 통합 완료가 아니다. 계좌 lifecycle UNKNOWN과 V019 실제 활성화 차단을 유지한다.

안전 상태: V001~V018 Git diff0·V019 이전 해시 보존·V001~V021 임시 검증 원본 해시 및 bootJar 리소스 일치. 기존 서버1 7개 파일은09-4B 해시 그대로이며 추가 팀 코드/서버2/front 변경0. 개발DB/팀DB·공유Redis·AWS·SMS·실자금 변경0, 스테이징0. 자체 임시 클러스터/가짜 서버/Chrome/정적 서버만 종료했고 데이터와 인증서는 Git 제외에 보존했다. 감사 `.local/continuous-audit.json`, native `.local/phase094cd-results.json`, TLS `.local/platform-fixture-results.json`, 화면 `.local/ui-review/result.json`.

다음 재개: [PHASE094CD_UI.md](PHASE094CD_UI.md)의 개발DB V018~V021·서버1 정확한 내부 조회/SMS/허용 목록·서버2 승인/인증 위임/DB2 매핑·기존 앱 파일별 승인안을 검토한다. 승인 전 `pg_runtime.py migrate`/실제 Worker/SMS/기존 계좌 거래를 실행하지 않는다. 금융 연결 없는 화면 재검증은 CMD에서 `cd /d C:\Users\pjoo6\regular-project-2\credit-extension\frontend\staff-web` 후 `node ui-review.mjs`. 실제 자금 연동을 완료했다고 표현하지 않는다. 추가 안전 작업은 승인 경계에 도달했으므로 여기서 종료한다.

단계 체크포인트: 09-4C V020 약관/동의·목적별 HMAC OTP/실패횟수·만료·재사용·전송미확정 처리 및 실제 mTLS client/제한 reader 구현. 새 로컬 가짜 gateway와 실제 TLS 검증 성공(조회3·모의전달1), 실제 팀 FDS/SMS endpoint는 없으므로 기본 미구성503. 09-4D V021 영속30자 번호·예약 함수·임대/fencing·bounded retry·원격 미확정/로컬기장 조회·대사 Worker 부분 구현. 임시 전체 스키마 V001~V021 총58검사 통과. ACTIVE 실계약/실제기장 경로는 미준비로 PG 예약 성공·실지급 완료를 주장하지 않는다. 모의 bank/booking의 응답유실·중복 Worker는 Java fixture로 검증했다.

UI 체크포인트: 기존 Fink 로고 자산/분홍 고객/녹색 직원/흰 레이아웃·하단메뉴·각진 직원 테이블을 계승. 고객 상태 자동 분기, ID 입력 제거·한국어 내역, 회원별 미확정키 보관·새로고침 복구·epoch 격리, 직원 목록 선택 기반 심사/계약/연장/실패업무/AI 화면 구현. Flutter analyze0·테스트5·Web build, React build 성공. 실제 Chrome fixture화면17검사 통과 및 `.local/ui-review/*.png`10개 저장. 실제 금융 API통합 검증이 아니라 정적서버+명시적mock 응답이다. 초기브라우저검사 실패는Canvas 텍스트/헤더 접근성·모바일viewport를 보완해 통과했고 기존 서비스는 기동하지 않았다. 마지막은 분석응답 표시 보완과 최종검증/문서·추가승인계획 정리다.

09-4B의17개 변경과39개 격리검증/실제 mTLS 결과를 보존한 채 진행한다. 이번 추가 변경은 credit-extension 내부로만 제한한다. V020부터 신규 초안을 작성하고 새 임시 클러스터만 사용한다. 서버1 backchannel·SMS endpoint, 서버2 실제 자금 처리, 기존 Flutter/React 메뉴·인증 연결은 추가 승인 대기로 남긴다. 실제 SMS/실계좌/팀DB·Redis/개발DB migration/Git 작업 없음. 우선 여신 전용 약정 OTP와 신뢰 조회 adapter, 다음은 자금 복구 부분 구현, 마지막으로 독립 UI 상태·디자인 및 브라우저 검증을 진행한다.

## PHASE 09-4B 최종 결과 — 승인 범위 구현·격리 검증 완료

기준선 hyunmin/1eaa2e2. 이전24개 변경은 커밋에 보존되어 있었고 중단 당시14개 수정도 보존했다. 최종 수정10·신규7·삭제0, 총17개. 승인된 서버1 허용 목록 금융 proxy/실제 조회 snapshot/현재 사건 집계, common party와 실제회원용 신청·팀장 심사·대기 계약을 연결했다. 실제 고객을 test_member/demo_principal 또는 테스트 예금으로 만들지 않는다. 최종 검토에서 직접 test_member UUID UPDATE를 통한 출처 혼용도 차단했다. 활성화·SMS·자금은 미구성으로 계속 거부한다.

credit Java24건/bootJar 기존 성공 결과를 재사용했다. 서버1 정규21건 중 최초6실패는 테스트 fixture bean명 충돌이며 이름만 수정해 해당6건 모두 통과했다(최종 정규19통과/조건부2skip). 조건부 중 금융 mTLS1건은 별도 실제 fixture에서 실행해 통과했고 과거 identity mTLS1건은 반복하지 않았다. 새 임시클러스터의 전체 V001~V019/party/인증만료·관측·중복·동시성·강제실패 롤백·기존 인출/상환 helper·새 사건 집계 SQL·실제 서버1 Java Client→mTLS→여신 API→PG 총39검사 통과. 직원DB 및 완전한 ACTIVE 계좌 관측은 mock이므로 실제 기존 계정 로그인/운영데이터 검증과 구분한다. 최종 V019 리소스를 포함한 credit bootJar 갱신도 성공했고 전체 테스트는 반복하지 않았다.

전체 SQL 본문은 원본을 사용하고 최초 환경 guard의15432만 메모리에서 자기 임시포트로 대응했다. 원본 파일 SHA256을 기록했으며 개발 Flyway 검증으로 과장하지 않는다. V001~V018 원본 미수정, V018/V019 개발DB 미적용. 자체 API18082와 자기 임시클러스터만 종료했으며 생성 데이터/CA/키/로그는 `.local` Git 제외에 보존한다. 기존 서비스 종료·팀DB/Redis/AWS·SMS/실자금·Git 변경 작업 없음.

계좌 원본 조회에 lifecycle이 없어 UNKNOWN을 ACTIVE로 바꾸지 않는다. 실제 환경 신규 신청/승인은 이 의존성이 확인되기 전 차단된다. 대기 계약의 날짜는 dates_provisional=true이고 실제 계약 기간은 활성화일부터1년으로 나중에 확정해야 한다. 정확한 API/전체 경로/검증 구분 및 개발DB·계좌 상태·SMS·서버2 파일별 변경/DB 승인안은 [PHASE094B_INTEGRATION.md](PHASE094B_INTEGRATION.md). 결과 `.local/phase094b-results.json`. 다음은 사용자 승인 경계이며 09-4C/09-5에는 착수하지 않는다. `pg_runtime.py migrate`를 승인 전에 실행하지 않는다.

최종 Git 감사:17개 경로/수정10·신규7·삭제0이 문서와 일치. 승인 외 팀 파일·V001~V018·스테이징 변경0, UTF-8/물음표 손상/공백 오류 및 비밀값 패턴 미발견, 실행 데이터/CA키/DPAPI/빌드·캐시 Git 제외 확인. 기록 `.local/phase094b-file-audit.json`. 다음 재개에서 이미 통과한 전체 분석/테스트를 다시 시작하지 않는다.

## PHASE 09-4 결과 — 안전 경계 구현, 실제 금융 통합은 승인 대기

hyunmin/fd03bff에서 기존09-3 미커밋17개 보존. 신규7개 추가해 전체 신규22·수정2·삭제0, 총24개. 이번 단계의 추가 수정은 credit 내부 BridgeConfiguration/IdentityAccess 및 문서뿐이다. 실제 주체 기반 소유권 조회·팀장 승인 경계, 계좌/FDS/SMS/자금 포트와 60초 관측 검사, V018 party/binding/멱등 자금요청·상태 보호 초안 작성. 미구성 실제 신청·승인·활성화·OTP·인출·상환은 차단한다. 기존 test_member의 is_test CHECK와 demo_principal/FIXTURE 의존을 확인했으므로 실제 회원을 테스트 예금/계약에 넣지 않았다.

최종 관련 Java24건 통과(기존 인증13+신규11, 그중 MockMvc 필터 체인7요청), bootJar 성공. 별도 임시 PG 클러스터/랜덤포트/최소기반 fixture의 V018 경계16검사 통과, 자체 임시DB만 정리하고 클러스터 종료. 개발DB 읽기 전용 확인에서 V001~V017 성공17개 및 체크섬 일치, V018 없음. V001~V017 파일 보존. 기존 전체 금융 회귀/운영 로그인/mTLS 재검증은 반복하지 않았으며 신규 금융 종단간 성공으로 주장하지 않는다. 신규 어댑터의 실제 계좌/FDS/연락처/SMS·자금 전송·복구 Worker·대사는 미구현/미검증이다. 상태 테이블만으로 분산 원자성을 보장하지 않는다.

초기 HBA 거부는 기존 설정 변경 없이 새 임시 클러스터로 전환해 해결했다. 임시검사 결과 `.local/phase094-isolated-results.json`, 테스트 클러스터/로그 `.local/phase094-cluster-*`는 Git 제외다. 기존 팀 코드 추가 수정·팀DB/Redis·AWS/SMS/실계좌 거래·Git 작업 없음. 전체 경로/내부 API/검증 한계/최소 승인안은 [PHASE094_INTEGRATION.md](PHASE094_INTEGRATION.md). 재개는 서버1 허용 목록 프록시·현재 제한 조회 및 공통party/FK 경계 승인 후이며 PHASE09-5 미착수. **bootJar에 포함된 V018 초안을 개발DB에 자동 적용하거나 pg_runtime.py migrate를 실행하지 않는다.**

최종 파일 감사: 문서 목록과 실제24개 경로 일치·중복/누락0, UTF-8/물음표 손상/신규 공백 문제0, git diff --check 통과, 스테이징0. 기존 팀 tracked 파일 및 V001~V016 Git diff 없음. DB 실행 자료·DPAPI·빌드·캐시 제외 확인, 실제 비밀값 패턴 미발견. `.local/phase094-file-audit.json`에 값 노출 없이 결과 보존. 작업 단위와 남은 승인 경계가 기록되었으므로 전체 재조사 없이 재개한다.

## PHASE 09-3 승인 후 최종 결과

승인된 서버1 신규 Controller/Client/Test3파일 추가 및 기존 미커밋 보존, 전체 변경17개. 기존 SecurityConfig/설정/Gradle/팀 금융 코드 추가 수정 없음. 기존 인증 필터·서명fixture JWT·직원 쿠키/CSRF·현재 직급Mock 검증6건 + 기존 Security 회귀5건 통과, 서버1 bootJar 성공. 실제 격리 CA/mTLS6검사와 JavaClient·보안필터→mTLS→여신→전용 PG 매핑 JUnit1건도 통과. 실제 기존 계정 로그인/직원DB·일반 서버1 전체기동은 미검증이며 context기동/빌드와 구분한다.

승인된 전용DB 표식 확인 후 V017 적용·재실행 검증 성공, V001~V017 성공 이력17개. PG 매핑/동시성2건 통과, 기존 계약/원장 행 수 보존. 격리 UUID/랜덤subject만 추가했고 삭제/초기화 없음. 초기 의존성캐시·격리 인증서strict오류는 해결했으며 인증서검증을 끄지 않았다. 자체 테스트18082만 종료, 운영 DB/Redis/AWS/SMS/실계좌·Git 변경 명령 없음. 금융 API는 여전히 local-demo 전용으로 실제 금융 기능 통합 완료가 아니다. 전체파일·한계·후속 party/FDS/OTP/계좌연결 조건은 FINK_AUTH_BRIDGE.md 최상단. 다음 재개는 사용자 검토이며 PHASE09-4 자동착수 없음. 이미 통과한 검증은 재사용한다.

## PHASE 09-3 승인 후 구현 체크포인트

승인된 서버1 CreditIdentityController/Client/IntegrationTest3파일만 추가. 기존 SecurityConfig/설정/Gradle/금융 경로는 미수정. optional client는 설정/TLS bundle을 요청 시에만 확인해 누락 환경의 기존 기동을 막지 않는다. 기존 서명fixtureJWT 보안 필터·쿠키/CSRF/현재 직급Mock 검증과 서버1 bootJar 성공. 전용 DB 표식/V001~V016 이력 확인 후 V017 적용 성공, 실제 매핑/동시성2건 통과. 기존 데이터 삭제/초기화 없음. 격리 CA/인증서로 직접 mTLS6검사 및 실제 서버1 HttpClient→credit→PG 매핑 성공. 초기 테스트 인증서 strict검증 실패는 CA keyUsage/AKI를 보완해 해결했고 검증을 끄지 않았다. 지금은 기존 보안필터→실제mTLS까지 연결한 최종 검사 보강 중. 원 인증/직원 직급은 실제 팀DB/로그인이 아닌 fixture임을 유지한다. 다음은 최종 검증·문서 정리, PHASE09-4 미착수. 실제 여신 금융 Controller는 여전히 local-demo 전용이다.

## PHASE 09-3 독립 인증 경계 구현 완료 — 서버1 승인 대기

선택 구조: 기존 서버1 인증/CSRF/현재 DB 직급 검증→직접 mTLS→여신 내부 identity endpoint. 사용자 확정: 팀장만 최종 승인. JWT secret/사용자 비밀번호 복제 및 별도 로그인/계정 생성 없음. fink-bridge 전용 안전 설정과 Basic/쿠키 거부, 최대30초 검증 context, 고객/직원 UUID 매핑 repository·소유권/승인 경계, V017 초안 작성. 기존 금융 Controller는 local-demo 전용 유지하므로 실제 통합 금융 API는 아직 미구현이다. 상세는 FINK_AUTH_BRIDGE.md.

검증: 전체 Java 첫 실행79항목 중64통과/15skip(실제 인프라 환경 미제공), 최종 인증 관련13건 통과/skip0(앞 실행과 일부 중복), bootJar 성공. 실제 TLS handshake·기존 Fink JWT/쿠키/CSRF·직원 DB·실계약 유지·동시 매핑은 미검증. V017 미적용, 전용 PG 테스트2건은 준비만 했다. 기존 V001~V016 및 팀 코드·DB/Redis·AWS·SMS 변경/접속 없음. 다음은 FINK_AUTH_BRIDGE.md의 서버1 신규 Controller/Client/Test3파일 승인과 신규 DB V017 적용 승인이다. 승인 전 migrate 명령을 실행하지 않는다. 계정 매핑을 기존 테스트 회원/계약에 임의 연결하지 않는다. Git 작업 및 후속 UI/금융 통합 미착수. 이 체크포인트로 재개하고 같은 소스 분석/전체 테스트를 반복하지 않는다.

## PHASE 09-3 인증 어댑터 체크포인트 — 통합 완료 아님

hyunmin/fd03bff 시작 clean. 기존 서버1 JWT(role CUSTOMER/STAFF, sub 정수)/직원 accessToken 쿠키·CSRF·DB 직급 계약 확인. 팀장만 여신 최종 승인 사용자 확정. credit 내부 fink-bridge 전용 mTLS 주체 검증·최대30초 context·역할/소유권 경계·안정 UUID 매핑 어댑터와 V017 초안 작성. 기존 금융 Controller는 local-demo에 남겨 테스트 OTP/자격 실행을 운영에 열지 않는다. 기존 JWT 비밀키 복제/기존 계정 생성/팀 코드 변경 없음. V017 미적용이며 실제 기존 인증·DB 동시 매핑·계약 유지 통합은 미검증. Java 모의 인증 테스트/빌드 진행 중. 다음은 최종 결과 및 서버1 proxy/직급 확인 경로의 정확한 승인 요청 작성이며, 승인 전에 팀 코드/DB를 변경하지 않는다.

## PHASE 09-2C 완료 체크포인트

hyunmin/e1540fb 기준 기존 홈 수정 보존. ccdcbc7의 canSubmit 서버판정 전환을 확인해 explanation_case_test만 최소 수정(소명6건 통과), 활성 플래그 전용 transfer_enabled_check.dart 추가4건 통과(MockClient). 전체 analyze 문제0, 전체 예시 회귀205통과/30skip/실패0, SERVER_TRANSFERS=true Release Web build 성공. false 빌드는 이전 결과 재사용. 상세skip목록/라우팅/명령은 PHASE092_ANALYSIS.md 최상단. 기존 서버 운영코드·DB/Redis·여신 엔진 변경 및 실제 거래/배포 없음. Redis 실행기 미확인으로 실제 격리 금융 거래는 미검증. 기존 도구는 --streams만 지원하며 새 임시DB/Redis·인증서·거래fixture 생성 승인이 선행돼야 한다. 변경4파일: 설명문서2개, 설명테스트, 활성플래그검사. 다음은 사용자에게 전용 Redis 실행환경과 신규 임시 DB 실행 승인을 확인하는 단계이며 PHASE09-3 자동착수/Git 작업 없음. 실행 로그 .local/phase092c-*.log를 재사용하고 전체 검증을 이유 없이 반복하지 않는다.

## PHASE 09-2 승인된 홈 수정 완료 체크포인트

승인4파일 client/auth_api/member_api/home 및 관련 account_read_screens_test, 신규 home_service_test만 수정. 기본 실제조회·Release 샘플 차단, 기존 회원 API 이름 동기화, 로그인 부분실패/계정 변경 지연 응답 차단, 홈 목록 초기화·무계좌 안내 반영. 신규 실모드13건 통과, 전체 명시적 예시 회귀199통과/30skip/기존 소명 테스트 파일1개 컴파일 실패. 전체 analyze도 해당 기존 undefined_getter3개로 실패, analyze lib 문제0, Release Web build 성공. 실패 파일 test/explanation_case_test.dart의 awaitingExplanation 계약은 HEAD에도 없는 속성이므로 임의 수정하지 않았다. 자세한 결과·실제 실행 CMD·배포 옵션은 PHASE092_ANALYSIS.md 최상단. 기존 분석 문서 미커밋 보존. 운영API/거래/DB/Redis/배포/여신 엔진 변경·Git 명령 없음. 다음은 사용자 검토 및 범위 밖 소명 테스트 수정 승인, 배포 설정/조회 검증이며 PHASE09-3은 시작하지 않는다. 기존 테스트 로그를 사용해 동일 검증을 이유 없이 반복하지 않는다.

## PHASE 09-2 읽기 전용 분석 체크포인트

hyunmin/4c48978, 시작 clean. 기존 서비스 기본8080/8081/8000/6379 리스너 없음, PG5432와 독립5포트는 유지. origin/main(b8bf407) 대비 이력44/22이나 거래/원장/Flutter/AI start·worker 파일 내용 동일. 배포 SHA/최근 request-id·로그는 없어 운영 장애 원인은 미확정. 입출금 Redis, 이체 mTLS, 공통 Redis 원장확인→DB1사본 경로 및 4개 오류 발생 조건 분석 완료. FDS demo-policy=false일 때 SUCCEEDED도 PENDING 조건, 입금 승인 정확 대조, Redis 계좌 잠금, Flutter 기존 미확정 차단을 코드로 확인. ChannelDefaults 기동 INSERT와 공유 Worker 소비 위험으로 기존 DB 설정 그대로 로컬 기동하지 않았다. 분석/최소 수정안/안전 CMD/필요 증거는 docs/PHASE092_ANALYSIS.md. 기존 코드·DB/Redis·운영환경 접속/변경·거래 재현·서비스 종료·Git 변경 명령 없음. 변경 파일은 문서2개뿐. 다음 작업: 배포 SHA와 마스킹된 오류 코드/request-id·동일 요청 서버1/2 로그 확보 후 해당 경계만 대조. 원인 확정·수정 승인 전에는 bootRun/잠금해제/원장상태 변경을 실행하지 않는다. PHASE09-2 수정 및 최종 통합 미착수.

## PHASE 09-1 집중 검증 완료

hyunmin/ad08f31. 사용자 계약 원금500000/가용0/독립 예금500000을 읽기 전용 확인. 별도 세션/API18081에서 신청·심사·약정·OTP·활성화·인출·일반상환·이자/거래·AI 조회61검사 통과, 원금300000/가용200000/예금300000 확인. 기존 로그인 파일/계약·연결 원장 fingerprint 동일, 기존5개 서비스 유지 및 자체 임시 API만 종료. 결과 .local/phase091-results.json, 기존 전체 회귀/빌드/브라우저 클릭은 반복하지 않음. 변경 파일: database/phase091_check.py, docs/PHASE091_VERIFICATION.md, docs/PROGRESS.md. 발견 위험: 새로고침 시 요청 키 유실, 로그아웃/새 거래에서 남은 lastPath/lastBody로 새 키가 생성될 수 있음(코드 확인, 실제 중복 거래 재현/수정 없음). 통합 필수 조건과 PHASE09-2 준비자료는 PHASE091_VERIFICATION.md 참고. 재개 시 기존 데이터를 삭제하거나 setup --new-session으로 기본 계정을 바꾸지 말 것. 다음 명령은 문서에 기록했으나 이유 없이 재실행하지 않는다. PHASE09-1 범위 종료, PHASE09-2 미착수. Git 작업 없음.

## PHASE 09-1 진행 체크포인트

hyunmin/ad08f31, 시작 작업 트리 clean. 전용15432/18080/18000/14000/15173 모두 실행 중이므로 종료하지 않는다. 현재 테스트 세션은 유지하며 기존 계약/원장을 읽기 전용으로 확인한다. 별도 DPAPI 세션과 임시 API18081에서 핵심 흐름만 검증한다. 신규 도구 database/phase091_check.py, 결과 .local/phase091-results.json. 기존 회귀 테스트는 반복하지 않는다. 다음 명령: database 작업 경로에서 `.venv\Scripts\python.exe -B phase091_check.py`. 원 세션의 demo-credentials.dpapi를 교체하거나 기존 서비스를 종료하지 않는다. 아직 검증 완료로 기록하지 않는다.

## PHASE 08 재개 결과

기준선 hyunmin/37bd2cc와 기존15개 미커밋을 보존했다. 지정 Flutter SDK의 pub get/analyze/Web build와 React build 성공. 카드/실제 원금 차트/선택형 내역/연장 약정·OTP/종료 결과/같은 키 요청 확인, 직원 금리·지연 청구·작업 복구를 보완했다. analysis_demo.py --ui로 자체4서버 기동/종료를 확인했다. Chrome 직원 로그인·승인 UI와 고객 Flutter 렌더링, 브라우저 프록시 금융·분석·권한20검사 통과. 전체 고객 화면 클릭은 미검증이며 FRONTEND_RUN.md의 경계와 다음 수동 확인 사항을 따른다. 기존 팀 코드/백엔드/V001~V016 변경 없음. 신규 검증 데이터는 별도 UUID로 보존했다. 폰트 파일은 찾지 못해 대체 글꼴 사용. Redis/Python3.12/운영연동 미검증 상태는 유지하며 Git 작업과 PHASE09는 수행하지 않았다.

## PHASE 08 체크포인트 — 부분 구현, 검증 미완료

기준선 hyunmin/37bd2cc, 시작 작업 트리 clean. 고객 Flutter 소스와 독립 직원 React를 작성했다. React19.2.8/Vite8.3.0 의존성 설치 및 실제 build 성공, 고객 프록시 Node 구문 검사 통과. Flutter/Dart 실행기를 확인하지 못해 Flutter analyze/build 미실행이다. 실제 브라우저·전체 사용자 흐름은 미검증이며 PHASE 08 완료/PHASE 09 준비 상태가 아니다. 기존 백엔드/V001~V016/팀 코드는 수정하지 않았다. 상세 화면·연결 API·미완료 범위·CMD는 FRONTEND_RUN.md, 정확한 변경 목록은 FILES.md 최신 절에 기록한다. 다음 재개는 Flutter 실행 환경 확인 후 고객 상세 카드·차트·연장 약정 및 사용자 흐름 검증이다. Git 작업은 하지 않았다.

## PHASE 06·07 최종 결과 — 로컬 직접 연동 완료

- 기준선 hyunmin/f4d456dfaa55447dc723c2ff2d9923b284ec5b4f. 기존 미커밋 12개를 보존했다. 최종 신규16·수정8·삭제0, 총24개이며 정확한 경로와 커밋 분류는 FILES.md의 최신 절을 따른다.
- PHASE 06의 실제 금융 조회·특징·개인화 분석, PHASE 07의 합성 모델 재현·설명·FastAPI·Spring 결과 저장·고객/직원 REST를 구현하고 검증했다. Redis Worker는 구현했으나 실제 브로커가 없어 실연동은 미완료다. PHASE 08은 착수하지 않았다.
- V016을 승인된 독립 DB에 적용했다. V001~V015는 보존했다. 분석 전용 함수/테이블만 추가하고 금융 데이터는 읽기 전용으로 활용한다. 작업 생성·claim·결과 저장과 외부 HTTP는 금융 트랜잭션에서 분리한다.
- 최종 검증: Java70건, PostgreSQL194건(기존191+분석3), 기존 금융 HTTP179개, 분석 HTTP58개, Python8건 통과 및 bootJar 성공. 기존 테스트를 삭제하거나 완화하지 않았다. analysis_demo.py run --check의 실제 두 서비스 시작·모델 준비·자체 프로세스 종료도 확인했다.
- 분석 HTTP에서 실제 원장 건수/금액·과거 cutoff·동일 요청·권한·worker callback·정보 부족·현재 연체·AI 장애 중 금융 인출·frozen snapshot 재시도를 확인했다. 신규 테스트 UUID 데이터를 보존하며 기존 검증 자료를 삭제하지 않았다. Redis ACK/재시도 단위 검증과 실제 worker HTTP callback은 실제 Redis 통합 검증을 대신하지 않는다.
- 모델 재학습/재선택 없이 Logistic Regression 및 임계값0.40을 보존했다. 기존 지표와 서비스 대상 추가 평가는 ML_DESIGN.md에 구분했다. 모델/평가 원본·DPAPI·로그·실행 데이터는 Git 제외 경로에 있다.
- 실제 환경 Python3.15.0; Python3.12 실행은 미검증이다. Redis는 미구성이며 기본 직접 연동의 Redis Readiness는 UP으로 위장하지 않는다. 운영 인증·FDS·SMS는 미연동이고 로컬 인증 범위를 넓히지 않았다. 다음 미확정 청구액은 임의 예측하지 않고 null로 제공한다.
- 중단 지점: PHASE 06·07 로컬 직접 연동 완료. 실행과 재현은 ML_DESIGN.md, 요청 명세는 API_SPEC.md를 따른다. 다음 작업은 사용자 검토 후 PHASE 08 화면 연결이며 이번 작업에서는 시작하지 않는다. Git 스테이징·커밋·푸시 및 기존 팀 시스템 변경은 수행하지 않았다.

이하 기록은 진행 중 체크포인트와 이전 단계의 이력이다. 최신 결과는 위 절이 우선한다.

## PHASE 06·07 재개 후 최신 상태

기준선 hyunmin/f4d456d 및 이전 미커밋 12개를 보존해 재개했다. V016을 전용 127.0.0.1:15432/fink_credit_dev 표식 확인 후 적용했다. V001~V015 및 금융 엔진은 변경하지 않았다. 모델 재학습/재선택도 하지 않았다.

- 금융 snapshot은 계약 생성일~기준일 최대90일, 단일 SQL snapshot에서 occurred_at/posted_at/finalized_at/executed_at과 연장 applied_at·청구 검토 recorded_at을 cutoff로 제한한다. 과거 현재 원금/현재 연장 만기를 복사하지 않는다. 미래 확정 데이터는 제외한다.
- 분석 Job의 frozen snapshot·요청 키·결과 저장·최대3회 claim/60초 lease를 V016으로 분리했다. Spring 네트워크 호출은 job transaction 완료 후이며 금융 transaction과 연결하지 않는다. Python은 DB 계정이 없다. worker 전용 Basic 역할·CSRF는 고객/직원 금융 경로 접근권이 없으며 일반 프로파일은 계속 거부한다.
- 실제 source draw_count/repay_count를 집계한다. 알려진 대출 유입과 원금/이자 납부 유출을 모델 cash 특징에서 제외하고 gross_cash_in/out은 리포트에 별도 보존한다. 나머지를 소득/소비/검증된 외부 거래라고 해석하지 않는다. 상환 후1~7일 재인출은 실제 인출 건수다. 합성 데이터는 일별 거래가 최대1건이므로 이 보정으로 학습 특징 값은 바뀌지 않는다.
- verify_model은 재학습 없이 원 테스트 데이터/저장 모델의 LR 지표를 오차1e-10 이내로 재현했다. 선택 Logistic과 threshold .40 유지. 서비스 대상(관측60일 이상) 추가 평가: 274명, PR-AUC .73673, ROC-AUC .89716, Precision .72727, Recall .83117, F1 .77576, Brier .11638, 혼동행렬 [[173,24],[13,64]], 점수 보류14.64%. 기존321명 평가와 구분하며 .local/credit-risk/serving-evaluation.json에 보존한다.
- FastAPI 리포트는 일별/월별 원금·현금·거래/이자와 규칙 안내, 표준화된 개인 특징×계수의 log-odds 기여도를 구분한다. 기여도는 계수 자체/인과관계/SHAP이 아니다. 정보 부족/현재 연체는 점수를 생성하지 않는다.
- 현재 실제 통합: DB→Spring→FastAPI→DB HTTP44개 검사 통과. 90일 계약의 10원+20원 실제 인출이 금액30/건수2/평균15로 전달, 전날 원금/건수0 확인. 신규1일 이력 점수 없음, 현재 연체 별도 처리, 같은 키/소유·직원/worker 권한, AI 종료 후 금융 인출 성공, AI 재시작 후 frozen snapshot 재시도(새 미납 정보를 과거 요청에 섞지 않음)를 확인했다. 자체 서버는 종료했다.
- 신규 PG3건: 읽기 scope/금융 불변, 결과 binding/직접 DML 거부, 별도 연결 동일 요청/claim 경합 통과. Python8건(기여도·실제 건수·worker ACK 순서 unit 포함) 통과. Redis 실연동은 미검증이며 worker unit은 실제 Redis로 계산하지 않는다.
- Redis server/Docker/WSL 설치는 하지 않았다. credit:analysis:v1:jobs/group 전용 Worker 코드·pending reclaim·3회 상한·저장 후 ACK를 구현했다. 실제 Redis 없이 direct-local을 사용한다. analysis_demo.py run은 DPAPI 서비스 비밀값을 child env로만 전달해 두 서버를 띄우고 자체 PID만 종료한다. --redis는 16380 사전 PING이 실패하면 실행을 거부한다. Redis 미구성인데 UP이라 표시하지 않는다.
- 다음: 마지막 금융 Java/PG/HTTP 회귀·bootJar와 실행 도구 확인, 문서/파일별 커밋 분류 확정 후 종료. PHASE08은 시작하지 않는다. 아래 미완료 체크포인트는 이전 중단 이력이다.

## PHASE 06·07 체크포인트 — 전체 미완료

기준선 hyunmin/f4d456dfaa55447dc723c2ff2d9923b284ec5b4f, 시작 작업 트리는 깨끗했다. 신규 마이그레이션/금융 엔진 변경/Git 작업은 없다. 기존 팀 DB·Redis·AI·배포·외부 금융에는 접속하지 않았다.

- 실제 환경: credit-ai/.venv Python3.15.0. Python3.12 실행기 없음. 해당 venv에만 NumPy2.5.5/Pandas3.1.2/Scikit-learn1.10.0/LightGBM4.7.0/Redis client8.2.1/Pytest9.2.0 바이너리 설치, pip check 성공. FastAPI0.168.5/Uvicorn0.58.0 유지. Python3.12 호환 실행은 미검증, SHAP 미설치.
- Redis/Docker 실행기 및 사용 가능한 WSL 환경을 확인하지 못했다. 설치/활성화하지 않았다. Redis Worker는 아직 미구현·실행 미검증이다.
- features.py: cutoff90일·중복일 거부·결측/0 구분·26개 특징과 관측 규칙 프로토타입. 실제 원장→Spring snapshot은 아직 없다. draw/repay 건수는 다음에 일별 실제 건수 필드를 연결해야 하며 현재 금액 양수일 기반 값을 실제 거래 건수로 표시하지 않는다.
- train.py 실제 학습: seed610, 고객1200/400/400, 120일(관측최대90+미래30). 2022/2024/2026 시간 코호트·고객ID 분리, 현재 연체265/93/79 제외 후 학습935/검증307/테스트321. 미래 현금/미납 상태 전이로 정답 생성하며 단순 특징 임계값으로 정답을 만들지 않는다. 매30일 단순 이자 청구 시뮬레이션으로 실제 금융 엔진의 완전 복제가 아니다.
- 검증 PR-AUC Logistic .81038 / LightGBM .78274 → Logistic 선택, 검증 F1 threshold .40. 테스트 PR-AUC .77244/.81480, ROC-AUC .91313/.94543, Brier .10335/.07227. 테스트에서는 LightGBM이 더 좋았지만 테스트로 선택을 바꾸지 않았다. 전체 지표/혼동행렬/비율은 .local/credit-risk/evaluation.json. Logistic/전처리는 JSON, LightGBM은 native txt, 모두 Git 제외 경로다. 불명확한 pickle/joblib 로드 없음.
- inference.py/app.py: 명시적 CREDIT_AI_ENABLED=true·CREDIT_AI_LOCAL_DIRECT=true·32자 이상 서비스 token, /v1/model·/v1/analyze·/health/ready. 기본 거부, 미래 행422, 60일 미만/현재 연체는 점수 미생성. 개별 log-odds 기여도와 관측 규칙을 구분하며 SHAP/인과관계라고 표시하지 않는다. 특징 coverage로 불충분 상태를 구분한다.
- 검증: Python4건·pip check 통과. 자체 Uvicorn127.0.0.1:18000 실제 HTTP 예측·현재 연체 abstention·미래 행 거부 확인 후 서버 종료. Starlette/httpx deprecation warning1건. Java/PG/HTTP 금융 전체 회귀·bootJar는 아직 미실행이다.
- 다음: Spring의 실제 금융 as-of 읽기 전용 snapshot(현재값/미래 연장·금리·확정시각 누출 주의) → V016 독립 분석 작업/결과 저장·중복 방지 → Spring/FastAPI 서비스 인증·timeout → Redis Worker 코드/명시적 로컬 대체 → 실제 데이터 통합·금융 회귀·CMD 도구/문서. 현재는 전체 시연 준비 완료가 아니다. AI의 금융 원장/금리/승인/FDS 변경은 금지한다.

재학습 CMD: credit-extension\credit-ai에서 `.venv\Scripts\python.exe -B -m credit_ai.train`. 모델·평가 산출물은 credit-extension/.local/credit-risk에 보존했다. 실행 비밀값을 문서나 명령행에 넣지 않는다. 이하 PHASE 05는 커밋 완료 이력이다.

## PHASE 05 최종 결과 — 로컬 독립 금융 백엔드

- V009~V015 적용 완료. 이미 적용된 V001~V015는 이후 수정하지 않는다. 전용 DB 표식/127.0.0.1:15432/fink_credit_dev 확인. V001~V010 파일 보존. 기존 팀 코드/DB/Redis/외부 서비스·Git 변경 작업 없음.
- 05-02/03: 현금 우선 자동 납부, 별도 INTEREST_CREDIT_V1 동의의 한도 인출, 이자 지급 분개/청구별 배분/원금 child 거래를 동일 transaction으로 처리한다. 일반 충당은 연체→정상→원금, 원금 전용은 우선 채무가 있으면 거부한다. 인출은 실제 확인된 기일 경과 채무도 검사한다. 기존 fixture 전용 원금 경로는 과거 내부 테스트 호환용이며 공개 REST는 실제 이자 데이터 경로를 사용한다.
- 05-04: 별도 연장 이력·직원 결정·조건 동의·CREDIT_EXTENSION 목적 OTP·자격 재확인 후 효력 만기를 반영한다. 원 계약 만기는 보존한다. 종료 요청은 인출을 막고 요청일 마감/최종 청구/전액 정산 후 소수 잔여를 절사한다. DB 함수의 연장/종료/작업 임대 테스트 통과.
- 추가 승인: 6개월 재산정 지연 시 과거 금리 유지·직원 승인일 이후만 적용, 정기 기준일은 최초 개설일 기준 유지. 정상/연체 혼합 청구는 합계 1회 절사·원 단위 연체 우선 배분·단일 소수 이월. 기존 V010 청구는 소급 수정하지 않는다.
- 05-05/06: Spring FinanceJobs의 DAILY/RECOVER/AUTO/STATE, lease·최대3회 재시도·직원 재개, 50계약/400일 경계, 누락 복구를 연결했다. FinanceController 신규 33개 경로와 기존 인출/상환/계약/결과 조회를 확장했다. 일별 특징·현금 원장 조회를 후속 분석 경계로 제공하되 AI/Worker/화면은 만들지 않았다.
- 최종 Java 70건(실제 PG 포함), 실패/오류/skip 0. PostgreSQL 전체 191건 통과(기존172+이자/청구6+납부7+라이프사이클6), 이후 V015 승인 조건 버전 보강 관련 6건 재확인. 실제 HTTP 최종 179개 검사 통과, 최종 bootJar 성공. 테스트 숫자를 합산해 고유 테스트 수로 부풀리지 않는다.
- 별도 연결의 동일 키/다른 키 자금 경합, 이자용 인출 후 납부 실패 전체 롤백, 합계 1회 절사, 동의 전 금리/만기 불변, 목적 분리 OTP, 최종 청구 후 .5원 폐기/종료, 만료 lease 복구/시도 상한을 실제 DB로 확인했다. 재시작 복구는 만료 RUNNING lease fixture로 검증했으며 OS 강제 종료 실험을 했다고 주장하지 않는다.
- 실제 HTTP는 신청/심사/약정/인출/상환 전체 회귀와 실제 채무 경로, 예상 충당/과다 상환 거절, 금리/현금 원장/분석 특징, 연장 승인·새 조건 버전·동의·OTP·적용, 종료 요청 인출 제한, 직원 작업 실행·현황을 확인했다. 기본 Health 200/Readiness 503(database UP, Redis 미구성)는 유지했다.
- 초기 전체 PG 실행의 신규 종료 테스트 문장 배치 오류 1건은 수정하고 전체 191건을 재실행해 통과했다. V013은 실제 계정 잠금용 no-op UPDATE를 허용하면서 이자 계정 정의를 보호하고 지급 분개의 행 수/방향/동일 계약 배분을 보강했다. V014는 마감/최종 청구 누락·지연 청구 검토·00:05 작업 경계를 보강했다. V015는 연장 직원 결정 시 조건 버전을 새로 발행해 요청 당시 버전의 동의를 거부한다.
- 증거: .local/phase05-postgres-tests.xml, .local/phase05-lifecycle-final.xml, .local/phase05-http-results.json, 기존 실행 도구의 .local/phase03-java-tests.log 및 credit-api/build/test-results/test. 단일 연결 fixture는 rollback, 실제 경합/HTTP UUID 자료는 보존했다. 기존 자료를 초기화/삭제하지 않았다. 자체 HTTP 서버는 종료했다.
- 운영 JWT·실제 FDS/계좌·SMS·Redis 연동은 미구현이며 일반 프로파일은 금융 API/스케줄러가 없다. 현재는 명시적 local-demo 전용, 확인되지 않은 자금/제한은 Fail-Closed다. 과거 계약의 기준/가산/우대는 추정하지 않으며 총금리 출처를 명시한다. 사용자 Talend/클립보드 조작은 미실행이다. 교육용 현금 지급 시 수익 분개와 발생/청구 보조부 구조이며 실제 은행의 완전한 회계/약관 구현이라고 주장하지 않는다.
- PHASE 05 승인 범위 구현을 종료한다. PHASE 06/07은 별도 승인 전 착수하지 않는다. FILES.md의 현재 3개 커밋 단위와 API_SPEC.md/TALEND_LOCAL_DEMO.md를 기준으로 사용자 검토를 기다린다. 아래 초기 체크포인트의 미완료 문구는 과거 기록이다.

기준선 hyunmin/9db16afd873048dfc6d8432d61be9065a068d0c1, 시작 작업 트리는 깨끗했다. 사용자 승인으로 PHASE 05를 연속 진행하며 아래 PHASE 04의 중단 규칙은 과거 기록이다. V001~V008은 수정하지 않는다. 기존 팀 코드/DB/Redis/FDS/AWS/SMS와 연결하지 않는다. Git 변경 작업은 없다.

추가 승인: 개설일=납부일이면 첫 기일 다음 달, 청구 확정 00:10, 만기일 정상 이자·다음 날 원금 연체이자, 기일 이후 늦게 확정한 청구는 직원 검토 전 자동 연체 보류.

## PHASE 05-01 현재

- V009 적용 완료(전용 127.0.0.1:15432/fink_credit_dev, 기존 보호 도구/표식 확인). 일별 마감 원금은 확정 원장 occurred_at의 서울 다음 날 00:00 미만 합계이며 현재 원금을 과거에 복사하지 않는다.
- InterestCalculation은 BigDecimal·365/366·12자리 HALF_EVEN이다. DailyInterestService는 기존 계약 행 잠금/동일 JDBC transaction과 Clock을 사용하고 DB가 계산값을 재검증한다. 만기 다음 날부터 정상+3%p(최대15%)를 적용하며 계약·일자 PK 하나로 정상/연체 중복을 막는다.
- contract_rate_history는 기존 총금리만 LEGACY_TOTAL로 보존하고 과거 기준/가산/우대를 추정하지 않는다. 신규 6개월 경계의 직원 설정은 구성요소 합계·0~12%·미래 적용·과거 발생 소급 금지를 검증한다. 계약 원본 annual_rate는 보존하고 적용 금리는 이력에서 조회한다.
- 신규 Java 계산 테스트 2건, 전용 PostgreSQL test_interest.py 4건 통과. bootJar 성공. 전체 68/172/122 회귀는 아직 재실행하지 않았다. Java 서비스 자체의 실제 DB 호출과 금리 REST/스케줄러 통합은 후속 검증 대상이다.

## PHASE 05-02 현재

- V010 적용 완료: 일별 발생 FK/고유 연결로 [직전 기일, 이번 기일) 청구, 정수 청구와 두 종류 소수 이월 분리, 최초/만기 최종 구간, 지연 청구 LATE_BILLING_REVIEW, 불변 청구를 구현했다. test_billing.py 실제 PG 2건 통과(격리 합성 발생분의 이월/반복/누락 차단). 실제 현금 납부 검증은 아니다.
- 자동 납부·추가 차입 동의·이자 납부 복식부기·일반 충당·실제 우선 채무 확인 대체는 미구현이다. 기존 인출/원금 상환 경로와 테스트 확인 정책을 변경하지 않았고 새 자동 출금은 없다.
- PHASE 05-03~06(연체/일반 상환·연장/종료·스케줄러·REST)은 미완료다. PHASE 06/07은 시작하지 않았다.
- 다음 작업: V011부터 제한 함수 기반 이자 납부/복식부기 및 같은 transaction의 선택적 인출 → 실제 우선 채무/기일 기반 인출 제한 → 연장/종료 → 작업 복구/REST → 마지막 전체 회귀. 이미 적용한 V009/V010은 수정하지 않는다. 일별 서비스/청구 함수는 아직 자동 작업/REST에 연결하지 않았으며 현재 부분 구현을 전체 금융 완료 상태로 배포하지 않는다.
- 재개 시 위 기준선의 git diff와 이 기록, 기존 pg_runtime.py의 보호된 Flyway 이력만 확인한다. PHASE 04 전체를 재조사하거나 완료한 하위 테스트를 이유 없이 반복하지 않는다. 현재 새 자동 출금/일반 충당/만기 상태 변경은 실행되지 않는다.

---

# PHASE 04 — 신청·심사·약정·로컬 REST 통합 완료 (과거 기록)

## 기준선과 단계별 결과

시작 시 hyunmin/bca4cace910f3f0a66ca867f076b4d5acf2c6d28, 작업 트리·스테이징은 비어 있었다. 최근 사용자 커밋은 PHASE 03-03 상환 엔진 단일 커밋으로 확인했다. 최신 추가 지시에 따라 별도 커밋 전 감사/복구 패치는 만들지 않았다. 기존 관리 파일은 107개이며 현재 커밋을 PHASE 04 기준선으로 사용했다. Git 네트워크·통합·브랜치·스테이징·커밋·푸시는 수행하지 않았다.

| 하위 단계 | 결과·검증 |
|---|---|
| 04-01 | V006 신청/통과 자격 관측·추천·열린 신청 제한, 전용 PG 12건 통과 후 진행 |
| 04-02 | V007 직원 승인/거절·권한·불변 결정 이력, 누적 PG 20건 통과 후 진행 |
| 04-03 | V008 조건/약관 동의·OTP·자격 재확인·활성화, 누적 PG 24건 통과 후 진행 |
| 04-04 | local-demo Basic/CSRF·고객/직원 REST, 기존 금융 엔진 호출. 로컬 보안 단위 3건 및 실제 HTTP 통과 |
| 04-05 | 실제 PG 추가 경합/활성화 실패 롤백 포함 전체 172건, Java 68건·bootJar, HTTP 122개 검사 통과 |

## 구현 흐름과 금융 의미

CreditWorkflowController는 전송/검증만 맡는다. DemoActors가 SecurityContext 사용자명을 서버 UUID/권한으로 매핑하고 WorkflowService/WorkflowStore가 동일 JdbcTemplate/TransactionTemplate과 제한 DB 함수를 사용한다. 직원 승인만으로 활성화되지 않으며 application_review는 사유·결정 시각과 조건을 보존한다. 조건 버전/약관 버전/snapshot 동의 후에만 OTP 경로를 사용한다.

AgreementService의 SecureRandom·HMAC-SHA256은 회원·신청·challenge·목적·조건·약관을 결합한다. LocalOtpOutbox는 기존 Python helper stdin으로만 코드를 전달하고 DPAPI 파일로 저장한다. 비밀번호/pepper는 별도 DPAPI 저장 후 child env로만 주입한다. HTTP/DB/일반 로그에는 OTP 원문이 없다. wrong code는 실패 횟수를 commit하고 오류를 반환한다. 활성화는 최신 자격·OTP를 잠금 아래 재검증하고 계약/현금 계좌/원장 계정/payout/소비를 같은 transaction에서 저장한다. 중간 실패면 전부 rollback한다.

인출/상환 도메인·서비스·V004/V005 금융 함수는 수정하지 않았다. 기존 멱등 범위(회원·거래 유형·키), READ COMMITTED·잠금 순서·성공만 영구 저장·원금/원장/결과 불변성을 재사용했다. 상환 허용은 명시적 테스트 우선 채무 NONE/재원 CLEAR 확인이 있어야 하며 활성화 시 이를 자동 생성하지 않는다.

## 최종 실제 결과와 증거

- Java XML: 68 tests / 0 failures / 0 errors / 0 skipped. 기존 65건 전체 + WorkflowSecurityTest 3건. 기존 계약/인출/상환의 실제 PG 검사 포함. bootJar 성공.
- PostgreSQL XML: 172 tests / 0 failures / 0 errors / 0 skipped. 기존 145 + test_workflow.py 27건. 실제 별도 연결의 신청/활성화 경합, 계약/계좌 생성 이후 테스트 전용 실패 트리거에 의한 전체 rollback 포함.
- 실제 HTTP: 122개 검사 / 실패 0. 인증→신청→직원 승인→동의→OTP→활성화→300만 인출→100만 상환→200만 인출→400만 상환 후 원금/현금 0·명목 가용 한도 500만·ACTIVE, 균형 POSTED 4개/성공 결과 4개. 기존 성공 재전송 시 현재 제한을 재적용하지 않고 원래 결과를 반환했다.
- 고객/직원 역할·타인 소유·위조 헤더·CSRF·OTP 실패 횟수 commit·조건 위변조·멱등 충돌·원금 전용 확인 없는 상환 거절·직원 거절도 확인했다.
- V001~V005 파일 무변경, V006~V008 순차 적용 후 Flyway 재실행 성공, 001~008 성공 이력 각 1건. 기존 DB/Redis/팀 코드와 연결/변경하지 않았다.
- 실제 health 200, readiness 503(database=UP, redis=NOT_CONFIGURED). Redis를 쓰지 않는 이번 테스트에서 공통 readiness의 요구를 바꾸지 않았다.
- 초기 HTTP 실패는 신규 어댑터의 컬럼명·BCrypt 식별자를 교정하고, 클라이언트가 CSRF 쿠키/헤더를 명시 전송해 해결했다. 기존 마이그레이션/금융 보호를 수정해 우회하지 않았다.

증거는 Git 제외 `.local/phase04-postgres-tests.xml`, `.local/phase04-http-results.json`, `.local/phase03-java-tests.log`(기존 실행 도구 이름 유지), `credit-api/build/test-results/test/TEST-*.xml`이다. 테스트 전용 단일 연결 자료/임시 DDL은 rollback했다. 실제 경합/HTTP의 새 UUID 자료는 보존하며 기존 자료는 삭제하지 않았다. HTTP 도구가 띄운 서버는 종료했다. 사용자 클립보드 복사 자체는 미실행이며 Talend UI 테스트는 사용자가 수행한다.

## 파일·커밋 분리와 다음 단계

PHASE 04 신규 17·수정 13·삭제 0, 전체 관리 후보 124개다. 정확한 파일별 상태 및 3개 권장 커밋 단위(신규 SQL/PG 검증 → Java/로컬 실행/HTTP → 문서)는 [FILES.md](FILES.md)에 있다. 로컬 인증·OTP·추천 설정은 교육용 검증용으로 문서화했으며 운영 상품/보안 정책을 확정한 것이 아니다.

최종 변경 30개를 UTF-8 strict 재읽기·대체 문자/물음표 손상·문서 링크/앵커·신규 파일 공백·Python AST로 검사했고 오류는 없었다. git diff --check 통과, V001~V005/credit-extension 밖 tracked 변경 및 staging은 없다. 실제 DPAPI 보관 DB/데모 비밀번호·pepper를 메모리에서 커밋 후보와 대조해 일치 0건이다. 인증/OTP/로그/runtime/가상환경/build/cache가 기존 .gitignore에 제외되며 후보 파일의 예상치 못한 제외는 없다. .gitignore는 수정하지 않았다.

사용자 직접 실행은 [TALEND_LOCAL_DEMO.md](TALEND_LOCAL_DEMO.md). 실제 JWT/직원 DB/고객 식별 연동, FDS 분산 원자성, 운영 SMS/OTP·Redis, 실소득/DSR, 금리 구성요소/6개월 변경, 이자 우선 충당·연체·만기 자동화는 미구현이다. 활성 계약 슬롯/약관·운영 인증 정책 등 후속 확정이 필요하다. PHASE 05·Python 분석·AI·Flutter·React는 착수하지 않았다. 직접 테스트 준비 상태에서 중단한다.

---

# PHASE 03-03 보존 기록

## 1. 기준선과 핵심 흐름

hyunmin/44c2f38, 사용자 누적 9개 커밋·기존 관리 파일 98개·깨끗한 트리에서 시작했다. 조사 범위는 기존 V004와 계약/거래 코드·테스트에 한정했다. Git 네트워크·브랜치 생성·스테이징·커밋·푸시는 없다.

RepaymentRequest는 계약 ID·양의 정수 금액·키를 받고 신뢰 주체는 기존 TrustedActorProvider에서 얻는다. RepaymentService는 멱등 확보→계약 잠금/소유 확인→성공 재조회 또는 명시적 원금 전용 정책→DB 상환 실행 순서다. RepaymentRepository는 기존 JDBC/거래 결과 형식을 재사용하며 공개 API는 없다. 기존 안전 오류·추적 로그·SQL 오류 분류를 공유했다.

## 2. V005와 자금 보호

V001~V004는 수정하지 않았다. V005는 기존 drawdown_operation의 유형을 DRAWDOWN/REPAYMENT로 확장한다. 별도 멱등·잔액 테이블 없이 기존 원장/지급 연결·현재 xid8·역할·지연 정합성·불변 결과 보호를 재사용했다. 인출 함수 본문은 재작성하지 않았다.

상환은 차변 고객 예금부채·대변 대출채권이며 원금 감소만큼 한도를 복원한다. 계좌/계정 잠금 뒤 확정 현금 잔액·원금을 확인하여 초과 상환을 거부하고 원금/현금을 음수로 만들지 않는다. 전액 상환도 ACTIVE를 종료하지 않으며 만기일이 지난 ACTIVE 계약도 상환 가능하다. FDS·연체 자체는 상환 차단 사유가 아니고 ACTIVE 현금 계좌와 명시적으로 확인된 재원만 차감한다.

repayment_clearance는 계약별 우선 채무 UNKNOWN/NONE/DUE와 자금 UNKNOWN/CLEAR/RESTRICTED의 TEST_FIXTURE 경계다. 앱 쓰기 권한은 없고 일반 Java 정책도 false다. 이자 원장이 없음을 NONE으로 추정하지 않는다. PHASE 05의 연체이자→미납 정상 이자→원금 충당과 원금 전용 재동의 정책을 연결할 자리이며 운영용 확인 구현은 아니다.

V005 사전 실행에서 CASE 괄호 문법을 수정했다. 이전 jar가 남아 적용 시도가 실패했으며 최신 jar 재생성 후 적용·재실행에 성공했다. 실제 성공 이력은 001~005 각 1건이고 적용 완료 파일을 사후 수정하지 않았다.

## 3. 트랜잭션·동시성·멱등성

동일 DataSource/READ COMMITTED와 V004 잠금 순서(멱등→계약→확인/연결→현금 계좌→계정 정렬→새 분개)를 유지한다. 정상 경로에서만 원금·POSTED 분개·성공 결과가 함께 저장되며 중간 오류면 키 확보까지 롤백한다. 성공만 영구 저장하고 실패 자동 재시도는 없다.

키 범위는 회원·거래 유형·키다. 인출과 상환은 같은 문자열 키를 독립적으로 사용하며 동일 유형의 다른 금액/계약은 충돌한다. 기존 성공 조회는 소유 확인 후 원래 결과를 반환한다. 응답 유실/commit 불확실은 같은 키로 복구해 이중 차감하지 않는다.

## 4. 실제 검증

- Java 65건 통과: 기존 60건 + 원화 입력 1건 + 실제 앱 계정 상환/정책/롤백/commit 응답 유실 4건. 실패·오류·skip 0, bootJar 성공.
- PostgreSQL 145건 통과: 기존 121건 + 상환/통합 24건. 실패·오류·skip 0.
- 500만원 한도에서 300만 인출→100만 상환→200만 인출→400만 상환 결과 원금/현금 0·가용 한도 500만·ACTIVE. 모든 확정 분개/성공 결과 정합성 검사 통과.
- 1원·부분·전액·전액 후 재인출·만기 후 상환, FDS/연체 제한 중 명시적 정상 재원 상환, 동결/미확인/우선 채무 거부를 확인했다.
- 별도 연결의 동일 키·다른 키·원금 초과·현금 초과 동시 상환, 동일 계약 인출/상환 동시 실행을 검증했다.
- SQL 6지점 실패 롤백/동일 키 재처리와 Java 금융 DML 후 예외·실제 commit 뒤 응답 유실 복구를 확인했다. 실패 주입과 양성 정책은 테스트에만 존재한다.
- V004 원금/단독 기장/권한/결과 불변성 회귀를 그대로 실행했다. 기존 9개 테이블의 시작 PK별 값은 변경/유실 0건이다. 실제 commit이 필요한 새 UUID 증거는 보존하고 단일 연결 fixture·임시 DDL은 롤백했다.

## 5. 파일 및 보호 범위

신규 9개는 [FILES.md](FILES.md)에 있다. 수정 14개·삭제 0개, 총 관리 파일 107개다. 수정 경로는 credit-extension 기준이다.

```text
AGENTS.md
README.md
credit-api/src/main/java/credit/common/exception/GlobalExceptionHandler.java
credit-api/src/main/java/credit/config/ContractConfiguration.java
credit-api/src/main/java/credit/drawdown/domain/DrawdownError.java
credit-api/src/main/java/credit/drawdown/service/DrawdownService.java
credit-api/src/test/java/credit/drawdown/DrawdownPostgresTest.java
docs/API_SPEC.md
docs/ARCHITECTURE.md
docs/DB_DESIGN.md
docs/FILES.md
docs/PRODUCT_POLICY.md
docs/PROGRESS.md
docs/TEST_SCENARIOS.md
```

기존 팀 파일·DB1/DB2/DB3·Redis·AWS·FDS/AI Worker·인증 설정·SOLAPI는 접속/수정하지 않았다. 비밀/암호문을 출력하지 않았고 Python/Redis/Docker/WSL 설치도 없다.

## 6. 남은 사항과 PHASE 04

현재는 독립 테스트 원장의 원금 전용 상환이다. 실제 이자/연체 채무 확인·우선 충당·외부 동결 재원 검증·실고객 인증/약정/공개 API는 없다. 일반 실행은 Fail-Closed이며 이자 미구현을 운영상 무채무로 주장하지 않는다. 실무 확인은 실제 재원 제한과 상환 허용 범위, 이자 충당/원금 전용 동의, 외부 제한과 독립 DB의 분산 동시성에 필요하다.

금융 엔진 통합 기반은 준비됐고 사용자 승인 후 PHASE 04로 진행할 수 있다. 다음 단계는 자동 착수하지 않는다.

<details>
<summary>이전 PHASE 03-02와 이전 단계 기록</summary>

# PHASE 03-02 — 테스트 원장 대출 인출 엔진 구현·검증 결과

독립 테스트 계좌만 지급한다. 실제 Fink 고객/계좌·인증·FDS·SMS·Redis·AWS 연결과 공개 인출 API는 없다. 원금 상환·이자·연체/만기 자동 처리·AI·화면은 다음 승인 단계다.

## 1. 기준선과 확정 정책

- hyunmin, HEAD `20939aeafccba63cae9866e04c5ee882c3b8dc1f`, 누적 사용자 커밋 6개, 시작 관리 파일 84개, 작업 트리/스테이징 비어 있음.
- Git fetch/pull/merge/rebase/브랜치 생성/add/commit/push는 수행하지 않았다. 변경은 credit-extension 안으로 제한했다.
- 기존 조사·V001/V002/V003을 재사용했다. 전용 DB는 중지·stale PID 상태여서 start 도구가 실제 pg_ctl 상태를 확인하도록 보완 후 해당 클러스터만 기동했다.
- 사용자 추가 승인: 서울 만기일 00:00 차단, 잠금 후 최신 시각 기준 관측 60초 미만, FDS·동결·미해결 소명·연체 모두 확인. 미래·미확인·정확히 60초 이상은 거부.
- 성공만 영구 멱등 저장한다. 업무 거절/확정 롤백은 키를 점유하지 않고 무조건 자동 재시도하지 않는다. 성공 재전송은 소유 확인 후 원래 결과를 반환하고 현재 상태를 새 인출처럼 재적용하지 않는다.
- 커밋 불확실/응답 유실은 실패로 확정하지 않고 같은 키로 확인한다. 실패는 requestId/구조화 로그로 추적하고 감사 테이블은 추가하지 않는다.
- 60초는 실제 FDS와 신규 DB 사이 분산 동시성을 해결하지 않는다. 미상환 계약 슬롯은 새 활성화를 구현하지 않아 후속 과제로 유지한다.

## 2. 핵심 클래스와 처리 흐름

| 코드 | 역할 |
|---|---|
| DrawdownRequest | 계약 UUID·양의 정수 amount·키만 입력. 고객/지급 계좌/FDS 플래그를 받지 않음. Won 재사용, 1원 허용 |
| DrawdownResult | 원래 거래/분개/지급·원금/한도/당시 지급 잔액/버전/시각을 재전송할 불변 결과 |
| DrawdownError·DrawdownViolation | 안전한 업무/기술 오류. SQL·비밀·원인 텍스트를 외부에 노출하지 않음 |
| TrustedActorProvider·EligibilityProvider | 신뢰 주체·네 제한의 입력 경계. 일반 구현은 주체 미구성/관측 UNKNOWN, 양성 구현은 테스트에만 존재 |
| DrawdownService.drawdown | 추적 ID 확보→멱등 확보→계약 잠금/소유 확인→기존 성공 복구 또는 최신 조건 검증→DB 실행→commit |
| DrawdownRepository | 같은 JDBC 트랜잭션에서 reserve/execute 함수 및 원금 잔액 조회. 트랜잭션 없으면 JDBC 접근 전 거부 |
| ContractConfiguration | 기존 DataSource·트랜잭션 관리자 재사용, DB 명시 활성화 시에만 새 Bean 구성 |

잠금 획득 후 Java Clock으로 서울 날짜·60초를 평가한다. Java는 기존 DrawdownEligibility/LoanContract를 재사용해 한도와 제한을 검사한다. DB는 계좌 잠금 대기까지 끝난 뒤 자체 최신 시각과 동일 규칙을 다시 확인한다. 지급 계좌는 계약별 서버 고정 연결에서 소유/CASH/KRW/예금부채 계정 여부를 검증한다.

멱등 범위는 회원·DRAWDOWN·키이며 계약 UUID·정수 정규화 금액을 비교한다. 1.000과 1은 같은 요청이다. 성공 재전송은 권한을 확인하되 현재 제한·만기·잔여 한도를 다시 승인 조건으로 적용하지 않는다.

## 3. V004와 보호 변경

V001~V003은 수정하지 않고 V004__atomic_drawdown_engine.sql을 추가했다. 새 테이블은 contract_payout, drawdown_eligibility, drawdown_operation 세 개다. 기존 원장/계약 테이블을 중복 생성하지 않았고 현금 잔액 테이블도 만들지 않았다.

V003의 일괄 차단을 단순 제거하지 않았다. 앱 직접 원금 UPDATE·원금 계정 단독 기장·관측/지급/성공 결과 변조는 계속 거부한다. 앱에는 새 테이블 SELECT와 권한 제한 진입 함수 2개 EXECUTE만 있다. SECURITY DEFINER 소유자는 기존 migrator이고 안전한 search_path·정적 SQL을 사용한다.

현재 역할·현재 xid8·EXECUTING 요청·원금 전후/버전·대응 분개가 맞는 함수 내부 변경만 허용한다. 앱이 조작할 수 있는 GUC는 허용 근거가 아니다. 지연 제약은 결과 없는 인출 원장·원장 없는 성공·미완료 상태 commit·차대/계정/금액/원금 불일치를 거부한다. V002 POSTED 불변성을 유지하고 성공 결과도 불변이다.

V004는 격리 트랜잭션에서 1원/복수 인출·재전송·지연 검사·직접 변경 거부를 사전 확인하고 DDL/자료를 롤백한 뒤 실제 Flyway로 적용했다. V004 포함 bootJar 재실행에서도 성공 이력 001~004 네 건이 유지됐다. 이후 V004도 수정하지 않았다.

## 4. 트랜잭션·경합·멱등

Spring TransactionTemplate의 READ COMMITTED 한 트랜잭션, 같은 DataSource 바인딩 연결을 사용한다. 실제 테스트에서 자격/계약 조회·두 DB 함수까지 연결 1개임을 확인했다. 기존 다른 격리수준을 조용히 수용하지 않는다.

잠금 순서: 멱등 행→계약→관측/지급 연결→고객 계좌→원장 계정 UUID 정렬→요청의 새 분개. 멱등 테이블 계약 FK는 지연시켜 키 확보 중 FK KEY SHARE를 먼저 잡고 FOR UPDATE 승격에 경합하는 경로를 피했다. 잠금 대기는 5초로 제한하며 기술 실패를 성공으로 바꾸거나 자동 재시도하지 않는다. 향후 상환도 같은 순서가 필요하다.

DB 실행 순서는 최신 자격/한도/기존 원장 검사→EXECUTING 준비→DRAFT 분개→차변 대출채권/대변 예금부채 두 행→POSTED→원금/버전 갱신→파생 예금 잔액·SUCCEEDED 결과→정합성→commit이다. 원금과 지급 잔액의 원천은 확정 원장이다. 성공 결과의 당시 잔액은 현재 잔액 저장소가 아니다.

PENDING/EXECUTING은 트랜잭션 내부 상태이며 commit할 수 없다. 실패 시 금융 변경과 멱등 확보가 모두 롤백된다. commit 후 응답 유실은 outcome unknown/같은 키 재확인으로 처리한다. 성공 조회 때는 현재 자격과 무관하게 원래 결과를 반환한다. DB 함수의 역할은 정합성 경계이며 실제 JWT 인증이나 외부 FDS 원자성까지 보장하지 않는다.

## 5. 실제 검증과 실패 기록

| 검사 | 최종 결과 |
|---|---|
| Java 전체 | 60건, 실패/오류/skip 0. 기존 46 + 새 입력/시간/응답 7 + 실제 인출 7 |
| 실제 PostgreSQL | 121건, 실패/오류/skip 0. 기존 77 + 신규 44 |
| 정상 | 1원·추가·전액·원금/잔여 한도·예금 지급·차대 및 확정 원장 일치 |
| 거부 | 잘못된 금액·한도·상태·시작/만기·각 제한/미확인·미래/60초·소유/계정 유형·기존 불일치 |
| 멱등/경합 | 동일 키 동시 1건, 60만+60만 최대 1건, 30만+40만 2건, 서로 다른 계약 분리, 실패 후 같은 키 재처리 |
| 시간/권한 | 계약 잠금 대기 후 Clock 61초 전진 시 만료, 계좌 잠금 뒤 확인, 다른 고객 접근 거부, 일반 제공자 미구성 거부 |
| 장애 | SQL 6지점 임시 트리거 실패의 전체 롤백, JDBC 금융 DML 후 예외 롤백, 실제 commit 뒤 응답 유실 복구 |
| 보호 | GUC 위조·직접 원금·단독 기장·관측/결과/지급 변조·앱 트리거/role 우회 거부, 확정 원장/결과 불변 |
| 빌드 | Java 17·기존 Boot/Gradle·오프라인 캐시·bootJar 성공. 의존성/설치 추가 없음 |

첫 PostgreSQL 실행은 119건 성공·1건 테스트 준비 실패였다. 유효 fixture의 지연 이벤트가 남은 상태에서 ALTER할 수 없어, 이벤트를 검사한 뒤 임시 불일치를 주입하도록 테스트만 수정했다. Java 첫 실행은 새 계좌번호가 기존 varchar(40)을 넘어 7건이 fixture 단계에서 실패했다. 하이픈 없는 UUID 계좌번호로 고친 뒤 최종 전체 통과했다. 적용된 V004를 고쳐 실패를 우회하지 않았다.

장애 트리거는 테스트 트랜잭션의 pg_temp 함수와 임시 DDL로만 만들고 롤백한다. Java 장애 Proxy·양성 관측 제공자·가짜 오류 Controller도 src/test에만 있다. 마지막으로 불확실 결과 로그 표기를 unknown으로 명확히 하고 bootJar를 다시 생성했다. 금융 코드의 전체 60건 성공 결과는 위 XML에 보존하며 로그 표기만으로 전체 DB 테스트를 반복하지 않았다.

## 6. 데이터·파일·기존 시스템 보호

시작 데이터는 회원 2·현금 계좌 0·원장 계정 39·분개 18·분개 행 40·계약 2였다. 시작 PK별 값의 변경/유실은 모두 0건이다. 기존 DB1/DB2/DB3·Redis·FDS/AI/Worker·AWS·금융 API·SOLAPI에 접속하거나 수정하지 않았다.

실제 commit 증거는 PHASE03_02 접두사·UUID로 격리해 보존했고 단일 연결 fixture는 롤백했다. 종료 건수: 회원 34, 고객 계좌 28, 원장 계정 137, 분개 62, 분개 행 132, 계약 34, 지급 연결/관측 각 28, 성공 거래 26. 거래 테이블에 남은 상태는 SUCCEEDED뿐이며 실패/미완료 자료를 영구 저장하지 않았다.

신규 14개는 [FILES.md](FILES.md)에 있다. 수정 18개·삭제 0개이며 아래는 credit-extension 상대 경로다.

```text
AGENTS.md
README.md
credit-api/src/main/java/credit/common/exception/GlobalExceptionHandler.java
credit-api/src/main/java/credit/common/log/RequestLogFilter.java
credit-api/src/main/java/credit/config/ContractConfiguration.java
credit-api/src/main/java/credit/contract/domain/EligibilityObservation.java
credit-api/src/test/java/credit/OfflineApplicationTest.java
credit-api/src/test/java/credit/contract/LoanContractTest.java
database/pg_runtime.py
database/run_contract_java_tests.py
docs/API_SPEC.md
docs/ARCHITECTURE.md
docs/DB_DESIGN.md
docs/ENVIRONMENT.md
docs/FILES.md
docs/PRODUCT_POLICY.md
docs/PROGRESS.md
docs/TEST_SCENARIOS.md
```

비밀은 DPAPI/메모리/테스트 하위 환경에만 두고 출력·커밋하지 않는다. DB 실행 데이터·JUnit XML·로그·캐시·가상환경·빌드 산출물은 제외한다. 실제 금융 API·SMS·설치·스테이징·커밋·푸시는 없다.

최종 파일 검증: 관리 대상 98개(신규 14·수정 18·삭제 0), UTF-8 텍스트 97개, 로컬 링크 56·앵커 2 정상, FILES 목록 중복/누락 0. tracked/cached diff --check와 신규 14개별 공백 검사 통과. V001~V003 해시 보존, jar의 V001~V004 일치, 테스트 클래스/장애 Proxy/비밀의 jar 포함 없음. 두 .gitignore와 기존 팀 파일은 무변경이다. 실제 비밀번호 3개 메모리 비교·비밀 패턴 검출 0, Git 제외 35개 사례 통과, 관리 파일의 잘못된 제외 0. 루트 pytest 캐시는 없다.

## 7. 남은 사항과 PHASE 03-03

원금 상환·이자/연체 충당·일별 이자·자동 납부/만기·신청/심사/약정/OTP·실제 고객 API·Fink 계좌/인증/FDS 연결·Redis·AI·화면은 구현하지 않았다. 일반 실행은 여전히 Fail-Closed다. 외부 제한 관측 직후 변경되는 분산 경합은 해결하지 않았다.

사용자 승인 후 상환 엔진을 설계·구현할 기반은 준비됐다. 새 마이그레이션으로 원금 감소와 일반 상환 충당·실제 출금 재원·중복 방지·동일 잠금 순서를 확장하고, 원금 전용 요청의 미납 충돌 정책과 연결해야 한다. 이번 보고가 다음 단계 승인은 아니며 자동 진행하지 않는다.

<details>
<summary>이전 PHASE 03-01 및 이전 단계 기록</summary>

# PHASE 03-01 — 여신 계약 및 원장 도메인 기반 결과

이 문서 상단이 현재 결과이고 하단 접힌 내용은 이전 단계 기록이다. 실제 인출·상환·이자·연체·만기 자동 처리, 신청·심사·OTP·기존 인증/자금 연동은 구현하지 않았다. 정책은 교육용이며 실제 금융기관 약관이나 법적 기준이라고 주장하지 않는다.

## 1. 작업 전 Git 상태

- 브랜치 hyunmin, HEAD `c63c2ad723cd636fc94890eb0f5f369fc3006a8f`, 작업 트리·staged diff 없음.
- 최근 사용자 커밋: `19dd226` 독립 API·마이그레이션, `de0c12f` 독립 AI·검증 도구, `c63c2ad` 정책·환경 문서.
- 사용자가 feature/credit-line 첫 커밋을 Fast-forward 이전하고 브랜치를 삭제한 뒤 세 커밋·푸시를 직접 완료했다고 보고했다. 이번 작업은 hyunmin에서 계속하며 Git 네트워크·통합·스테이징·커밋·푸시를 수행하지 않는다.

## 2. 로컬 main 대비 차이와 영향

로컬 origin/main은 `b8bf4077c09c41aedf5212e05d77232d4234aa6e`다. 커밋 그래프는 Behind 44/Ahead 3이고 이는 파일 47개 차이라는 의미가 아니다. 로컬 tree 직접 비교에서 credit-extension 밖 차이는 27개 경로로 법규 도우미·채팅, Python rule 모듈·의존성, 직원 화면, 관련 SQL/문서가 중심이다. 신규 여신 68개는 별도 추가 파일로 구분했다.

SecurityConfig·incident·transfer·internal ledger·두 서버 build.gradle의 비교는 차이 없음(exit 0)이었다. CaseCheckService의 권한 검사 isMine 추출과 RuleController의 대화 조회/삭제 추가는 읽기만 했으며 기존 동결·소명 상태를 새로 정의하거나 여신에 연결하지 않았다. origin/main의 운영 최신 상태나 팀원 Shadow 통합 완료를 이번 조사로 보장하지 않는다. fetch·checkout·merge·rebase·pull을 하지 않았다.

## 3. 정책·설계 대조와 추가 확정

사용자가 추가 질문에 세 기준을 모두 승인했다: 약정 한도도 100,000원 단위, 정상 연이율 0~12%, 기본 만기 start.plusYears(1)과 윤일의 다음 해 2월 28일 처리. PRODUCT_POLICY.md에 반영했고 나머지 P/D/S/T 정책을 변경하지 않았다.

기존 DB_DESIGN의 V003 상품/신청 순서안과 달리 이번 승인 범위에 따라 V003 계약 기반을 먼저 만들었다. 별도 loan_position 대신 한도·원금을 한 행에 두어 교차 테이블 한도 CHECK 문제를 피했다. 예약 엔진은 없고 가용 한도는 약정-원금 파생 값이다. 실제 심사/OTP/청구/이자 정산을 구조적 상태 전이와 혼동하지 않는다.

## 4. 도메인 클래스와 역할

| 클래스 | 필요한 이유·역할 |
|---|---|
| LoanContract | 불변 계약 snapshot. 식별자·원금 계정·한도·원금·상태·날짜·금리·납부일·시각·version을 검증하고 availableLimit를 계산 |
| Won | BigDecimal 원화 정수화. 소수 금액을 임의 반올림하지 않고 거부 |
| ContractStatus | AGREEMENT_PENDING/ACTIVE/CLOSED. 연체·FDS를 혼합하지 않는 구조적 전이 그래프 |
| ContractViolation | SQL/비밀을 담지 않는 내부 오류 코드 |
| EligibilityObservation | 고객·FDS/연체·관측/확인 상태의 분리된 입력. 실제 기존 시스템 어댑터는 없음 |
| DrawdownEligibility | ACTIVE·계약 날짜·잔여 한도·현재 검증된 제한 정보의 사전 조건 평가. 실행/예약/자금 이동 아님 |
| ContractConfiguration | 신규 DB 명시 활성화일 때만 JdbcTemplate·트랜잭션 관리자·Repository/Service 생성 |

금액·금리는 BigDecimal이며 double/float를 사용하지 않는다. 원화는 scale 0 무손실, 금리는 최대 12자리 무손실 표현을 사용한다. 소수 일별 이자 계산·HALF_EVEN·청구 절사 엔진은 아직 없다. 업무 날짜는 주입 Clock과 Asia/Seoul로 평가한다.

## 5. 상태와 금융 불변식

한도 500,000~30,000,000원·100,000원 단위, 0<=원금<=한도, 금리 0~0.12, 납부일 1~28, 1년 기본 만기를 Java와 DB가 검증한다. 가용 한도는 중복 저장하지 않으며 원금 1원 snapshot도 표현해 최소 약정 한도를 최소 인출액으로 해석하지 않았다.

구조적 전이는 AGREEMENT_PENDING→ACTIVE→CLOSED뿐이다. CLOSED/대기 상태의 원금은 0이어야 한다. 원금 0 자체는 ACTIVE를 종료하지 않는다. 만기 도래로 상태·슬롯을 자동 해제하지 않는다. 최종 미납 이자 정산·해지 동의가 없어 Service는 실제 활성화/해지를 거부한다.

제한 어댑터 미구현 상태에서는 Service.assessDrawdown이 UNKNOWN으로 거부한다. 도메인의 ELIGIBLE_PREREQUISITES는 현재 신뢰할 수 있는 관측을 명시적으로 준 테스트에서만 나온 사전 조건 결과이며 인출 승인·분산 원자성 보장이 아니다. freshness TTL은 미확정이며 임의로 만들지 않았다.

## 6. 신규 테이블·제약·원장 연결

V003의 credit.loan_contract 1개를 추가했다. test_member FK, 전용 원금 ledger_account UNIQUE FK, 필수 값·금액·날짜 CHECK, 회원당 ACTIVE 1개 부분 UNIQUE, 회원/만기 인덱스가 있다. 기존 ledger/journal/line 테이블을 중복 생성하지 않았다.

전용 원금 자산 계정의 확정 분개 잔액과 used_principal을 지연 제약으로 대조한다. 현재 실제 원금 거래 엔진이 없으므로 원금 직접 변경·연결 계정의 추가 기장/확정·계정 정의 변조를 차단한다. 계정 바인딩과 원장 쓰기에 같은 계정 행의 실제 no-op UPDATE를 사용한다. 다음 거래 단계는 새 마이그레이션에서 이 임시 차단을 대체하면서 한 트랜잭션 원금/분개 정합성·순서·멱등성을 완성해야 한다.

version은 정확히 1씩 증가하고 시각 역전·키/약정조건 변경·계약 삭제는 거부한다. app의 DDL·TRIGGER·TRUNCATE·DELETE 권한을 주지 않았고 migrator와 분리했다. SQL 상태 전이 그래프만으로 신청·심사·OTP·정산 승인이 검증되는 것은 아니다.

## 7. 마이그레이션과 접속 보호

신규 클러스터는 이미 실행 중이었고 전용 도구로 127.0.0.1:15432, fink_credit_dev, 전용 데이터 경로, PostgreSQL 18.1을 확인했다. 적용 전 이력은 V001/V002였고 신규 계약 테이블은 없었다.

Flyway V003 최초 적용 및 재실행 성공, 이력 001/002/003 각 1건이다. V001/V002 소스는 수정하지 않았으며 최종 bootJar에도 V003을 포함했다. clean·baseline·JPA DDL·자동 Schema 생성은 여전히 비활성이다.

pg_runtime.connection은 서버 주소·포트·DB·역할·marker를 확인하고 실패 시 닫는다. DB 신원 확인 후 rollback해 테스트의 SET TRANSACTION을 방해하지 않는다. marker 생성 전 전용 bootstrap은 별도로 보존하고 이번에는 실행하지 않았다. 비밀번호는 DPAPI·메모리·하위 환경변수에만 두며 암호문/원문을 출력하지 않았다.

## 8. Repository와 Service

ContractRepository.findById/findForUpdate는 명시적 JDBC로 snapshot을 읽는다. findForUpdate/saveTransition은 실제 트랜잭션이 없으면 JDBC 접근 전에 거부한다. saveTransition은 구조적 전이 검증 후 contract_id·기존 status·version 조건으로 UPDATE하고 저장 행 수가 1이 아니면 VERSION_CONFLICT다. 생성·인출·원금 변경 메서드는 없다.

ContractService.get은 조회, assessDrawdown은 미확인 상태의 차단, changeStatus는 행 잠금·버전·전이 검증 뒤 미구현 승인/정산 workflow 거부다. 상태 저장의 성공 경로는 테스트 fixture에서만 호출했다. 인증·소유권 검증이 없는 조회를 공개 HTTP API로 노출하지 않았다. 오류 본문 {code,message}와 기존 보안 경로는 유지했다.

## 9. Java 단위·빌드 검증

- Java 17·Spring Boot 4.2.0·Gradle 8.14.3 유지, 새 프레임워크·의존성 추가 없음.
- 초기 외부 연결 없는 빌드·테스트 성공. 이후 안전성 검사 추가 후 최종 전체 검증에서 46건 통과·실패/오류/skip 0.
- 구성: 기존 25건 + 도메인 16건 + Repository 무트랜잭션 보호 1건 + 실제 DB 4건.
- Java 17 class major 61과 bootJar의 최신 V001/V002/V003 리소스를 확인했다.
- Build.ps1은 이 PC 실행 정책으로 막혔다. OS 정책을 바꾸지 않고 설치된 JDK17과 전용 gradlew.bat를 직접 사용했다.

## 10. 실제 PostgreSQL 검증

총 77건 통과: 신규 계약 44건 + 기존 원장 회귀 33건, 실패/오류/skip 0. 최소/최대·금액 단위·분수/NaN·음수/초과 원금·금리·납부일·NOT NULL·PK/FK/UNIQUE·윤일/월말·상태/버전·기장 차단·정합성·권한·롤백을 실제로 검증했다.

동시 ACTIVE 생성에서 다른 트랜잭션의 잠금 대기를 확인했고 한 건만 성공/다른 한 건 23505였다. 동시 상태 CAS는 한 건만 갱신/나머지 0행이었다. 모든 원장 바인딩 경합·격리수준을 검증했다고 확대하지 않는다.

최초 루트 경로 실행은 pg_runtime import 경로 오류로 수집 단계에서 실패했다. database 작업 경로에서 재실행하여 77건 통과한 결과를 기록했다. SQL 실패를 성공으로 간주하거나 실패 검사를 삭제하지 않았다.

그 최초 실패 실행이 루트 .pytest_cache를 생성한 것도 최종 검사에서 발견했다. 생성 시각·두 실패 테스트 경로·표준 pytest 파일 목록을 확인하고 정확한 절대 경로와 링크 여부를 검증한 뒤 이번 작업이 만든 캐시만 제거했다. 기존 프로젝트 파일·기존 캐시를 삭제하지 않았고 최종 변경은 credit-extension 안으로 제한했다.

## 11. 회귀와 데이터 격리

기존 Java 25건·PostgreSQL 33건을 보존·실행했다. PostgreSQL 이력 테스트의 V001/V002 하드코딩만 현재 migration 파일 목록과 일치 검사하도록 갱신했다. 기본 컨텍스트의 DB/Redis/Flyway 외에 ContractRepository/Service도 생성되지 않음을 확인했다. Java 실제 DB 테스트 4건은 읽기/전이/버전/Service 차단 후 전체 fixture를 롤백했다.

기존 ledger_account 18·journal 9·journal_line 20의 PK별 값 해시는 모두 보존됐다. 종료 시 새 증거를 포함한 전체 건수는 test_member 2, customer_account 0, ledger_account 39, journal 18, journal_line 40, loan_contract ACTIVE/CLOSED 각 1이다. 신규 회원 이름 PHASE03_TEST 접두사와 UUID로 구분한다. 기존 레코드를 삭제하거나 같은 ID로 덮어쓰지 않았다. 동시성 테스트의 새 commit 증거는 정리하지 않고 보존한다.

## 12. 기존 시스템 영향

변경은 credit-extension에 한정한다. 기존 팀 Java/Python/Flutter/React·DB1/DB2/DB3·기존 Redis·AI/FDS/Worker·AWS·금융 API·SOLAPI·루트 .gitignore를 변경/호출하지 않았다. 새 설치·실제 문자·기존 인증 연결도 없다.

## 13. 파일 변경

신규 16개와 관리 파일 총 84개의 목록은 [FILES.md](FILES.md)에 있다. 삭제·이동은 없다. 수정한 기존 신규 여신 파일은 다음 14개다.

```text
AGENTS.md
README.md
credit-api/src/test/java/credit/OfflineApplicationTest.java
database/pg_runtime.py
database/tests/test_postgres.py
docs/API_SPEC.md
docs/ARCHITECTURE.md
docs/DB_DESIGN.md
docs/ENVIRONMENT.md
docs/FILES.md
docs/PRODUCT_POLICY.md
docs/PROGRESS.md
docs/STACK_ALIGNMENT.md
docs/TEST_SCENARIOS.md
```

DB 실행 데이터·DPAPI·JUnit XML·로그·가상환경·캐시·jar 산출물은 Git 제외 대상이다. add·commit·push를 수행하지 않았다.

최종 파일 검사는 관리 파일 84개·신규 16개·수정 14개·삭제 0개, UTF-8 텍스트 83개, Markdown 링크 55개·앵커 2개, FILES 목록 중복/누락 0개다. 정책 ID P14/D20/O16/S20/T16은 보존됐다. tracked/cached diff --check와 신규 파일별 no-index 공백 검사가 통과했고 외부 팀 파일·staged 변경은 없다.

제외 규칙 35개 사례가 통과했고 관리 파일 84개는 모두 추적 가능하다. 실제 비밀번호 3개를 메모리에서 후보와 비교한 결과 일치 0개이며 비밀 패턴도 미검출이다. 두 .gitignore는 변경하지 않았다. V001/V002 작업 전후 해시가 같고 적용된 V003 소스와 jar 리소스 SHA256은 058cad35b3347b9509a86e4ce7d486220a15235822ee8e4c1d64fad68ce471eb로 일치한다.

## 14. 미구현과 남은 문제

실제 인출/상환 API·원금 기장 엔진·이자/연체/자동 납부·만기 자동 처리·신청/심사/약정 OTP·Redis·Python 금융 분석/AI·Flutter/React·기존 인증/회원/자금 연동은 미구현이다. 금리 변경 이력·6개월 재산정도 향후 구현이며 현재 계약 조건은 직접 변경할 수 없다.

미납 이자 정산·해지 승인, 만기 미상환 활성 슬롯, 최초/최종 청구·장애 책임·경합 시각, 기존 동결 상태와 독립 거래 사이 원자성, 실제 제한 정보 freshness 규격이 남았다. Python 3.12·독립 Redis 미완료도 그대로다.

## 15. 이해해야 할 핵심 흐름

1. 테스트 fixture만 신규 테스트 회원·원금 계정·계약을 구성한다. 실제 고객 계약을 만들지 않는다.
2. 명시적으로 켠 전용 DB에서 Repository가 계약을 읽으면 LoanContract가 금융 불변식을 재검증한다.
3. availableLimit는 한도-원금이며 실제 인출 권한이 아니다. 서비스는 제한 정보를 모르면 거부한다.
4. 상태 저장 기반은 트랜잭션→행 잠금→버전/구조적 전이→조건부 UPDATE다. 현재 서비스는 승인/정산이 없어 UPDATE 전 거부한다.
5. DB는 동시 활성 계약·금액·버전·원장 잔액을 최종 검사한다. 실제 거래 엔진이 없는 동안 연결 계정의 기장을 막아 임의 잔액 변경을 방지한다.
6. 성공/거부·동시성·롤백·기존 데이터 보존을 단위 테스트와 실제 PostgreSQL로 각각 검증한다.

## 16. PHASE 03-02 조건

계약 기반 결과는 검토 가능한 상태다. 다음 단계는 사용자 승인 후 단일 DB 트랜잭션의 테스트 원장 인출/상환·원금 동기화·멱등성·잠금 순서부터 확장할 수 있다. V003 임시 기장 차단을 새 마이그레이션으로 대체하고 회귀 검증이 필요하다. 실제 고객 활성화·원금 전용/일반 상환 충당·기존 자금/FDS 연동은 필요한 정책·인증/조회 경계를 먼저 확정해야 한다. 이 보고가 다음 단계 착수 승인 자체는 아니다.

<details>
<summary>이전 PHASE 02·PHASE 02-FIX 기록 — 당시 상태</summary>

# PHASE 02 결과 및 PHASE 02-FIX 문서 복구 기록

기준일은 2026-12-26, 집 PC 기준이다. 아래 결과는 이전 실행 기록과 이번 문서 검증을 구분한다. 금융 업무는 미구현이며 기존 Fink 인프라·API·SMS를 실행하지 않았다.

## 1. Git과 파일 보존

이전 승인된 fetch 결과 HEAD는 `8c016904193c24f5a251c19250dc49e3361d2ad7`, origin/main은 `b8bf4077c09c41aedf5212e05d77232d4234aa6e`였다. 파일 차이 27개·credit-extension 충돌 0개로 당시 동일 tree 조건부 브랜치 생성은 보류했다.

PHASE 02-FIX는 사용자가 지정 HEAD 기준 feature/credit-line 생성을 별도 승인했다. 생성 직전 HEAD·동명 브랜치·신규 후보 해시를 검사하며 기존 hyunmin·main 포인터를 보존한다. 브랜치 생성 결과와 최종 검증은 아래 FIX 결과에 기록한다. 원격 병합·rebase·스테이징·커밋·푸시는 하지 않는다.

초기 골격의 관리 파일은 55개였고 최종 후보는 68개다. PHASE 01 문서 4개는 이동 전후 해시 일치를 확인했으며 기존 신규 API .venv도 보존했다. 이번 FIX의 변경은 지정 문서 13개·API_SPEC.md·AGENTS.md의 15개뿐이며 나머지 후보 해시를 보존한다. 전체 목록은 [FILES.md](FILES.md)에 있다.

## 2. Python과 의존성 검증

집 PC에서 ai-server 전용 venv와 독립 Python 3.12를 찾지 못했다. 학교의 3.12.2는 사용자 보고이며 이 PC의 실행 결과가 아니다. MySQL 번들 DLL은 독립 실행에 실패했고 사용하지 않았다. 무단 설치·기존 .venv 삭제 없이 진행했다.

현재 API .venv 3.15에서 테스트 2건·pip check·실제 HTTP Health가 통과했다. CP312 Windows용 요청 라이브러리 11개와 전이 의존성 포함 wheel 46개를 다운로드했지만 실제 3.12 설치·import·Health는 미실행이다. Pandas 2.3.3·LightGBM 4.7.0은 기존 명세와 맞췄고 나머지 미확인 버전은 학교 baseline 확보 후 재검토한다. API·ML·DB 도구 의존성을 분리했고 모델 학습은 0회다.

## 3. PostgreSQL 구축·권한

신규 PostgreSQL 18.1을 credit-extension/database/runtime/pg18, 127.0.0.1:15432, fink_credit_dev에 구성했다. credit_owner, fink_credit_migrator, fink_credit_app과 credit/credit_guard Schema·환경 marker를 만들었다. Windows 서비스로 등록하지 않아 재부팅 후 자동 기동되지 않는다.

기존 5432·C:/Program Files/PostgreSQL/18/data는 OS 메타데이터로만 확인했고 기존 DB에 접속하지 않았다. 신규 HBA는 새 DB·전용 역할로 제한했다. app의 DDL·트리거 비활성화·replication role·marker·Flyway 이력 변경을 거부함을 검증했다. 비밀번호는 named pipe·메모리·Windows DPAPI 암호문으로만 취급하며 명령행·평문 파일·Git·출력에 남기지 않았다.

## 4. Flyway와 실제 원장 제약 테스트

Java 17 비웹 기동으로 V001/V002 적용 후 재실행했고 성공 이력은 2건으로 유지됐다. marker 확인 전에 DDL을 수행하지 않으며 clean·baseline·자동 Schema·JPA 생성은 비활성이다. 적용된 V001/V002는 수정하지 않는다. demo fixture는 미실행이다.

신규 DB pytest 33건이 모두 통과했다. PK·FK·UNIQUE·CHECK·NOT NULL, 균형/불균형 분개, POSTED 수정·삭제·추가 거부, 행 잠금·롤백·중복 요청·계정 권한을 검증했다. 분개 확정과 행 추가의 양방향 READ COMMITTED 경합, revision 갱신에 따른 REPEATABLE READ 직렬화 실패 40001도 검증했다. 잘못된 DB URL은 Java에서 연결 전에 차단했다.

초기 status 검증은 서버 주소의 CIDR 표현 차이로 실패했으며 host(inet_server_addr())로 확인 방식을 고친 뒤 통과했다. 최초 실패를 성공으로 간주하지 않았다. 검증 종료 시 합성 journal 9건·journal_line 20건·ledger_account 18건, test_member/customer_account 각 0건을 기록했다. 이는 테스트 증거이며 실제 대출 데이터나 모델 학습 결과가 아니다. PHASE 02-FIX에서 재조회·추가 DB 테스트는 하지 않는다.

## 5. Redis·OS 조사

Docker Desktop·실행 가능한 WSL/Linux·전용 Redis는 미구성이다. WSL·VirtualMachinePlatform은 조사 당시 Disabled였다. Windows 11 Home, RAM 약 16GiB, C: 가용 약 48.5GiB를 확인했다. 가상화 WMI 결과가 혼재하므로 BIOS 상태를 단정하지 않는다.

OS 기능·관리자 권한·설치·재부팅은 실행하지 않았다. Compose는 이미지 버전·외부 비밀 파일 지정이 필요한 초안이다. 기존 Redis 주요 버전과 설치 승인이 남아 있으며 Redis 연결·PING 검증은 미완료다. 설치 명령 후보·영향·8~15GiB 추정 예산·대안은 [ENVIRONMENT.md](ENVIRONMENT.md)에 기록한다.

## 6. 빌드·테스트와 Health — 이전 실행 결과

| 검증 | 실제 결과 | 이번 FIX |
|---|---|---|
| Java 17·Boot 4.2.0·Gradle 8.14.3 빌드 | 성공, Java 테스트 25건 실패/오류 0 | 재실행하지 않음 |
| 신규 PostgreSQL pytest | 33건 실패/오류 0 | DB에 접속하지 않음 |
| 임시 Python 3.15 API | unittest 2건·pip check 통과 | 재실행하지 않음 |
| Python 3.12·ML import·모델 학습 | 미실행 | 설치·학습하지 않음 |
| Java·Python 실제 HTTP Health | 각 200 UP | 재기동하지 않음 |
| 기본 Java Readiness | 503, DB·Redis NOT_CONFIGURED | 이전 기록 확인 |
| 신규 DB만 켠 Java Readiness | 503, database UP·redis NOT_CONFIGURED | 전체 준비 성공으로 보고하지 않음 |

Java XML 25건과 .local/postgres-tests.xml의 33건 결과를 커밋 전 검증에서 확인했다. Python 2건은 앞선 실행 기록이 근거다. HTTP smoke는 새 프로세스만 시작·종료했고 기존 AI·Worker는 실행하지 않았다. Python 테스트의 HTTPX TestClient 전환 권고 경고는 남아 있으나 테스트 실패는 아니다.

## 7. 금융 정책과 서비스 규격

원금 전용 요청의 미납 충돌 거부·일반 상환 재동의, 충당 3단계, 09:00 납부/재시도, 기일 다음 날 00:00 연체, D+1 00:05 일별 이자, 소수점 12자리·HALF_EVEN·절사·이월·최종 절사를 문서에 반영했다. 정상 12%·연체 15% 상한과 이자용 차입 제한 등 이전 확정 정책도 유지했다.

정기 청구 기간 [직전 납부일, 이번 납부일), 00:10 청구 확정, 최초 납부일·만기 최종 정산·경합 시각은 [BILLING_AND_SCHEDULING.md](BILLING_AND_SCHEDULING.md)의 상세 설계안이다. 플랫폼 장애로 늦게 확정한 청구의 연체 책임·기일 조정 등은 미확정이며 임의로 금융 로직을 구현하지 않는다.

Java 21에서 17로, dev.fink.credit에서 credit로 통일했고 group은 com.bank다. 오류 본문은 기존 Fink처럼 code/message 두 필드이고 추적 ID는 헤더·로그에 둔다. 미래 API는 /api/customer/credit 및 /api/staff/credit 경로를 제안한다. JWT sub/role·양수 고객 ID 계약만 참고했고 실제 JWT·직원 권한 검증은 미구현이다. 기존 Flutter 앱·React 웹의 최종 통합이 목표이며 메뉴·인증 연계는 별도 승인 대상이다.

## 8. 기존 시스템 보호와 남은 조건

기존 tracked·staged diff는 없다. 기존 DB1/DB2/DB3·Redis·FDS·Shadow·AI·Worker·AWS·금융 API·SOLAPI에 접속·호출·수정을 하지 않았다. 기존 PostgreSQL 서비스와 신규 클러스터는 별도 경로·포트·프로세스로 분리했고 시스템 기본 Java·기존 의존성을 변경하지 않았다.

Python 3.12 전환, 기존 AI 실제 의존성 목록·Redis 주요 버전 확보, 독립 Redis 실행·Readiness 검증이 남아 있다. 최초/최종 청구·장애·경합·활성 슬롯 등의 상세 금융 해석과 FDS 상태 조회·신규 인출 간 분산 동시성도 후속 설계가 필요하다. PHASE 03 금융 업무 착수는 남은 경계를 검토한 뒤 별도 명시적 승인이 필요하다.

## 9. PHASE 02-FIX 복구 근거와 검증

커밋 전 검사에서 13개 문서의 한글이 실제 물음표로 치환된 것을 발견했다. 원인은 Windows PowerShell에서 한글 리터럴을 Python 표준입력 파이프로 전달하는 과정의 인코딩 변환이며 UTF-8 재디코딩으로 원문을 되살릴 수 없다.

사용자 대화의 확정 정책, 실제 구현 클래스·설정, 이전 테스트 XML·검증 기록을 근거로 손상된 문장을 재작성했다. 원래 문장의 정확한 표현·어순은 복구할 수 없으며 바이트 단위 원문 복원이라고 주장하지 않는다. ENVIRONMENT·FILES·PROGRESS 설명과 손상된 정책·추가 단락을 복구하고 당시 단계 기록은 아래에 보존한다. 근거 없는 버전·실행 성공·금융 결정은 추가하지 않았다.

API_SPEC.md는 실제 ErrorResponse·GlobalExceptionHandler·SecurityConfiguration 및 테스트 기준으로 수정한다. 과거 ApiError/ApiErrors/ApiExceptionHandler라는 클래스명은 현재 소스에 없고 테스트 이름 ApiExceptionHandlerTest만 남아 있다. 미인증 GET 401 UNAUTHORIZED와 설정상 권한 거부 403 FORBIDDEN을 구분하며 실제 인증 연동·403 통합 검증은 미완료로 명시한다.

AGENTS.md에 UTF-8 명시, PowerShell 파이프 주의, 저장 바이트 재읽기, 물음표·대체 문자 검사, 문서·구현 일치 규칙을 추가했다. .gitignore는 변경하지 않는다.

### FIX 브랜치 생성 결과

- feature/credit-line 생성 성공. HEAD는 승인된 8c016904193c24f5a251c19250dc49e3361d2ad7로 유지됐다.
- 기존 hyunmin은 같은 8c016904193c24f5a251c19250dc49e3361d2ad7, main은 214d582939f2c997faf881f92008e365a1269699로 보존됐다. backup-hyunmin-1130도 변경하지 않았다.
- 생성 직전·직후 후보 68개의 경로와 SHA256이 모두 같아 브랜치 전환 중 파일 유실·내용 변경이 없었다.
- 최초 시도는 샌드박스의 .git 참조 쓰기 제한으로 실패했다. 사용자 승인 범위에서 권한 확장 후 같은 조건을 재확인하여 생성했다. 강제 전환·원격 병합·rebase·스테이징·커밋·푸시는 하지 않았다.
- 권장 3개 커밋의 정확한 파일 분할과 의존 관계는 [FILES.md](FILES.md)에 기록한다. 빌드가 마이그레이션 리소스를 포함하므로 API와 V001/V002를 첫 단위에 함께 둔다.

### FIX 최종 커밋 전 검증 결과

| 검사 | 결과 |
|---|---|
| 복구 범위 | 요청한 손상 문서 13개, API_SPEC.md, AGENTS.md만 변경. 원래 표현·어순은 미확인이고 근거 기반 재작성 |
| UTF-8·한글 | 후보 중 텍스트 67개 UTF-8 strict 디코딩 성공. Markdown 16개에 물음표 치환·U+FFFD·비정상 제어문자 없음 |
| 문서 링크·앵커 | 로컬 링크 55개, 그중 앵커 2개 정상. FILES 목록은 후보 68개와 일치·중복 없음 |
| 정책 보존 | P14·D20·O16·S20·T16의 ID 전체 보존. 확정 정책·남은 제안 구분 검토 |
| API 정합성 | 미인증 GET 401, 설정상 권한 거부 403, code/message 두 필드·헤더 추적 ID, 미구현 API 구분을 소스·기존 테스트와 대조 |
| 제외 규칙 | git check-ignore 35개 사례 통과. 후보 68개 모두 추적 가능, 두 .gitignore 해시 변경 없음 |
| 민감정보 | 알려진 비밀 패턴 미검출. 실제 신규 DB 비밀번호 3개와 후보 68개를 메모리에서 비교해 일치 0개, 값 출력 없음 |
| Git 공백 | tracked·cached diff --check 통과. 신규 텍스트 67개도 개별 no-index --check 통과 |
| 기존 파일·코드·SQL | tracked·staged diff 없음. 이번 15개 문서 외 53개 후보와 적용된 V001/V002 해시 보존 |
| 실행 경계 | DB·Redis·HTTP·금융 API·SMS 접속/호출, 설치·빌드·DB 테스트 재실행 없음 |

민감정보 비교의 첫 DPAPI 호출은 샌드박스 사용자 차이로 실패했다. 현재 Windows 사용자 권한에서 암호문을 메모리로만 읽어 재검사했고 성공했다. DB 접속은 하지 않았다. 이 실패를 비밀번호 미검출 결과로 간주하지 않았다.

최초 커밋 후보는 총 68개이며 신규·수정·삭제의 Git 분류는 신규 미추적 68개·tracked 수정/삭제 0개다. 권장 커밋 1/2/3은 각각 31/22/15개로 중복 없이 완결하며 2는 1에, 3은 1·2의 실행 기록에 의존한다. 문서 손상과 API 불일치의 커밋 차단 사유는 해소됐다. Python 3.12·Redis 미완료와 남은 금융 설계는 기존 제한으로 명시되어 있으며 PHASE 03 완료나 착수 승인을 의미하지 않는다. add·commit·push는 수행하지 않았고 사용자가 직접 진행한다.

<details>
<summary>이전 PHASE 01 보완·PHASE 02 초기 골격 결과 — 당시 상태의 보존 기록</summary>

## PHASE 01 보완 및 PHASE 02 결과

- 기준일: 2026-12-26, Asia/Seoul.
- 상태: 독립 실행 골격·외부 연결 없는 검증 완료. DB/Redis 실구성·마이그레이션·금융 업무 미구현.
- 작업 브랜치: hyunmin (변경하지 않음).
- 시작 HEAD: 8c016904193c24f5a251c19250dc49e3361d2ad7.
- 시작 tracked/staged diff 없음. 미추적 PHASE 01 Markdown 4개만 존재.
- 승인 근거: 사용자의 PHASE 01 방향 승인 및 credit-extension 내부 PHASE 02 개발 지시. fetch·브랜치·DB 실행 승인은 포함하지 않음.

### 1. PHASE 01 보완 결과

| 항목 | 결과 |
|---|---|
| 기존 4개 문서 | 읽은 후 신규 docs로 이동·필요 부분만 갱신. 동일 문서의 중복 보관 없음 |
| DB_DESIGN.md | 16개 업무 영역, 전체 ERD, 핵심/후속 테이블·제약·인덱스·원장 불변식 |
| API_SPEC.md | Health 구현과 금융 API 설계안 구분, 권한·멱등성·상환 의도 |
| TEST_SCENARIOS.md | 환경·보호·Health 검증과 승인 후 DB/PHASE 03 시나리오 구분 |
| PROGRESS.md | 이 문서. 실제 결과·변경 경계·승인 절차 |
| AGENTS.md | 신규 프로젝트 범위·기존 시스템 보호·단계·설명/검증 지침 |
| .gitignore | 신규 비밀·venv·빌드·캐시·DB/Redis 데이터·로그 제외 |

정상 12%·연체 15% 상한, 약정+3%p, 미납 이자 자체 연체이자 미부과, 만기 경과 원금 연체금리, 정상/연체 중복 금지, 충당 순서, 다음 날 연체, 달력일, 매일 재시도, 소수점 12자리·절사·이월 정책을 PRODUCT_POLICY.md에 S01~S20으로 반영했다.

다음 해석은 금융 구현 전에 확인받는다.

- 고객 원금 지정은 의도이며 우선 채무를 건너뛰지 않는다. 원금 전용을 명시하고 우선 채무가 존재하면 거부·재동의를 제안한다.
- 매일 재시도 시각 09:00, 내부 나눗셈 HALF_EVEN은 제안이며 아직 채택하지 않는다.
- 최초/마지막 청구 범위·일 마감 처리 순서·윤일 계약 기간·활성 슬롯·금리 하한 등은 남은 상세 결정이다.

### 2. 디렉터리와 3. 파일

루트 [README](../README.md)의 트리와 [FILES.md](FILES.md)의 전체 파일 목록을 참조한다. 실제 이동 파일은 아래 4개뿐이다. 해시는 이동 직전/직후 동일했으며, 이후 승인 정책 보완은 신규 위치에서만 수행했다.

| 원본 (현재 비어 있음) | 새 위치 | 이동 검증 SHA256 |
|---|---|---|
| docs/credit/phase01/README.md | credit-extension/docs/PHASE01_OVERVIEW.md | 065CC11EC1B1FABEE1CCA36D8ECE6D04BD67DB2EAF30CF24E4D1541CD30C545D |
| docs/credit/phase01/PRODUCT_POLICY.md | credit-extension/docs/PRODUCT_POLICY.md | C0CC24E50542FE5F814F1F11650E055F6C4E13A0E71E24C6DBE74561D315DF6E |
| docs/credit/phase01/ARCHITECTURE.md | credit-extension/docs/ARCHITECTURE.md | 54252F7315F7E67E5C660650497845FA7F5EFB973F7BAEA5DE51DD85F4CCDE8B |
| docs/credit/phase01/ML_DESIGN.md | credit-extension/docs/ML_DESIGN.md | 2FE6706F0C200CC8DE807141C45BFDF71C14C0D762DDBDE9639CFDBB094DB16E |

### 4. Java·Spring Boot·Gradle

기존 두 서버는 Java toolchain 17·Boot 4.2.0·Gradle 8.14.3이다. 신규는 설치된 JDK 21.0.12.1 LTS·Boot 4.2.0·Gradle 8.14.3으로 구성했다. 공식 요구사항과 실제 빌드로 호환성을 확인했다. 기존 build.gradle·Wrapper는 변경하지 않았다. 신규 Wrapper 배포물은 공식 SHA256을 고정했다.

### 5. Python

credit-ai/.venv는 Python 3.15.0에서 독립 생성했다. FastAPI 0.168.5·Uvicorn 0.58.0·HTTPX 0.29.0과 전이 의존성을 설치하고 lock에 기록했다. 기존 ai-server 환경은 변경하지 않았다. 모델·Worker·ML 의존성은 없다. Python 3.15에서 향후 LightGBM·SHAP 등은 별도 호환 검증이 필요하다.

### 6. PostgreSQL·Redis와 7. 포트

실제 새 DB/Redis는 생성·기동·연결하지 않았다. PostgreSQL 18.1 바이너리만 확인했다. Docker·redis-server 명령은 없으며 전역 설치도 하지 않았다. 신규 PostgreSQL 클러스터와 Redis 설치/실행 방식은 [ENVIRONMENT.md](ENVIRONMENT.md)의 별도 승인 계획이다.

18080·15432·16380·18000·15173·14000은 OS 수신 목록 확인 시 미사용이었다. 기본 포트는 환경변수로 변경 가능하고 기존 일반 DB/Redis 포트·잘못된 DB명·역할·호스트는 보호 코드에서 거부한다. 기본 DB/Redis/Flyway는 비활성이다. HTTP smoke에서 18080·18000만 사용하고 직접 시작한 프로세스를 종료했다.

### 8. ERD·9. 제약·10. 분개

[DB_DESIGN.md](DB_DESIGN.md)에 전체 목표 ERD와 PK·FK·UNIQUE·CHECK·NOT NULL·인덱스를 정리했다. 후속 교차 계약/회원의 복합 FK, 원금/한도·현금 가용성, 회원별 활성 슬롯은 설계이며 아직 SQL로 만들지 않았다.

핵심 V001/V002 초안은 테스트 회원·고객 계좌·장부 계정·journal·line을 대상으로 한다. 확정 원장의 차대 합계·양수 한쪽 분개·통화·수정 금지와 부모 journal 행 잠금 설계를 담았다. 실제 PostgreSQL 제약과 경합은 승인 후 검증 대상이다.

분개 예시는 서비스 운영자 장부에서 대출 인출 시 원금 채권 차변/고객 현금 부채 대변, 이자 납부 시 고객 현금 부채 차변/이자 미수 대변이다. 이자용 추가 대출과 납부는 별도 journal·같은 operation·단일 DB 트랜잭션으로 설계했다. 애플리케이션 금융 트랜잭션은 구현하지 않았다.

### 11. Flyway

기존 DB에 연결될 수 있는 자동 초기화를 피하기 위해 라이브러리와 명시적 조건부 Runner를 구성했다. Spring Flyway 자동 활성화와 신규 migrations 플래그는 기본 false다. clean·baseline·자동 Schema 생성은 막는다.

흐름은 승인 플래그 확인→전용 URL·migrator·자격 검사→사전 생성 marker 조회→V001/V002다. marker는 별도 신규 클러스터 provisioning으로만 만든다. 실제 실행은 0회다. provisioning·fixture는 jar에 넣지 않으며 승인 계획에도 fixture 자동 적용은 없다.

### 12. 검증 결과

| 검증 | 실제 결과 |
|---|---|
| 신규 Wrapper 기반 Java test·bootJar | BUILD SUCCESSFUL |
| Java 테스트 | 25건, 실패 0·오류 0 |
| 기본 컨텍스트 | DataSource·RedisConnectionFactory·Flyway bean 없음 검증 |
| 연결 대상·마이그레이션 보호 | 실제 연결 없이 URL/역할/포트/승인/marker 오류 차단 검증 |
| 공통 오류·Clock·Health | 테스트 통과, 내부 예외 정보 응답 미노출 |
| Python unittest | 2건 통과 |
| pip check | No broken requirements found |
| 신규 Java 실제 HTTP /health | 18080에서 200 UP |
| 신규 Python 실제 HTTP /health | 18000에서 200 UP |
| 신규 Java 실제 HTTP /health/ready | 503 NOT_CONFIGURED, DB/Redis 비활성 |
| smoke 프로세스 | 이번 검증이 시작한 두 프로세스만 종료 |
| 문서·정책·배포물 | 로컬 링크 33개와 P14/D20/O16/S20 항목 확인, jar의 최신 V001/V002 포함·provisioning/fixture/비밀 파일 제외 확인 |
| Git·파일 경계 | 관리 파일 55개 모두 credit-extension 내부 미추적, tracked/staged diff 없음, 캐시·venv·빌드·로컬 로그 제외 확인 |
| PostgreSQL/Flyway/Redis 실연결 | 미실행. 연결 성공·DB 제약 성공으로 보고하지 않음 |
| 금융 업무·모델·SMS·기존 API | 미구현/미호출 |

검증 명령은 scripts/Build.ps1, credit-ai의 unittest·pip check, scripts/smoke_health.py다. 빌드 결과는 credit-api/build/reports/tests/test/index.html, XML은 build/test-results/test 아래에 있다. 신규 HTTP 로그는 .local에만 있다.

초기 제한된 네트워크에서는 의존성 조회가 실패했고, 허용된 공식 저장소 다운로드 후 빌드했다. 최초 테스트 컴파일의 Bean 메서드 접근 범위 문제는 신규 파일에서 수정했다. 최종 결과는 위 표와 같다. Python 테스트에는 HTTPX TestClient 경로의 향후 전환 권고 경고가 있으나 현재 테스트 실패는 아니다.

### 핵심 코드 설명

| 코드 | 필요한 이유·데이터 흐름·검증 |
|---|---|
| CreditApplication | 별도 패키지만 스캔하는 기동점. 기존 Bean·스케줄러를 불러오지 않음 |
| CreditProperties·InfrastructureSafety | 비밀의 문자열 노출을 막고 객체 생성 전 전용 대상·역할·포트 검사. 네트워크 없는 단위 테스트 |
| InfrastructureConfiguration | 명시적 opt-in일 때만 JDBC·Redis 연결 객체 구성. 기본 객체 부재 테스트 |
| MigrationConfiguration·MigrationSafety | 운영자 실행 승인과 marker 확인 전 DDL 방지. 가짜 JDBC로 실패 순서 검증 |
| BusinessTimeConfiguration | 업무 날짜의 기준을 Clock으로 주입. 서울 날짜 경계 테스트 |
| HealthController | 생존과 준비 구분. 기본 Health는 외부 I/O 없음 |
| 초기 오류 처리·SecurityConfiguration | 예외 상세 미노출, 구현하지 않은 금융 경로 거부, 기본 임시 로그인 사용자 없음. 현재 오류 클래스명은 ErrorResponse·GlobalExceptionHandler |
| credit_ai.app | 모델·Worker가 없는 Health 골격. import 부작용 없는 인프로세스 테스트 |

현재 실행 코드에 금융 동시성·멱등성 로직은 없다. 원장 SQL 초안·DB/API 설계에서 해당 요건을 명시했으며, PHASE 03 구현·실제 DB 승인 후에 검증한다. 면접 설명에서도 설계와 구현·실행 검증을 구분한다.

### 13. 기존 시스템 영향

기존 tracked 파일·DB·Redis·AWS·FDS·Shadow·start.py·job_worker.py·금융 API·SOLAPI는 변경·연결·실행하지 않았다. 신설 파일·설치·캐시·서비스는 credit-extension 내부다. 기존 Gradle 실행 파일·Wrapper 파일과 PostgreSQL 버전 정보는 읽기만 했다.

### 14. Git

기존 tracked/staged diff는 없다. 신규 변경은 credit-extension의 미추적 파일뿐이며 add·commit·push·merge를 하지 않았다. 브랜치와 HEAD는 시작 기준을 유지한다. PHASE 01 원본 위치에는 중복 파일을 남기지 않았다. 원격 fetch는 하지 않아 서버 최신 상태는 미확인이다.

### 15. 별도 승인 요청

[ENVIRONMENT.md](ENVIRONMENT.md)의 실행 계획을 승인받아야 한다.

- A: git fetch origin과 분기 기준 재확인. 같은 tree일 경우 feature/credit-line을 새로 생성하되 main/hyunmin 참조를 이동하지 않는 절차. 기준이 달라지면 새 SHA·차이를 다시 보고한다.
- B: 신규 127.0.0.1:15432 클러스터·fink_credit_dev·전용 역할/Schema/marker 생성과 V001/V002 적용. 기존 DB에는 접속하지 않는다. fixture는 별도 승인이다.
- C: Docker 신규 설치/컨테이너 또는 별도 WSL/Linux Redis 중 실행 환경 선택과 설치·기동 승인. 구체 경로·명령은 방식 선택 후 제시한다.

현재 이 승인들을 받았다고 간주하지 않는다.

### 16. PHASE 03 착수 조건

남은 금융 해석·재시도/반올림·날짜 규칙, 승인 후 신규 PostgreSQL 제약 검증, 독립 Redis 실행 방식, 고객·직원 인증과 기존 FDS 상태 조회 경계를 확정한다. 그 후 명시적으로 금융 업무 구현 승인을 받아 신청·심사·계약·원장부터 단계적으로 개발한다. 현재 결과는 실제 마이너스통장 서비스 완성이나 운영 배포가 아니다.

</details>

</details>

</details>

</details>
# 2026-12-27 약정 한국어 표시 및 SMS 연결 설정 수정

## 최종 안전 중단 — 2026-12-27 통합 안정화

- 사용자 지시에 따라 DB1 보정 코드 작성 후 중단했다. 추가 코드 수정·테스트·커밋·푸시는 진행하지 않는다.
- 실제 브라우저 정상 인증 경로로 50만원 인출과 20만원 일반 상환을 확인했다. 사용자 실행을 포함한 확정 거래는 인출 2건·상환 2건, 모두 RECONCILED/CONSUMED다. 해당 고객의 DB2 잔액과 여신 원금은 각각 300,000원, 승인 한도는 3,000,000원이다. 과거 만료 2건은 서명 검증 후 REVIEW_REQUIRED/RELEASED로 종결됐고 HELD는 없다.
- DB1 사본은 해당 계좌 거래 0건이다. DB2 확정 4건의 사본 복구는 아직 실행하지 않았다. `CreditFundingApprovalRepository.java`·서버2 `CreditFundingService.java`·서버1 `CreditFundingService.java`와 오류 안내의 DB1 연결 보정은 소스만 작성됐으며 빌드·회귀 검증·배포 전이다. 기존 LedgerCopyBatchStore/Writer는 변경하지 않았다.
- 재개 첫 작업은 DB1 복사 응답의 소유권·분개 참조 검증과 관련 테스트 완성이다. 기존 서버1 `CreditFundingIntegrationTest.LiveFixture`에는 새 생성자 의존성인 LedgerCopyBatchStore bean 보완이 필요할 수 있다. 실제 서비스에서 기존 요청번호 4건을 조회해 복구하고, 반복 조회 후 사본 4건 유지·은행 거래 추가 0건을 확인한다. 금융 거래를 다시 실행해 복구하지 않는다.
- V029/V030/V031은 승인된15432 여신 개발 DB에 모두 적용됐다. 은행 `credit-funding-recovery.sql`은 승인된15433 격리 DB2에 적용됐다. DPAPI 백업 및 별도 임시 복원 검증 완료. V030 위조/fencing/원금 보존, V031 미인증 만료 조회 및 실행 차단 유지 검증 완료.
- 실제 서버1→서버2 mTLS 만료 조회 증명 검증과 Worker 정상 종결을 확인했다. Worker/FinanceJobs는 현재 true다. 서버2 재시작 시 `FINK_LOCAL_BANK_AUTH_KEY` 누락으로 정상 PIN 이후503이 발생했으며 기존 DPAPI 값으로 복구했다. Redis 인증 PONG 및 무인증 NOAUTH 확인.
- 최근 관련 검증은 Flutter20건, 은행 PostgreSQL 경계7건, credit FinkContinuation/FinkAgreementTerms 및 bootJar 성공이다. 이 결과는 미완성 DB1 보정 전에 실행됐다. 이후 자동조회 조건과 서울 날짜 표시 수정도 소스만 반영됐으며 마지막 실행 중 Flutter 빌드에는 미반영이다. 이번 중단 요청 후 테스트는 재실행하지 않았다.
- 실제 일반 입금·출금·이체 전체 흐름, DB1 대사, 자동 납부 실제 출금, AI 고객 화면, 연장·종료 전체 UAT는 미완료다. 기존 일반 출금에서 거래 저장소 준비 안내가 보여 기존 거래 정상이라고 보고할 수 없다.
- 실행 서버와 Chrome을 유지했다. Git 제외 `.local/stabilization-browser-trace.json`, `stabilization-request-trace.json`, `stabilization-preflight.json`, `v031-preflight.json`에 재개 근거가 있다. 비밀번호 원문은 보고서에 기록하지 않았다. 화면 확인 도중 설정 편집기 캡처 노출이 있었고 해당 생성 파일은 삭제했다. 실사용 키 여부 확인 및 필요 시 소유자에 의한 교체는 별도 작업이다.
- 브랜치 hyunmin/HEAD eb74c14, 수정31·신규22·삭제0, 총53개. 전체 경로는 FILES.md 최종 중단 목록에 보존한다. 소스와 실행 jar가 다르므로 미완성 DB1 보정 상태를 통합 완료 버전으로 배포하지 않는다.

- 비밀번호 실패 메시지가 바로 사라지는 결함을 수정했다. 기존 authorize는 run이 오류를 잡아 표시한 직후 무조건 refresh를 호출해 오류를 초기화했다. 인증 성공 때만 refresh하도록 변경했다.
- 거래 조회 API에 서버가 확인한 authorizationReady·authorizationExpired·executionEnabled를 추가했다. 고객 화면은 인증 완료를 표시하고, 만료 명령의 재인증을 차단하며 Worker 비활성 상태를 안내한다. 계좌 비밀번호 불일치·잠금·은행 결과 불명확 메시지도 구분했다. 금융 정책이나 PIN 검증을 변경하지 않았다.
- Flutter 관련 18건과 서버1 오류 메시지 3건·여신 관련 3건이 통과했고 두 bootJar가 성공했다. 변경된 서버1·여신 API·고객 앱만 재시작했다. 실제 PIN 재입력·실제 은행 실행은 하지 않았다. 기존 명령 만료와 Worker false는 실제 거래 완료의 차단 조건으로 남아 있다.

- 고객 거래 대기 화면의 늘어난 refresh 아이콘과 하단 중복 결과 조회 버튼을 제거하고, 거래 상태 제목 오른쪽에 22px 아이콘의 작은 새로고침 버튼을 배치했다. 완료 아이콘도 56px 정사각형으로 제한했다.
- 계좌 비밀번호 인증은 팝업 대신 전용 입력 화면으로 전환한다. 숫자 4자리 검증·중복 화면 진입 차단·계정 전환 확인을 유지하고 비밀번호는 저장하지 않는다. 원래 팝업은 격리 위젯 테스트에서 열려 실제 사용 중 무반응의 근본 원인은 확정하지 않았다.
- 관련 Flutter 테스트 15건과 변경 파일 analyze 문제 0건을 확인했다. 고객 앱만 재빌드·실행하며 실제 계좌 PIN 인증 및 은행 자금 실행 성공은 사용자 확인 대기다.

- V029는 사용자 추가 승인 후 15432/fink_credit_dev에 적용했다. 실제 pgcrypto가 credit 스키마에 설치된 반면 기존 금융 함수가 public.digest/public.hmac를 참조하여 인출 준비가 실패했다. 승인된 신규 V029에서 해당 네 함수의 참조 위치만 실제 설치 스키마로 보정했다. 기존 V001~V028은 보존했다.
- DPAPI 암호화 백업을 별도 임시 PostgreSQL에 실제 복원한 후 V029 보정과 재실행을 검증했다. 개발 DB Flyway 성공 이력 29개, 계약·분개·분개행·인출 요청·예약의 행 수 및 내용 지문이 적용 전후 동일함을 확인했다. 함수 소유권도 보존했다.
- 실제 mTLS 계좌 snapshot과 앱 DB 역할로 50만원 인출 준비를 실행하고 반드시 롤백해 PREPARED 반환과 데이터 보존을 확인했다. 은행 자금 실행·SMS 추가 요청은 하지 않았다. 기존 고객 브라우저 멱등키는 보존했다. 검증 자료는 Git 제외 `.local/v029-preflight.json`에 기록했다.
- 기존 bridge 실행기의 요구 스키마를 V029로 갱신했다. 현재 실행 중인 API는 재시작 없이 DB 함수 보정을 사용한다. 금융 Worker는 여전히 false이며 실제 은행 실행 성공을 보고하지 않는다.

- 후속 OTP 확인 오류는 서버 응답의 `challenge_id`와 고객 화면의 `challengeId` 불일치로 확인됐다. 응답에 기존 필드를 보존하면서 camelCase 필드를 추가했고, 약정 조회에서 현재 회원·신청·조건에 결합된 최신 SENT·미사용·미만료 인증 요청 메타데이터를 복원한다. 인증번호·검증 해시는 응답하지 않는다.
- 고객 약정 화면 재진입 시 동의 상태와 인증 요청 ID를 복원해 추가 발송 없이 확인할 수 있게 했다. 만료·재사용·소유권 정책은 유지한다. Flutter 관련 테스트 14건 통과, 여신 약관·응답 테스트 3건 통과, bootJar와 고객 release 웹 컴파일 성공. 여신 API와 고객 앱만 재시작했다. 실제 OTP 확인·활성화 성공은 사용자 재검증 대기다.

- 기존 영문 약관의 정확한 본문과 버전이 일치할 때 API 응답을 한국어 번역으로 표시한다. DB 약관·동의 이력·버전은 변경하지 않는다.
- 서버1 여신 프록시의 공통 오류 안내를 한국어로 변경했다.
- 실제 요청 로그의 `PLATFORM_BACKCHANNEL_UNAVAILABLE`과 실행 설정을 확인했다. 서버1의 SMS 설정과 별도로 여신 API의 SMS 활성화가 필요하다. 기존 bridge 실행기에 `FINK_CREDIT_SMS_ENABLED`를 연결했고 기본값은 false다. 이번 승인된 로컬 실행에만 true를 적용했다.
- 관련 검증은 약관 테스트 2건 통과, 서버1 인증 통합 테스트 10건 통과·2건 skip, 두 bootJar 성공이다. 실제 mTLS 고객 snapshot 조회 200과 연락처 증명 존재를 확인했다. 서버1 `/csrf` 200을 확인했다. 여신 API health 접근은 401로 보호되므로 readiness 성공으로 보고하지 않는다.
- 서버1과 여신 API만 재시작했다. 금융 Worker는 false를 유지한다. 실제 SMS 재전송·OTP 검증·활성화는 실행하지 않았다. 사용자가 화면을 다시 조회하고 승인된 남은 발송 범위에서 직접 확인해야 한다.
