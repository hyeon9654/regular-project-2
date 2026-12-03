# 세션 인수인계

마지막 갱신: 2026-12-02 · 브랜치 `주석암` · 이 파일은 `주석암`에 커밋한다 (main 머지 때는 뺀다)

다음 세션의 Claude는 이 파일과 `CLAUDE.local.md`를 먼저 읽고, 아래 "지금 하던 것"의 첫 `[ ]` 섹션부터 이어서 알려 준다.
진행 방식(내가 직접 치고, Claude는 한 섹션씩 **짧게**, **부품 먼저**)과 흐름(planner → 이 체크리스트 → 섹션)은 `CLAUDE.local.md`를 따른다.

## 1. 끝난 것

자세한 변경 기록: `git log --oneline main..주석암`

서버1 (external-server)
- **JWT·Security 설정**, **고객 로그인 API** `POST /api/auth/customer/login` (기기 확인, PIN, 5회 잠금).
- **전역 예외 처리**: 모든 에러 `{code, message}`. 401·403은 `security/SecurityErrorHandler`.
- **엔티티를 새 시트에 맞춤**: Member, Credential, Device(1인 1기기), `common/entity/BaseTime`.
- **회원가입 문자 인증** 발송 `POST /api/auth/customer/signup/otp`, 확인 `.../otp/check`(200만). Redis `OtpStore`: `otp:signup:{phone}` Hash(hash, fails) 3분 · `wait:` 30초 · `done:` 10분(회원가입 API가 확인하고 지울 것). 솔라피 `sms/SmsSender`(502). 기록은 `@Audit` 말고 C `member_event`로.
- **감사로그 AOP 서버1로 이동** (`common/audit/`). 로그인한 사람은 `common/log/LoginPerson.findNow()`로 읽음.
- **요청 로그(A)** (`common/log/`): `RequestLogFilter`가 모든 요청에 `X-Request-Id`(UUID)를 붙이고 MDC에 requestId·sourceIp, 끝나면 `request_log`에 한 줄. SecurityConfig에서 `SecurityContextHolderFilter` 뒤에 등록(@Component 없음). 400·401·403(CSRF 포함)·X-Forwarded-For·쿼리 제거·고객 member_id 확인.
- ⚠️ 테스트 `OtpStoreTest`가 git에 없음 → 노트북에 커밋 안 된 채 있는지 확인. (`AuditAspectTest`는 12-02 새로 씀, 노트북의 옛 파일은 지울 것)

## 2. 지금 하던 것: 고객 회원가입 (12-03 planner 다시, **A안 확정**)

흐름: 서버1 `POST /api/auth/customer/signup` → (mTLS `internalClient`) 서버2 `POST /internal/members`가 DB2 member+profile 저장, `{memberId, memberNo}` 돌려줌 → 서버1이 **같은 요청 안에서** DB1 member 사본·credential·device 저장(credential·device가 사본을 FK로 가리켜서) → done 삭제. 일마감 사본 맞추기는 나중. `@Audit` 안 씀. 이 기능이 M5 확인.
- 서버1: 1~4 확인(done·`existsByPhone`·loginId·기기, 실패 시 done 남김) → 해시 → `InternalMemberClient.addMember` → `SignupSaver.save`(@Transactional, 원격 호출은 트랜잭션 **밖**) → done 삭제. DB1 MemberEntity는 id 직접 넣어 save가 merge → **save가 돌려준 member**를 credential·device에 넘길 것.
- 서버2: 같은 번호를 지금 쓰는 회원이 있으면 같은 사람(이름+생일)은 200 기존 값(재시도 대비, 원장 안 지움), 다른 사람은 409 `PHONE_TAKEN`. 회원 번호 = `M-`+16진수 6자리 무작위, 겹치면 다시(5번 넘으면 503 `TRY_AGAIN`). 예외는 `MemberController` 안 `@ExceptionHandler`(`/error`가 denyAll이라).
- 서버1 에러 바꾸기: 서버2 409 → `ALREADY_SIGNED_UP` 409 / 그 밖 4xx·5xx → `LEDGER_BAD_ANSWER` 502 / 연결 실패 → `LEDGER_DOWN` 503
- 완료 조건: 201·DB2 2줄·DB1 3줄·done 삭제 / 가입 직후 로그인 200 / done 없음 400 / 번호·loginId·기기 중복 409(DB2 그대로, done 남김) / 형식 400 / 서버2 꺼짐 503(DB1 그대로) / DB1만 지우고 재가입 → 201, DB2 안 늘어남 / 인증서 없음 거부·명단 밖 403

