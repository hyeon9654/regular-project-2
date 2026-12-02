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

## 2. 지금 하던 것: 고객 회원가입 API `POST /api/auth/customer/signup` (12-02 planner)

done 키 있는 번호로 member·credential·device를 한 번에 만들고 done 키 삭제. `@Audit` 안 붙임.
- ⚠️ member 번호는 원장(서버2)에서 받아야 함(DB1 member는 사본, `@GeneratedValue` 없음). **서버2에 회원 등록 API 없음**, 서버1→서버2 통신도 없음 → S6~S9는 팀 결정 뒤.
  A: 서버2 `POST /internal/members`(member+profile) → 번호 받아 DB1 사본 저장(규칙에 맞음) / B: 가입은 DB1만, 원장 등록은 통장 개설 때(시트 1번 뜻 바꿈)
- 완료 조건: 201·세 테이블 1줄씩·done 삭제 / done 없음·재요청 400 / 가입한 번호 409 / login_id·기기 중복 409(done 남김) / PIN 형식 400 / 가입 직후 로그인 200

서버2 없이 지금
- [ ] S1. 가입 에러 코드: `OTP_NOT_DONE`(400), `LOGIN_ID_TAKEN`(409), `DEVICE_TAKEN`(409) · compileJava
- [ ] S2. `OtpStore.isDone`·`deleteDone` · OtpStoreTest 또는 redis-cli
- [ ] S3. `CredentialRepository.existsByLoginId`, `DeviceRepository.existsByDeviceUuid` · compileJava
- [ ] S4. 생성자 `CredentialEntity(member, loginId, pwHash, pinHash)`, `DeviceEntity(member, deviceUuid)` · compileJava
- [ ] S5. `SignupRequest`(phone, name, birthDate, email, loginId, password, pin, deviceUuid + 검사), `SignupResponse` · compileJava
결정·서버2 뒤
- [ ] S6. `MemberEntity` 생성자(원장에서 받은 memberId·memberNo) → S7. `LedgerMemberClient.addMember`(통신 방식 정한 뒤) → S8. `SignupService.signup`(@Transactional, 원장 등록 뒤 실패 대비 요청 번호) → S9. `SignupController` 201 (Security는 이미 permitAll)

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
- 회원가입: **내 제안 = A안 + 사본 최소 칸**(원본은 DB2, DB1 `member` 사본은 번호·이름·전화·탈퇴 여부만, email·birth_date는 쓰는 곳 생기면. 주소 등은 서버2 조회 API로 + `@Audit`), DB2 `member.password_hash` 빼기(로그인은 서버1 `credential`이 맡음, 원장에 비밀번호 둘 이유 없음), `profile.address`·`email` NOT NULL을 가입 때 어떻게 채우나, 전화번호 하이픈 통일

## 5. 다음 순서

1. 노트북 준비(아래 6번 "노트북에서 처음 할 것") → (B1~B4 끝)
2. (지금) 회원가입 S1~S5 → 팀과 A/B 결정 → S6~S9
2-1. **서버1→서버2 통신 방식: 팀과 다시 정하기** — 회원가입 S6~·이체 503 해제의 선행 조건
   - 확정: 메시지 큐 안 씀. 미정: mTLS(내 제안) / Redis 일회용 토큰(팀원 제안). 네트워크는 B안(VPC 두 개 + 피어링)
   - 설득 자료: Notion 팀 회의 "서버1 → 서버2 통신: mTLS와 PKI (Redis 토큰과 비교)". 정해지면 planner 다시
   - 현황: 서버2 SecurityConfig·actuator 없음, `LedgerCallerVerifier`·`LedgerRequestStore` 구현 없음 → ledger API 전부 503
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
