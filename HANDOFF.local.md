# 세션 인수인계

마지막 갱신: 2026-12-01 · 브랜치 `주석암` · 이 파일은 `주석암`에 커밋한다 (main 머지 때는 뺀다)

다음 세션의 Claude는 이 파일과 `CLAUDE.local.md`를 먼저 읽고, 아래 "지금 하던 것"의 첫 `[ ]` 섹션부터 이어서 알려 준다.
진행 방식(내가 직접 치고, Claude는 한 섹션씩 **짧게**)과 흐름(planner → 이 체크리스트 → 섹션)은 `CLAUDE.local.md`를 따른다.

## 1. 끝난 것

자세한 변경 기록: `git log --oneline main..주석암`

서버1 (external-server)
- **JWT·Security 설정**, **고객 로그인 API** `POST /api/auth/customer/login` (기기 확인, PIN, 5회 잠금). 실행 확인 완료.
- **전역 예외 처리**: 모든 에러 `{code, message}`. 401·403은 `security/SecurityErrorHandler`.
- **엔티티를 새 시트에 맞춤**: Member(phone, withdrawn, email, birthDate), Credential, Device(1인 1기기), `common/entity/BaseTime`.
- **문자 발송 준비**: 솔라피 SDK·설정, `sms/SmsSender`·`SmsErrorCode`(502). 서버 실행 확인.
- **회원가입 인증번호 발송 API** `POST /api/auth/customer/signup/otp` (Redis `OtpStore`, 30초 재발송 제한, BCrypt, 솔라피 문자). Postman으로 문자 도착·429·400 확인. 409는 번호 있는 회원이 없어 미확인. 테스트 `OtpStoreTest` 3개(실제 Redis 필요).
- **감사로그 AOP를 서버2 → 서버1로 이동** (`common/audit/`, `AuditLogEntity extends BaseTime`). 서버2 쪽은 지움. 사용법은 팀 시트에 공유.
  - 로그인한 직원·회원 번호(JWT sub·role)와 실패 에러 코드(`BusinessException` 이름, 그 밖은 `INTERNAL_ERROR`)를 채움. 테스트 `AuditAspectTest` 6개.
  - 안 한 것: 로그인 기록(토큰 전이라 서비스가 id를 넘겨야 함), 직원이 고객 일을 할 때 `member_id`(대상 고객) → 직원 기능 만들 때.
  - `employeeId`·`memberId`는 `Long`이라 DB에 FK 제약이 안 생김 (시트는 FK). 제약을 걸지 팀과 정할 것.

## 2. 지금 하던 것: 회원가입 문자 인증 (Redis 방식, 2026-12-01 팀 확정) — 다음은 섹션 5

API: `POST /api/auth/customer/signup/otp` (발송), `.../signup/otp/verify` (확인, 200만). SecurityConfig는 이미 이 경로를 덮어서 안 고친다.

Redis 키 (`OtpStore`가 `StringRedisTemplate`으로 다룸, Repository 역할)
- `otp:signup:{phone}` Hash(`hash`=BCrypt, `fails`) 3분 · `otp:signup:wait:{phone}` "1" 30초(`setIfAbsent`) · `otp:signup:done:{phone}` "1" 10분

흐름표
- 발송: now → 가입한 번호 409 → `startWait` 실패면 429 → `makeCode`(SecureRandom) → BCrypt → `saveCode`(putAll + expire 3분) → 문자 → now+3분
- 확인: `findCode` 없으면 400 `CODE_NOT_FOUND` → `getFails`≥5면 429 → `matches` 틀리면 `addFail`(5면 429, 아니면 400 `CODE_WRONG`) → `deleteCode` → `markDone`

- [x] 0~4. Redis 설정, DB 방식 정리, 30초 제한, 번호·저장·문자, 발송 API (위 "끝난 것")
- [ ] 5. 확인 서비스 ①: `verifySignupOtp` 1~2번, `findCode`·`getFails`, `CODE_NOT_FOUND`(400)·`TOO_MANY_FAILS`(429) · 확인: compileJava
- [ ] 6. 확인 서비스 ②: `addFail`·`deleteCode`·`markDone`, `CODE_WRONG`(400) · 확인: compileJava
- [ ] 7. 확인 API: `POST /verify`, `dto/OtpVerifyRequest`(phone, code `\d{6}`) · 확인: 맞으면 200·done 키, 틀리면 400×4 → 429, 성공 뒤 다시 400
- [ ] 8. 감사로그: 두 서비스 메서드에 `@Audit` · 확인: `audit`에 true·false 줄