서버1 지금
- [ ] S1. `AuthErrorCode`에 `OTP_NOT_DONE`(400)·`LOGIN_ID_TAKEN`(409)·`DEVICE_TAKEN`(409) · compileJava
- [ ] S2. `OtpStore.isDone`·`deleteDone` · OtpStoreTest 또는 redis-cli
- [ ] S3. `CredentialRepository.existsByLoginId`, `DeviceRepository.existsByDeviceUuid` · compileJava
- [ ] S4. 생성자 `CredentialEntity(member, loginId, pwHash, pinHash)`, `DeviceEntity(member, deviceUuid)` · compileJava
- [ ] S5. `auth/dto` `SignupRequest`(+검사)·`SignupResponse(memberNo)` · compileJava (D2가 (가)면 address 추가)
- [ ] S6. `common/exception/InternalErrorCode`: `LEDGER_DOWN`(503)·`LEDGER_BAD_ANSWER`(502) · compileJava
- [ ] S7. DB1 `MemberEntity` 생성자(memberId, memberNo, name, phone, email, birthDate) · compileJava
서버2 (S8 지금, S9~ D1·D2·D4 뒤), 패키지 `internal/member`
- [ ] S8. `MemberErrorCode`(INVALID_INPUT, PHONE_TAKEN, TRY_AGAIN)·`MemberException` → S9. `MemberEntity` 필드 → S10. `ProfileEntity` 필드 → S11. 생성자·`isSamePerson`, `ProfileEntity.first`·`isNowUsing` → S12. Repository(`existsByMemberNo`, `findFirstByPhoneOrderByProfileIdDesc`, `findFirstByMemberOrderByVersionDesc`) → S13. `MemberAddRequest`·`MemberAddResponse` → S14. `MemberService.addMember`+`makeMemberNo` → S15. `MemberController` 201/200 · openssl로 201, 재전송 200 같은 id
서버1 (S15 뒤)
- [ ] S16. `InternalMemberRequest`·`Response` → S17. `InternalMemberClient.addMember`(에러 바꾸기·시간 제한 3s/5s) → S18. `SignupSaver.save` → S19. `SignupService.signup` → S20. `CustomerAuthController` `/signup` 201 → S21. 끝까지 확인 + M5 `[x]`

## 2-1. 멈춘 것: 서버1 로그 체계 — B1~B4 끝, B5~B7은 직원 로그인 뒤
- B `audit` = **직원 감사로그**(조회·열람 포함, 고치거나 지우지 않음). `member_id` = 대상 고객. 사용법은 Notion "[서버1] 직원 감사로그(@Audit) 사용법". 해시 체인은 후반 선택 과제.
- 직원 로그인이 어디에도 없음 → "직원 로그인 서버1에 만들기" planner 따로 → B5 고객 상세 `@Audit("VIEW_MEMBER")`(계좌 대상이면 주인 넘기는 법 정하기) · B6 직원 로그인 성공·실패 · B7 목록 조회
- C `member_event`(고객 행동, FDS용)는 허유현 님과 칸 정한 뒤 (`MemberEventType` → Entity → Service.add → 로그인 분기)
- 감사로그 저장 위치 재논의 거리: DB1(지금, 팀 확정) / 서버2 경유 DB2 / AWS 로그 저장소. 바꿔도 `AuditLogService.saveLog`만 바뀜.

## 3. 정한 것

- **DB 이름(팀 시트 11-30)**: DB1 = 서비스(서버1), DB2 = 원장(서버2, 로그 테이블 없음). 로컬 서버1 DB 이름은 아직 `db2`.
- **로그는 서버1에만** (DB1). 서버2는 콘솔 로그만, 나중에 `X-Request-Id`를 넘겨 이어 봄.
- **고객 인증**: 가입 = 문자 인증(솔라피). 통장 개설 = 신분증 OCR + 얼굴 비교(시트 25번).
- **인증번호**: Redis, 6자리, BCrypt, 유효 3분, 재발송 30초 뒤, 5번 틀리면 끝. 만료·이미 씀·없음은 `CODE_NOT_FOUND` 하나로.
- **회원가입 발송**: 가입한 번호면 409. 문구 `[FINK] 인증번호 123456 (3분 안에 입력해 주세요)`.
- 번호 형식 `01[016789]\d{7,8}`. 상태 코드: 429(재발송·5회), 409(가입한 번호), 400(없음·틀림·형식), 502(문자)
- **에러 코드 enum**: `implements ErrorCode`, 필드 `status`·`message`. **enum은 `EnumType.STRING`**.
- **주소**: `/api/customer/**`, `/api/staff/**`. **JWT**: Nimbus, 토큰에는 id(sub)와 role만.
- **ddl-auto=update는 컬럼·테이블을 안 지운다**: 이름을 바꾸거나 엔티티를 지우면 직접 DROP (`otp` 테이블 남아 있음).

