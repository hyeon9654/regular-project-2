# 세션 인수인계

마지막 갱신: 2026-12-18 · 브랜치 `주석암` · 이 파일은 `주석암`에 커밋한다 (main 머지 때는 뺀다)

다음 세션의 Claude는 이 파일과 `CLAUDE.local.md`를 먼저 읽고, "지금 하던 것"의 첫 `[ ]`부터 이어서 알려 준다.
자세한 옛 기록은 `git log`와 이 파일의 지난 커밋(`git log -p HANDOFF.local.md`)에 있다.

## 1. 끝난 것

서버1 (external-server)
- JWT·Security, 고객 로그인(기기 UUID → PIN, 5회 잠금), 전역 예외 `{code, message}`, 감사로그 AOP, 요청 로그
- 회원가입 문자 인증(Redis `OtpStore`) → 가입(서버2 `MemberService`, 같은 사람 409 `ALREADY_SIGNED_UP`, 남의 번호 409 `PHONE_TAKEN`)
- 계좌 개설: 신분증(구글 Vision, 뒷 7자리 가림) → 얼굴(Rekognition 80점) → PIN → 사본(S3 + DB1 `identity`) → 서버2. 실기기로 처음부터 끝까지 통과(12-09)
- **서버1 ↔ 서버2 통신을 Redis 스트림 하나로(12-18, R1~R13)**: `LedgerClient`(이체·원장, hyeon9654 님)도 큐로. 읽기 `ask`, 이체 `post`만 `submit`(큐 id 새 UUID, 중복은 서버2 requestNo). 서버1 RestClient·mTLS, 서버2 컨트롤러·x509 지움(서버2 HTTP는 전부 403). 서버1 테스트 199개·서버2 빌드 통과. `fink-ca` 인증서는 AI 서버용으로만 남음
- **서버1 → 서버2를 Redis 스트림 큐로(12-10~13)**: 가입·같은 사람 확인은 `ask`(5초 뒤 503), 계좌 개설은 `submit`(5초 넘으면 202 + 앱이 `GET /api/customer/accounts/open`으로 물음). 서버2 `QueueWorker`가 30초 넘은 요청 이어받기, 예상 못 한 오류는 5번째에 포기, 결과판 `result:id` 7일. 따닥은 `BusyStore`(쪽지 7일), 같은 요청은 DB2 `account.request_id` UNIQUE. curl 시험 모두 통과. 설명: `docs/redis-queue.md`, 노션 개념 정리 "Redis 스트림 큐"
- **직원 로그인(12-14, 시험 S14·S15 통과 12-15)**: 사번+비번 → 문자 인증번호 → `accessToken` HttpOnly 쿠키(role STAFF, 직급은 본문). `external.employee`(Employee·Role 엔티티, `findNowRole` JPQL) + `external.auth` `StaffLoginStore`(Redis: 비번 5번 30분 잠금·없는 사번도 셈, 통과 표시 5분, 인증번호 3분·30초 대기, 문자 실패 시 셋 다 지움)·`StaffAuthService`·`StaffAuthController`(`/api/auth/staff/login`·`otp`·`logout`). `jwt.cookie-secure`(배포 true). 직원 웹 `Login`·`LoginOtp`도 연결(`SERVER_LOGIN`)

서버2 (internal-server)
- 공통 예외(`member`만, `ledger`는 그대로), 패키지 `external`·`internal`, 회원정보 수정 처리기 A1-1~A1-5(`FindProfileHandler`·`ChangeInfoHandler`)

회원 앱 (front/member-app, **앱 코드는 Claude가 쓴다**)
- 가입·로그인·신분증·얼굴(ML Kit 사전 검사)·계좌 개설은 실제 API, 홈·이체·소명은 예시. M5 주소 = 카카오 우편번호(`t1.kakaocdn.net`, 웹뷰 `baseUrl` 필요)
- M18-1 `OpenWaitScreen`(202·409면 3초마다 묻기), 내 정보 보기·이메일·주소 수정(`screens/me`, 홈 머리 "내 정보"). 401은 `UNAUTHORIZED`일 때만 로그아웃. analyze·테스트 67개 통과. 실기기 계좌 개설 A·B·내 정보 통과(12-13)

## 2. 지금 하던 것

- 그다음 기능은 A2 연락처 바꾸기 (아래 "회원정보 수정·탈퇴" 묶음)

