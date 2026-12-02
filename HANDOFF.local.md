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
- **회원가입 문자 인증** 발송 `POST /api/auth/customer/signup/otp`, 확인 `.../otp/check`(200만). Redis `OtpStore`: `otp:signup:{phone}` Hash(hash, fails) 3분 · `wait:` 30초 · `done:` 10분(회원가입 API가 확인하고 지울 것). 솔라피 `sms/SmsSender`(502). `@Audit`는 B4에서.
- **감사로그 AOP 서버1로 이동** (`common/audit/`). 로그인한 사람은 `common/log/LoginPerson.findNow()`로 읽음.
- **요청 로그(A)** (`common/log/`): `RequestLogFilter`가 모든 요청에 `X-Request-Id`(UUID)를 붙이고 MDC에 requestId·sourceIp, 끝나면 `request_log`에 한 줄. SecurityConfig에서 `SecurityContextHolderFilter` 뒤에 등록(@Component 없음). 400·401·403(CSRF 포함)·X-Forwarded-For·쿼리 제거·고객 member_id 확인.
- ⚠️ 테스트 `OtpStoreTest`·`AuditAspectTest`가 git에 없음 → 노트북에 커밋 안 된 채 있는지 확인.

## 2. 지금 하던 것: 서버1 로그 체계 (12-01 planner) — 다음은 B1

목적별 테이블, 공통 칸(`request_id`, `source_ip`, `member_id`, `employee_id`, `created_at`), `request_id`로 연결.
- **B `audit` = 직원 감사로그 (12-02 다시 짬)**: 직원이 한 일(누가·언제·어디서·무엇을·누구 것을·성공 여부), **고객 정보 조회·열람 포함**. 한 번 쓴 줄은 고치거나 지우지 않음(setter·UPDATE·DELETE 없음, 배포 때 RDS 권한도 회수).
  칸: 기존 + request_id, source_ip, method_name. "누구 것을"은 target_type(테이블 영어 이름)·target_key. **`member_id` = 대상 고객**(일한 사람 아님, 12-02): 대상이 계좌여도 그 주인을 남겨 "고객 X를 누가 봤나"를 한 번에 찾음. workstation 칸은 직원 추가 인증 정해진 뒤.
- C `member_event`(고객 행동, FDS용): 문자 인증·고객 로그인 실패 등은 여기로 · 서비스에서 직접 호출 · 허유현 님과 칸 정한 뒤 시작
- 안 함: @Async · 해시 체인은 후반에 시간 남으면 선택 과제
- ⚠️ 직원 로그인은 아직 어디에도 없음(employee 엔티티·`/api/staff/**` 없음) → B5~B7 전에 "직원 로그인 서버1에 만들기"를 기능 하나로 planner 따로

- [x] A1~A7. 요청 로그 (위 "끝난 것")

지금 할 것
- [ ] B1. `AuditLogEntity` 칸 3개(requestId, sourceIp, methodName) + `succeeded`·`failed` 매개변수, memberId 주석을 "대상 고객"으로 · 확인: `\d audit`
- [ ] B2. `AuditAspect` 칸 3개 채우기(`RequestInfo`, `MethodSignature`), @AuditTarget 첫 값에서 멈춤, memberId는 로그인한 사람에서 꺼내지 않고 새 `@AuditMember`(대상 고객) 매개변수에서 · 확인: compileJava
- [ ] B3. `AuditAspect` 버그: 성공 저장을 try 밖으로, `@Order(1)` · 확인: compileJava
- [ ] B4. `AuditAspectTest`(테스트 전용 @Audit 빈: 성공 1개, BusinessException 1개) · 확인: 성공 true 1줄, 실패 false 1줄 + error_code, 새 칸 3개 채워짐

직원 로그인 뒤
- [ ] B5. 첫 직원 업무 API(예: 고객 상세)에 `@Audit("VIEW_MEMBER")` + `@AuditTarget("member")` · 확인: 직원 토큰 200 → 1줄(employee_id 채워짐), 고객 토큰 403 → 줄 안 늘어남
- [ ] B6. 직원 로그인 성공·실패 기록 · 확인: 비밀번호 틀리면 false 1줄
- [ ] B7. 목록 조회(검색) 기록 · 확인: 목록 1번에 1줄(target_key 비움)
- C1~C4는 합의 후 (`MemberEventType` → Entity → Service.add → 로그인 분기)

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

## 5. 다음 순서

1. 노트북 준비(아래 6번 "노트북에서 처음 할 것") → B1~B4
2. 회원가입 API 본체 (`done` 키 확인 후 회원 만들기)
3. 직원 로그인 서버1에 만들기 (planner) → B5~B7
4. refresh 토큰(Redis) · `GlobalExceptionHandler`에 405 추가 (지금은 500)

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