## 4. 남은 결정

- 직원 로그인 실패 때 입력한 사번을 target_key에 넣을지 — B6 전에
- 5회 틀린 뒤 재발송하면 fails=0으로 새로 시작(지금 동작) · 번호당 하루 발송 제한은 나중에
- 로그 보기: Grafana(DB 바로 연결, 로컬 Docker) / CloudWatch — A·B 뒤에, 배포는 박현민 님과

팀과
- 시트: `request_log` 추가, `audit` 칸 3개 추가·member_id, 공통 칸 이름 통일. 6번 `otp` 쓸지 지울지.
- 허유현 님(FDS): `member_event` 칸·event_type·읽는 방식·해외 IP 판정 위치
- audit: action 이름 규칙(`VIEW_MEMBER`, `FREEZE_ACCOUNT`…), 목록 조회 때 검색 조건 남길지, 보관 기간, RDS 권한 회수(박현민 님)
- 배포 때 Redis 위치, ALB 쓰는지
- 회원가입(서버2 S9~ 막음): **D1** DB2 `member.password_hash` 빼기(제안) · **D2** `profile.address`·`email` NOT NULL — 제안: email 필수, address는 NULL 허용 후 통장 개설 때 새 판 · **D4** 서버2 엔티티 init.sql/시트 기준, 로컬 H2→PostgreSQL(제안, H2는 member_no CHECK 없음) + `LedgerEntry` 칸 차이 · **D5** 전화번호 숫자만(init.sql 시드는 하이픈)
- 나와: D3 DB1 사본 칸 줄이기(나중) · D9 loginId·비밀번호 규칙(login_id 30자) · D10 탈퇴 회원 재가입(지금은 409)

## 5. 다음 순서

1. 노트북 준비(아래 6번 "노트북에서 처음 할 것") → (B1~B4 끝)
2. (지금) 회원가입 S1~S8 → 팀과 D1·D2·D4·D5 → S9~S21. 팀원에게 인증서 스크립트 공지(`scripts/make-dev-certs.ps1`, 서버1·2 모두 인증서 없으면 안 켜짐)
2-1. **서버1→서버2 통신 = mTLS (12-03 팀 확정)** — 회원가입 S6~·이체 503 해제의 선행 조건. 네트워크는 B안(VPC 두 개 + 피어링)
   - 인증서: 사설 CA `fink-ca`(루트 1단계, 폐기 없음, 365일), 로컬 `C:\fink-certs` (저장소 밖, 한글 경로 피함). CN: 서버1 `external-server`, 서버2 `internal-server`(SAN localhost)
   - 로컬 확인은 curl 말고 `openssl s_client` (이 PC curl은 Schannel 빌드라 PEM 클라이언트 인증서 못 씀)
   - [x] M1. openssl로 CA·서버1·서버2 인증서 발급 · `openssl verify` OK
   - [x] M2. 서버2 SSL bundle `server2` + `client-auth=need` · 인증서 없으면 `certificate required`, 서버1 인증서면 HTTP 401
   - [x] M3. 서버2 `security/SecurityConfig`: 명단 `serverList`(external-server, ROLE_SERVER) + `x509()`, `/internal/**`만 SERVER, 나머지 denyAll, STATELESS · 서버1 인증서 → 503 LEDGER_NOT_READY, `/` 403, 명단 밖 CN 403, 인증서 없음 TLS 거부
   - [ ] M3-다음. 고객 번호 넘기기: `LedgerController`가 `LedgerCallerVerifier.findTrustedMemberId`로 회원 ID도 요구함 → 서버1이 헤더로 넘길지 등 방식 정하기 (이게 없으면 계속 503)
   - [x] M4. 서버1: `spring-boot-starter-restclient`(Boot 4에서 분리됨), SSL bundle `internal` + `internal.url`, `config/InternalClientConfig`의 빈 `internalClient`(`RestClientSsl.fromBundle("internal")`) · 서버1 새 코드로 정상 기동. 동기 RestClient 선택(MVC·MDC·트랜잭션 유지)
   - [ ] M5. 끝까지 확인: 서버1 API → 서버2 200
   - 현황: 서버2 actuator 없음, `LedgerCallerVerifier`·`LedgerRequestStore` 구현 없음 → ledger API 전부 503