## 3. 정한 것

- **DB 이름(팀 시트 11-30)**: DB1 = 서비스(서버1), DB2 = 원장(서버2, 로그 테이블 없음). 로컬 서버1 DB 이름은 아직 `db2`.
- **고객 인증**: 가입 = 문자 인증(솔라피). 통장 개설 = 신분증 OCR + 얼굴 비교(시트 25번). 다른 은행 연결·1원 인증 안 함.
- **인증번호**: Redis에 저장. 6자리, BCrypt, 유효 3분, 재발송 30초 뒤 (12-01 변경), 5번 틀리면 끝. 만료·이미 씀·없음은 `CODE_NOT_FOUND` 하나로.
- **회원가입 발송**: 가입한 번호면 409. 문구 `[FINK] 인증번호 123456 (3분 안에 입력해 주세요)` (프로젝트 이름 FINK).
- 번호 형식 `01[016789]\d{7,8}`(하이픈 없이). 상태 코드: 429(재발송·5회), 409(가입한 번호), 400(없음·틀림·형식), 502(문자)
- **에러 코드 enum**: `implements ErrorCode`, 필드 이름은 `status`·`message` (`getStatus()` 약속 때문).
- **enum은 `EnumType.STRING`**. enum 값을 추가하면 로컬 DB CHECK 제약을 다시 만든다.
- **주소**: `/api/customer/**`, `/api/staff/**`.
- **JWT**: Nimbus(oauth2-resource-server). Spring Boot 4.2 / Security 7.1 / Jackson 3. 토큰에는 id(sub)와 role만.
- **ddl-auto=update는 컬럼·테이블을 안 지운다**: 이름을 바꾸거나 엔티티를 지우면 직접 DROP.

## 4. 남은 결정

회원가입 (planner 추천은 앞쪽)
- 문자 실패(502)해도 30초 대기 키 남김(추천) / 실패 시 지움
- 5회 틀린 뒤 30초 지나 재발송하면 fails=0으로 새로 시작(추천) / 잠긴 동안 발송도 막음
- 감사로그 targetKey에 번호: 그대로 / 가림(010****5678) / 안 넣음

팀과
- 시트 6번 `otp` 테이블: 직원 추가 인증에 쓸지, 지울지. 시트에 Redis 키 목록 자리를 둘지.
- 배포 때 Redis 위치 (서버1 EC2 설치 / ElastiCache). refresh 토큰도 같은 Redis.
- 감사로그 action 이름 규칙 (`action` 30자)
- 시트 `8-1·8-2·8-4` 탭은 아직 예전 DB 이름 · 비밀번호 찾기를 이메일로 할지 · 시트 25번 `face_score` → `double precision`

## 5. 다음 순서

1. 회원가입 문자 인증 (위 체크리스트의 첫 `[ ]` 섹션부터)
2. refresh 토큰(Redis)
3. `GlobalExceptionHandler`에 `HttpRequestMethodNotSupportedException` → 405 추가 (지금은 500으로 떨어짐)

## 6. 로컬 환경

- PostgreSQL 17, 서비스 `postgresql-x64-17`, DB `db2`, psql `C:\Program Files\PostgreSQL\17\bin\psql.exe`. Docker 안 씀.
- **Redis**: Windows용 redis-windows 8.10.2 (6379). `redis-server.exe` 창을 켜 두는 동안만 동작 → 개발 전에 직접 켠다. 확인 `redis-cli.exe ping` → PONG.
- IntelliJ Database 패널은 연결 Properties → Schemas에서 `db2 > public`을 체크해야 테이블이 보인다. 드라이버 오류면 Driver Files → Download.
- IntelliJ CPU가 계속 높으면 `idea.log`에서 인덱싱 반복 확인 → SDKs에서 JDK 지우고 다시 등록 (12-01 `ms-17`로 해결).
- `application.properties`는 `.gitignore` 대상(항목은 `.example`). 솔라피 키·발신번호(본인 번호) 들어 있음, SMS 권한만, 키 만료 90일. **허용 IP**: 집 PC + 222.117.126.33(12-01 추가). 다른 곳은 솔라피 콘솔에서 IP 추가 (안 하면 502 `허용되지 않은 IP`).
- ai-server: `.venv` 만들어 `pip install -r requirements.txt`.
- internal-server는 로컬 H2 메모리 DB.