**Redis 스트림 통일 남은 것**
- [ ] R11 끊김 시험(두 서버 새 코드로 켜기, 서버2 `fink.ledger.write.enabled=true`): 정상 이체 200·ledger +2줄 → 잔액 부족 409·그대로 → 서버2 끄고 이체 `RESULT_UNCONFIRMED` → 켜고 같은 requestNo → 완료·ledger +2줄만
- [ ] 이 PC `application.properties` 정리: 서버2는 `server.ssl.*`·`spring.ssl.bundle.pem.server2.*` **지워야 켜짐**(인증서 없으면 실패), 서버1의 `internal.url` 등은 남아도 무해
- 남은 결정: 계좌 비밀번호가 Redis에 평문(배포 Redis TLS, D4) · `internal-server/src/test/ledger-local/`(hyeon9654 님 Python 회귀 시험)은 HTTP 기준이라 안 돌아감 → 지울지 큐로 고칠지 팀과

**직원 PC 등록 (12-15 planner).** 회사 CA 인증서가 있고 DB1 `workstation`(시트 21)에 "등록"된 PC에서만 직원 로그인
- 정함(12-15): PC 인증서 방식(MAC·쿠키 키 안 씀). PC용 CA `fink-pc-ca`를 `fink-ca`와 따로 · 개인키는 그 PC에서 만들고 못 꺼내게(certreq) · CN = PC 이름 · `device_key_hash` = 인증서(DER) SHA-256 64자리
- 흐름: Nginx가 인증서 확인 → `X-Pc-Verify`·`X-Pc-Cert` 헤더(항상 덮어씀) → 서버1. 새 PC에서 팀장이 사번·비번·문자로 바로 등록(토큰은 안 줌). PC 확인은 로그인 1·2단계 맨 첫 줄
- 추천대로 잡아 둠(바꿔도 됨): 해지된 이름 다시 등록 가능 · `pc.check-on` 기본 켜짐 · 해지 뒤 이미 로그인한 사람은 최대 15분
- 주소: `GET·POST /api/auth/staff/pc`, `POST /api/auth/staff/pc/code`, `GET /api/staff/pcs`, `POST /api/staff/pcs/stop`(팀장만)
- 끝(12-15, 커밋됨): S1 엔티티 · S2 에러 코드 · S4 Repository · S5 `PcCertReader`·`GET /pc`(curl 통과) · S6 `sendCode`·`checkCode` 나누기(로그인 시험 통과) · S7-1 `isLeader`·`WorkstationSaver` · S7-2 `PcRegisterService` · S7-3 `PcAuthController` `POST /code`·`POST`(컴파일만 확인, 실행 시험은 S7)
- [x] S3 `scripts/make-pc-cert.ps1`(`C:\fink-pc-certs`, 개인키는 **TPM** 안, 이 PC에 `BANK-PC-001` 넣음, 앱 밖 터미널에서 실행. 노트북은 `-PcName BANK-PC-002`로 따로. 크롬·Nginx와 되는지는 S10에서 확인, 안 되면 `ProviderName`을 Software로) · 로컬 DB1 시험 직원 `TEST-001` 사원·`TEST-002` 팀장(번호·비번 같음)
- [x] S7 시험 통과(12-15): 인증서 없음 403·사원 403·팀장 201(토큰 쿠키 없음)·다시 등록 409. 이 PC DB1에 `BANK-PC-001` 등록됨
- [x] S8 `PcService`·`PcController` 목록·해지 시험 통과(12-15): 팀장 200·204, 없는 PC 404, 또 해지 409, 해지 뒤 다시 등록 201, 사원 403. 해지는 `@Audit`(실패도 남음), 등록은 성공만 남음
- [x] S9 로그인 막기 `WorkstationService.checkPc`(로그인 1·2단계 첫 줄) + `pc.check-on` 시험 통과(12-15): 카드 없음 403·카드 200·2단계만 403·해지 403. **합치기 전 팀에 알리기**: 안 적으면 켜짐, 개발 PC는 `pc.check-on=false`
- [x] S10 로컬 Nginx(12-15, 설정은 사용자가 침): `deploy/nginx/local.conf`, `C:\nginx-1.30.9`, https://localhost:8443 → `/api/`·`/csrf`는 서버1, 나머지는 Vite(5173). 크롬에서 `BANK-PC-001`을 고르면 "등록", 카드 없이는 "인증서 없음". 서버 인증서는 자기 서명(`C:\fink-pc-certs\web.crt`)이라 크롬 경고가 뜸. 켜기: `nginx.exe -p C:\nginx-1.30.9 -c <저장소>\deploy\nginx\local.conf`(끄기는 뒤에 `-s quit`)
- [x] S11 직원 웹(Claude, 12-16): 로그인 화면 PC 상태(`PcState`), 이 PC 등록 `/login/pc`(`PcRegister`), `/pcs` 목록·해지. 진짜 서버1 + Nginx(8443)로 시험 통과(12-16, 집 PC): 팀장 로그인 → 해지 204 → 로그인 403 → 다시 등록 201 → 다시 로그인. 접속 기록·감사 로그 표는 아직 예시 값
- [ ] **S12 ← 여기부터** 배포 준비(나눔: [x] S12-1 `init2.sql` workstation 표 · [x] S12-2 workstation·role 권한(Claude가 씀 12-16, 아직 실행 안 해 봄) · [ ] **S12-3 ← 여기부터** `deploy/external-server.properties`, `ddl-auto` update/none 정하기): `deploy/external-server.properties`에 **`jwt.cookie-secure=true` 빠짐**(없으면 서버1 안 켜짐), `server.address=127.0.0.1`
- **남은 결정: 배포 때 직원 PC 인증서를 어떻게 나눠 줄지(12-18, 아직 안 정함)**. 지금 `make-pc-cert.ps1`은 같은 PC의 `ca.key`로 도장까지 찍어 개발용만 됨(직원 PC에 `ca.key`를 주면 안 됨). 웹 버튼으로 스크립트 자동 실행은 불가능
  - ① 보안 프로그램(에이전트): 한 번 설치(.exe, Inno Setup) → 웹 버튼 `fink-pc://register?code=` → 에이전트가 TPM 키·CSR → 서버1에 보냄 → 팀장 승인 → 서버가 CA 도장 → 에이전트가 설치. TPM 원칙 지킴, 일이 많음(에이전트 C# 또는 PowerShell, 서버1 주소 3개, 서명 없으면 SmartScreen 경고)
  - ② `.pfx` 받기: 서버가 키·인증서를 만들어 비밀번호 건 `.pfx`로 → 더블클릭 설치. 쉬움, 대신 키가 서버에서 태어나고 복사하면 다른 PC도 됨(TPM 원칙 깨짐) → 1회용·10분 링크, 비밀번호는 팀장 문자
  - 둘 다 서버가 도장 → CA 위치도 정하기: AWS Private CA(한 달 400달러, 리전 첫 CA 30일 무료, 꼭 지우기) · KMS 서명 키(싸지만 인증서 만드는 코드 직접) · (안 됨) Secrets Manager에 `ca.key`. 정하면 planner로 흐름표부터
- 팀에 묻기: Nginx 설정 만든 사람 있는지 · 직원 웹·고객 앱 주소를 나눌지 · 서버3 시황이 8080을 직접 부르는지(그러면 `server.address` 못 막음)
- 나중: 접속 기록 `access`(시트 22, 없는 사번 실패는 employee_id NOT NULL이라 팀과 정하기) · 쿠키 15분 지나면 401 받고 로그인 화면으로

**요청 로그를 Grafana로 (12-16 planner)** — DB1 `request_log`에 요청마다 INSERT하던 것을 빼려고
- 정함: 서버1 → JSON 로그 파일 → Alloy → Loki(1년) → Grafana. 모두 직접 설치(로컬·배포 모두 도커 안 씀, 12-16), Nginx 안 거침, 새 라이브러리 없음. 감사로그 `audit`은 DB에 그대로. 로컬 먼저, 배포 설정은 나중
- 조심: Loki 3100·Grafana 3000·Alloy 12345는 `127.0.0.1`로만 · 라벨은 `app`·`level`만 · 오래된 로그 삭제는 compactor도 켜기 · 파일에는 서버1의 모든 로그가 들어가니 전화번호 같은 값이 섞이는지 보기
- [x] L1 로그 파일 JSON(`C:\fink-logs`) · [x] L2 `RequestLogFilter.writeLog`(DB 저장도 유지, 로그인한 요청의 번호는 아직 확인 안 함) · [x] L3 파일 나누기 10MB·7일·1GB(날짜로 나뉘고 압축되는 것 확인 12-17, 10MB로 나뉘는 것은 아직) · [x] L4 Loki(`C:\loki`, 3.7.11, 설정 `deploy/loki/local.yml`, 켜기: 저장소 폴더에서 `C:\loki\loki-windows-amd64.exe "-config.file=deploy/loki/local.yml"`) · [x] L5 Alloy(`C:\alloy`, 1.23.0, 704줄 모두 Loki에 들어감, 켜기: 저장소 폴더에서 `C:\alloy\alloy-windows-amd64.exe run deploy/alloy/local.alloy --storage.path=C:/alloy/data --disable-reporting`) · [x] L6 Grafana(`C:\grafana`, 13.4.0, 설정 `deploy/grafana/local.ini`, http://localhost:3000, Loki 주소는 화면에서 넣음, 켜기: 저장소 폴더에서 `C:\grafana\bin\grafana.exe server --homepath C:/grafana --config "$PWD/deploy/grafana/local.ini"`). 탐색에서 요청 로그 2줄 확인, 검색: `{app="external-server"} | json | path != ""` · [x] L7 대시보드 `서버1 요청 로그`(집 PC, 12-16): 요청 수·에러 수·느린 요청·요청 번호로 찾기. 파일 `deploy/grafana/server1-request-log.json`(다른 PC는 Grafana에서 가져오기로 이 파일을 넣고 Loki 고르기, 아직 노트북에서 안 해 봄) · [x] L8 DB와 비교(집 PC, 12-17): 오늘 요청 22줄이 DB·Loki 모두 같음(요청 번호·주소·코드·시간까지). 로그인 안 한 요청(401)만 시험함
- **다른 PC에서 이어 하려면**: 로그 프로그램은 노트북과 집 PC에 있음(집 PC는 12-16에 L1~L6까지 설치·확인, 요청 로그 16줄이 파일·Loki 모두 같음). Loki 데이터·대시보드는 PC마다 따로. 새 PC면 `C:\loki`·`C:\alloy`·`C:\grafana`를 같은 버전으로 받고, `application.properties`에 `.example`의 `logging.file`·`logging.structured`·`rollingpolicy` 줄을 넣고, Grafana에서 Loki 주소(`http://127.0.0.1:3100`)를 넣은 뒤 대시보드 파일 가져오기. 로그 프로그램 3개는 명령마다 저장소 폴더로 `cd` 먼저, 창은 켜 두기
- **보관 기간(12-17 정함, 법 현행 원문 확인)**: 요청 로그 Loki **1년**(전자금융감독규정 13조 가동기록·18조 IP 접속내용) · 감사로그 DB `audit` **5년**(전자금융거래법 시행령 12조 거래 관련 접속기록, 개인정보 안전성 확보조치 기준 8조 1~2년도 같이 지켜짐). 감사로그는 Loki로 안 옮김(Grafana로 보려면 `audit`만 읽는 DB 계정으로)
- [x] L8-2 Loki 1년 보관 + 한 번에 1년 조회(`retention_period`·`max_query_length`, 집 PC 확인 12-17) · [ ] 배포 때 Loki 데이터 백업
- [x] L8-3 로그인한 고객 요청도 같음(집 PC 12-17, 50줄 모두 `memberId`까지 DB와 같음. `employeeId`는 다음 직원 로그인 때 보기)
- [x] L10 감사로그도 같은 Grafana 화면에서 보기(집 PC 12-17, 저장은 DB 그대로). 다른 PC 순서: `deploy/grafana/audit-reader.sql`을 DB1에 실행(`audit`만 읽는 `grafana_audit`) → `psql`의 `\password grafana_audit`로 비밀번호 → Grafana에 PostgreSQL 데이터 소스 `audit-db`(`localhost:5432`, TLS disable) → 대시보드 파일 가져오기(덮어쓰기). 배포 때 비밀번호는 길게. **노트북도 통과(12-18, DB `bank_external`)**: 노트북 DB는 기본 CONNECT 권한이 막혀 있어 `GRANT CONNECT ON DATABASE <DB이름>`이 필요했음 → `audit-reader.sql` 4줄에 추가(지금 `bank_external`로 박혀 있어 다른 PC·RDS는 DB 이름 고쳐서 실행). 그 줄은 원장 DB(`bank_internal`)에 실행하면 안 됨
- **감사로그 빈 곳(12-17 시작)**: 지금 `@Audit`는 얼굴·신분증 확인, PC 해지 3곳뿐. 정함: 감사로그 저장이 실패해도 하던 일은 그대로 끝냄(이체는 이미 돈이 나간 뒤라서), 대신 `log.error`로 Loki에 남김
  - [x] A1 `AuditAspect` 저장 실패 막기 + 대상 번호 30자로 자르기(12-17, 평소 저장만 시험함. 저장이 실패하는 경우는 시험 안 함) · [x] A3 `main` 머지(12-17, f8d25d0) · [x] A4-1 소명 서류 목록 보기·내려받기(`ExplanationService`, Claude가 씀, 컴파일만 확인. 집 PC DB에 소명 표가 없어 직원 로그인 시험은 아직) · [x] A4-2·A4-3 사건 보기·맡기·소명 요청·보고서·팀장 결재(`ReviewWorkflow`, Claude가 씀, 컴파일만 확인) · [ ] hsyonii 님께 알리기(두 파일) · [ ] 소명 표가 있는 DB에서 직원 로그인으로 감사로그 시험. 고객 이체·회원정보 바꾸기는 직원 감사로그가 아니라서 뺌. 고객 쪽 신분증·얼굴 확인 `@Audit`는 그대로 두기로 함(12-18, 실명확인 실패 기록용). (나중) 이체 IP를 5년 남기려면 `transfer`에 `source_ip`·`request_id` 칸 2개 — hyeon9654 님과 정하기
- [x] L9 요청 로그 DB 저장 빼기(12-17): 서버1 코드·`init2.sql`·집 PC DB 표·팀 시트 25번에 삭제 표시까지 끝. `RequestLogFilter`는 남음(파일에만 씀). 테스트 SQL 2개는 그대로 두기로 함 · [ ] 노트북 DB 표 DROP(안 해도 됨) · [ ] 허유현 님께 알리기(main 머지 전)

**회원정보 수정·탈퇴 (12-11 planner)**
- 정함: 수정은 PIN 받음 · 이메일 null 허용, 주소 필수 · 바뀐 게 없으면 새 판 없이 200 · 연락처는 가입용 문자 인증 재사용 · 탈퇴 = 모든 계좌 잔액 0 + 동결 없음, DB1 credential·device 지움, 재가입은 새 memberNo
- 서버1 `external.member`: `GET·PUT /api/customer/me`, `PUT /me/phone`, `POST /me/leave`(204, `@Audit`). 큐 `FIND_PROFILE`·`CHANGE_INFO`·`CHANGE_PHONE`·`LEAVE_MEMBER`(`ask`). DB2는 profile 다음 판 줄만 추가
- A1 보기·이메일·주소 끝(서버1 `MemberService`·`MemberController` `GET·PUT /api/customer/me`, 앱 실기기 통과 12-13) · (선택) 앱 C 다시 개설 → 409
- [x] 계좌 2개 버그(e19b8ac 서버1, a657d9d 앱): 12-17 코드로 확인, 두 길 다 막힘(답 못 받으면 다시 안 보내고 묻기, 이미 끝났으면 홈에서 확인 안내). [ ] 실기기로 끊어 보는 시험은 아직. 남은 작은 틈: XADD가 실제로는 써졌는데 에러가 나면(드묾) 쪽지를 떼서 다시 신청됨
- 신분증 글자 고치기(M14): **안 하기로 함**(12-17). 잘못 읽으면 다시 찍기
- A2 연락처: [ ] A2-1 `isUsedByOther` 빼기 · [ ] A2-2 서버2 `changePhone`·처리기 · [ ] A2-3 서버1 `PUT /me/phone`
- B 탈퇴: [ ] B-1 `makeLeft` · [ ] B-2 `HAS_MONEY`·`ACCOUNT_FROZEN` · [ ] B-3 잔액·동결 확인 메서드(**hyeon9654 님께 부탁**) · [ ] B-4 서버2 `leave` · [ ] B-5 `LeaveSaver.deleteLogin` · [ ] B-6 보내기 · [ ] B-7 서비스·컨트롤러

**AWS 배포 (내 개인 계정, 서울) — 배포는 12-28. D1-4까지 하고 멈춤**
- 미리 할 것: EC2 vCPU 한도 · 솔라피 허용 IP(탄력적 IP 먼저) · 도메인 DNS · 하루 전 리허설
- 구조(12-18 그림 `deploy/architecture.html`): 퍼블릭 서브넷 서버1 EC2(Nginx + Spring + Grafana·Loki·Alloy 직접 설치)·ai-server·RDS DB1·ElastiCache Redis · 프라이빗 서브넷 서버2·RDS DB2. VPN은 안 씀
- **서버3 설정 고치기(12-15 발견, hyeon9654 님과)**: `AI_BASE_URL=http://사설IP`면 `AiClientConfiguration`이 막아 서버1이 안 켜짐(https나 localhost만) · `ai.jobs.redis.url`이 `deploy/`에 없음(이상거래 검사·시황 큐, 다른 컴퓨터면 `rediss://`)
- [ ] D1 직원 웹 빌드 ← 다음 (D1-1~D1-4 끝: jar, `deploy/` 설정 틀. 원장 HTTP 설정은 R12에서 지움)
- [ ] D2 VPC·보안그룹·Budgets · [ ] D3 RDS + `timezone=Asia/Seoul` · [ ] D4 EC2 + Redis(비밀번호, `appendonly yes`, `maxmemory-policy noeviction`, 6379는 서버2에만) · [ ] D5 배포용 인증서 · [ ] D6 systemd(`-Duser.timezone=Asia/Seoul`) · [ ] D7 도메인·Nginx·HTTPS · [ ] D8 release APK · [ ] D9 전체 시험
- 신분증 사본: 팀 계정 새 버킷(SSE-KMS, 5년)·EC2 IAM 역할 · 개설 안 된 사본 정리 `CopyCleanService`

## 3. 정한 것

- 회원 코드 `M-YYYYMMDD-NNNN` · DB1 = 서비스(서버1), DB2 = 원장(서버2) · 로그는 서버1에만
- 인증번호: Redis, 6자리, BCrypt, 3분, 재발송 30초, 5번 틀리면 끝 · 번호 형식 `01[016789]\d{7,8}` · 직원도 같은 규칙(DB1 `otp` 표 안 씀)
- 직원: DB1 `employee`·`role` 읽기만, 지금 직급 = `valid_from <= 지금` 중 최근·큰 판 · 토큰 role은 `STAFF`, 사원·팀장은 응답 본문
- 이 PC DB1은 init2를 안 돌려서 employee·role을 하이버네이트가 만든 빈 표(CHECK 없음)
- 에러 코드 enum `implements ErrorCode` + `BusinessException` + `GlobalExceptionHandler`(두 서버)
- 큐에 새 일 붙이기: 두 서버 `QueueTypes` + 서버2 `QueueHandler` 처리기 + 서버1 `ask`/`submit`. `submit`이면 멱등성·쪽지·결과 묻는 주소까지 (`docs/redis-queue.md`)
- `ddl-auto=update`는 컬럼을 안 지움 → 엔티티를 바꾸면 직접 DROP

## 4. 남은 결정·팀 공유

- 큐 Redis 구간 TLS 아직 없음(비밀번호·보안그룹만)
- **Redis 스트림 공유**: 합칠 때 서버1·2 둘 다 새로 켜기 · DB2 `account.request_id` 칸(팀 시트·init.sql) · 이체도 큐로 옮김(12-18 확정, R1~R13) · 배포 Redis는 프라이빗+AUTH+TLS
- **SQL에 없는 표(12-16 확인)**: DB1 `market` 스키마 표 12개(코드가 씀, 시황 담당께 만드는 SQL 묻기) · DB1 `transfer_intent`·DB2 `ledger_request_link`(이체를 켤 때 필요, hyeon9654 님) · `access`·`reconciliation`은 코드도 없음
- 시트·init.sql: credential login_id·pw_hash 삭제, DB2 member.password_hash 삭제, 회원 코드 CHECK, profile.email NOT NULL 빼기, `LedgerEntry` 칸 차이
- **개인정보 KMS 암호화 (배포 12-28 전에 팀과)**: 대상 DB2 member 이름·생일, profile 번호·이메일·주소, DB1 employee 이름·번호. JPA `@Convert`로 저장 때 잠그고 읽을 때 풀기(봉투 암호화) · 번호는 같은 번호 찾기용 해시 칸 추가 · DB2 기존 줄은 UPDATE 금지라 새 판 줄 or 이전 예외 정하기
- 서버 시간대 한국으로 통일(코드 vs `-Duser.timezone`) · `fink-front` Gitlink · `origin/main`의 HANDOFF 지우기
- 허유현 님: `member_event` 칸, audit 이름·기간, 로그 보기 · 탈퇴 회원 계좌 입금 거절(hyeon9654)
- 신분증: 앱은 jpg·5MB·칸 이름 `image` · README "신분증은 서버3 안에서" 고치기(abjsky1) · M12 생체정보 동의(Judy)

## 5. 다음 순서

1. 직원 감사로그 실제 시험(소명 표 있는 DB) · 직원 PC 등록 S12-3(배포 설정) · 계좌 2개 버그 실기기 시험 · `주석암`에만 있는 커밋 21개(12-18 확인, 감사로그·요청 로그 DB 제거·`LedgerQueue`·`OpenWaitScreen` 등) main에 올리기(HANDOFF 빼고, 충돌 없음 확인)
2. 계좌 조회 `GET /api/customer/accounts`(홈에 계좌가 안 보임. 추정 원인: 예전 `LedgerClient`는 `fink.ledger.client.enabled`+mTLS가 있어야 생겨서 없으면 503 `LEDGER_DOWN`. R12로 항상 생기고 R2로 큐 `FIND_ACCOUNTS`라 고쳐졌을 듯. 확인: 두 서버 새로 켜고 토큰으로 curl → 목록 JSON이면 끝, 503이면 서버1 로그. 잔액은 DB1 사본 `/balance/copy`라 사본 동기화(5번) 전엔 비어 보일 수 있음) · 홈 열 때 접수한 개설이 끝났는지 한 번 묻기(앱)
3. A2 연락처 → B 탈퇴 · Redis 스트림 팀 공유
4. 접속 기록(planner) → 서버1 로그 B5~B7 · 서버1 깨진 테스트 `AccountOpenRegressionTest`(`AccountReadFixture`는 R13에서 지움)
5. 원장 → DB1 사본 동기화(planner)
6. 작은 것: 회원가입 `OtpService` 문자 실패 시 30초 대기 키 안 지움(직원은 `deleteWait`로 처리) · `GlobalExceptionHandler` 405·415 · `IdCardParser` 이름 2~4/5글자 맞추기 · 면허 기간 검사 · PIN 변경 · (선택) 앱 접수 화면 공통 `WaitScreen`

## 6. 로컬 환경

- **집 PC는 공인 IP가 바로 붙어 있어 8080에 인터넷 스캐너가 들어옴**(12-15 `request_log`에서 발견, 본 것은 모두 401·403). 로컬 `application.properties`에 `server.address=127.0.0.1` 넣기 · 문자 시험은 한 통으로 묶기(솔라피 요금, 집 IP 바뀌면 허용 IP 다시)
- PostgreSQL 17, DB `external-server`·`internal-server`. `application.properties`는 gitignore(`.example` 참고), 인증서 `C:\fink-certs`(원장 mTLS는 안 씀)
- Redis(이 PC): 바탕화면 `Redis-8.12.1-Windows-x64-msys2`. redis-cli는 `& "$env:USERPROFILE\Desktop\Redis-8.12.1-Windows-x64-msys2\redis-cli.exe"`. `XADD ... *`는 redis-cli 창 안에서
- 시험 회원(이 PC): 회원 6 / 기기 `stream-test-7` / PIN 135790. 실기기는 회원 2 / PIN 135790(12-13 DB1에 다시 넣음). 개설 시험은 `idcard:done:6`·`idcard:photo:6`를 넣고 서버1을 `--face.check-on=false --idcard.copy-on=false`로
- adb는 `$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe`(PATH에 없음). 실기기는 debug APK(`flutter build apk --debug --dart-define=API_URL=http://localhost:8080`) + `adb install -r`
- Flutter: 한글 경로 문제 → `subst R:` 후 `R:\`에서 `flutter run --dart-define=API_URL=http://localhost:8080`, SDK는 `C:\android-sdk`. `adb reverse`는 자주 풀림
- 토큰은 PowerShell `$TOKEN = (Invoke-RestMethod ...).accessToken` · 한글 본문 curl은 `--data-binary @파일`
- 직원 로그인 시험: `TEST-001`(사원, 비번은 `init2.sql` 957줄), 서버1 `jwt.cookie-secure=false`, `front/staff-web/.env.local`에 `VITE_SERVER_LOGIN=true`. `/api/staff/explanations`는 init2 표가 없으면 500
- 다른 PC: `git pull` → 인증서 스크립트 → 두 서버 properties(Redis 줄은 `.example` 보고, 원장 mTLS 줄은 이제 없음) → DB 만들기 → AWS 키는 그 PC용으로 새로 → Redis 켜기