3. 직원 로그인 서버1에 만들기 (planner) → B5~B7
4. refresh 토큰(Redis) · `GlobalExceptionHandler`에 405 추가 (지금은 500)
5. **나중: 이상탐지(detection)용 거래 맥락 (12-02 planner, 허유현 님과 합의 후)**
   - 새 거래 로그 테이블은 안 만듦. detection.transaction_id → DB1 `transfer` PK (ledger 사본은 3개월 뒤 지워지고 이체 1건이 2줄이라 안 맞음). AML용으로 nullable.
   - `transfer`에 맥락 칸 3개: `log_request_id`(요청 번호, PK `request_id`와 이름 겹쳐서), `source_ip`, `device_id`. 반대하면 1:1 `transfer_context`. 로그인 직후·새 기기·PIN 실패는 C `member_event`에서 찾음.
   - [ ] T1 `TransferEntity` 필드 3개 · `\d transfer` → [ ] T2 생성자 + `RequestInfo`·`LoginPerson` · compileJava → [ ] T3 `TransferService.create` 접수 때 채우기(503 풀리고 서버2 연동 뒤) · 이체 1번 → 1줄, IP가 request_log와 같음 → [ ] T4 = C1~C4 → [ ] T5 서버3 탐지 연결 · detection 1줄 → [ ] T6 `GET /api/staff/detections` + `@Audit`(직원 로그인 뒤)
   - 팀과: transaction_id 기준, transfer 칸 추가 동의(transfer 담당), 원장 기록 전(차단)/후(사후) 탐지, 서버3이 DB1 직접 읽기/서버1이 호출, 해외 IP·새 기기 판정 위치, 동결 결재(restriction `registered_by ≠ approved_by`라 직원 2명, 자동 동결 불가), action_status 영어/한글, detection 시트 번호·`incident`와 겹침
   - ⚠️ 팀에 알릴 것: `LedgerEntry` 칸(channel, occurred_at)과 init.sql ledger 칸(counterparty_account_no, memo, created_at)이 다름

## 6. 로컬 환경

- PostgreSQL 17, DB `db2`, psql `C:\Program Files\PostgreSQL\17\bin\psql.exe`.
- `application.properties`는 `.gitignore` 대상(항목은 `.example`). 솔라피 키 만료 90일. **허용 IP는 장소·시간 따라 바뀜** → 502 `허용되지 않은 IP(…)`가 나오면 콘솔 메시지의 IP를 솔라피 콘솔에 추가.
- **Redis**(6379): 노트북 = redis-windows 8.10.2(`redis-server.exe` 창 켜 두기) · 데스크톱 = WSL Ubuntu redis-server 8.0.5(**Ubuntu 창 켜 두기**, 확인 `redis-cli ping`).
- **로컬 테스트 고객**(데스크톱 `db2`만): member 9001 / login_id `test9001` / 기기 `test-device-9001` / PIN `246810`.
- IntelliJ Database 패널: Schemas에서 `db2 > public` 체크. CPU 높으면 SDK 다시 등록.
- internal-server는 로컬 H2 메모리 DB. ai-server는 `.venv` + `pip install -r requirements.txt`.

노트북에서 처음 할 것
1. `git pull` (데스크톱에서 push 했는지 먼저 확인)
2. `application.properties`에 A1 두 줄 추가 (`server.forward-headers-strategy=native`, `logging.pattern.level=%5p [%X{requestId:-}]`)
3. Redis 켜기 → 서버 실행 → `request_log` 테이블 생겼는지 확인
4. 테스트 고객 넣기 (Claude에게 부탁: BCrypt 해시 만들어 member·credential·device INSERT)
5. `OtpStoreTest`·`AuditAspectTest`가 커밋 안 된 채 있으면 커밋
