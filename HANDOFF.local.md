# 세션 인수인계

마지막 갱신: 2026-11-30 · 브랜치 `주석암` · 이 파일은 `주석암`에 커밋한다 (main 머지 때는 뺀다)

다음 세션의 Claude는 이 파일과 `CLAUDE.local.md`를 먼저 읽고, 아래 "지금 하던 것"의 첫 `[ ]` 섹션부터 이어서 알려 준다.
진행 방식(내가 직접 치고, Claude는 한 섹션씩)과 흐름(planner → 이 체크리스트 → 섹션)은 `CLAUDE.local.md`를 따른다.

## 1. 끝난 것

자세한 변경 기록: `git log --oneline main..주석암`

서버1 (external-server)
- **JWT·Security 설정**, **고객 로그인 API** `POST /api/auth/customer/login` (기기 확인, PIN, 5회 잠금). 실행 확인 완료.
- **전역 예외 처리**: 모든 에러 `{code, message}`. 401·403은 `security/SecurityErrorHandler`.
- **엔티티를 새 시트에 맞춤**: Member(phone, withdrawn, email, birthDate), Credential(loginId, pwHash, locked), Device(1인 1기기, BaseTime), `common/entity/BaseTime`(created_at).

서버2 (internal-server)
- **감사로그 AOP** (`common/audit/`). 기록 확인은 첫 컨트롤러 때.

## 2. 지금 하던 것: 회원가입 문자 인증 (발송 + 확인)

API: `POST /api/auth/customer/signup/otp` (발송), `POST /api/auth/customer/signup/otp/verify` (확인). SecurityConfig는 이미 이 경로를 덮어서 안 고친다.

- [x] OtpPurpose(SIGNUP)·OtpChannel(SMS) enum, OtpEntity 필드·`createForSignup`·확인 메서드(isTimeOver, isFinished, isTooManyFails, addFail, finish)
- [ ] 1. 솔라피 SDK·설정 항목 · `build.gradle`(`com.solapi:sdk`), `application.properties.example`(sms.api-key / api-secret / from 빈 값) · 확인: compileJava
- [ ] 2. 문자 보내는 빈 · `sms/SmsSender`(`send(to, text)`), `sms/SmsErrorCode`(SEND_FAILED 502) · 확인: 실제 키 넣고 서버 실행 · SDK 사용법은 공식 문서로 먼저 확인
- [ ] 3. 발송 서비스 · `OtpService.sendSignupOtp`, private `makeCode`(SecureRandom 6자리), `OtpRepository.findTopByDestinationAndPurposeOrderByCreatedAtDesc`, `OtpEntity.canResend(now)`, `OtpErrorCode`(RESEND_TOO_SOON) · 확인: compileJava
- [ ] 4. 발송 API · `OtpController`, `dto/OtpSendRequest`(phone `@Pattern`), `dto/OtpSendResponse`(expiresAt) · 확인: 요청 → otp 줄·code_hash `$2`·expires_at·문자 도착, 60초 안 재요청 429
- [ ] 5. 확인 서비스 · `OtpService.verifySignupOtp` (`noRollbackFor = BusinessException.class`), 에러 NOT_FOUND·ALREADY_USED·EXPIRED·TOO_MANY_FAILS·MISMATCH · 확인: compileJava
- [ ] 6. 확인 API · `POST /verify`, `dto/OtpVerifyRequest`(phone, code `\d{6}`) · 확인: 맞음 → verified_at, 틀림 → attempt_count, 5회·만료·옛 번호·없는 번호

흐름표 (서비스는 이 순서대로)
- 발송: now → 최근 SIGNUP 기록 → 1분 안이면 거절 → 6자리 → BCrypt → `createForSignup`(만료 now+3분) 저장 → 문자 → expiresAt 응답. 문자 실패 시 예외로 저장도 롤백.
- 확인: now → 최근 기록(없으면 NOT_FOUND) → isFinished → isTimeOver → isTooManyFails → matches(틀리면 addFail 후 MISMATCH / 5회면 TOO_MANY_FAILS) → finish(now)

## 3. 정한 것

- **DB 이름(팀 시트 2026-11-30)**: DB1 = 서비스(서버1), DB2 = 원장(서버2). 로컬 서버1 DB 이름은 아직 `db2`.
- **고객 인증**: 가입 = 문자 인증(CoolSMS/솔라피). 통장 개설 = 신분증 OCR + 얼굴 비교(시트 25번 identity에 face 컬럼 추가함). 다른 은행 계좌 연결·1원 인증은 안 함(다른 은행이 없음). 이체는 우리 은행 계좌끼리만.
- **인증번호**: 6자리, BCrypt 저장, 유효 3분, 재발송 1분 뒤, 5번 틀리면 그 번호 끝. Redis 없이 DB만(Redis는 refresh 토큰 때).
- **enum은 `EnumType.STRING`**. JPA가 CHECK 제약을 만들어서, enum 값을 추가하면 로컬 DB 제약을 다시 만들어야 한다.
- **주소**: `/api/customer/**`, `/api/staff/**` (시트의 `/api/v1/app/**` 대신 내 방식으로 팀에 말해 둠).
- **JWT**: jjwt 대신 Nimbus(oauth2-resource-server). **Spring Boot 4.2 / Security 7.1 / Jackson 3**.
- **토큰에는 id(sub)와 role만**. 고객 앱 `Authorization: Bearer`, 직원 웹 HttpOnly 쿠키.
- **ddl-auto=update는 컬럼을 안 지운다**: 필드 이름을 바꾸면 로컬 DB에서 예전 컬럼을 직접 DROP.

## 4. 남은 결정

회원가입 (섹션 3~6 전에)
- 이미 가입한 번호면 발송을 막을지 (막으면 `MemberRepository.existsByPhone`, 409)
- 확인 API 응답: (A, 추천) 200만. 가입 완료 때 "최근 N분 안에 verified_at"을 DB로 다시 확인 / (B) 가입용 토큰 발급
- 번호 형식: 하이픈 없이 `01[016789]\d{7,8}`
- 상태 코드: RESEND_TOO_SOON·TOO_MANY_FAILS 429, ALREADY_USED 409, NOT_FOUND·EXPIRED·MISMATCH 400, SMS 실패 502
- 문자 내용의 은행 이름

팀과 (Notion 회의 안건 B-1~B-5)
- 팀 시트 `8-1·8-2·8-4` 탭은 아직 예전 DB 이름 → 나중에 팀에 알림
- 감사로그 위치: 시트는 23번 audit이 서비스 DB에만 있는데, 내 `AuditAspect`는 서버2(원장)에 기록
- 비밀번호 찾기를 이메일로 할지 (안 쓰면 member·profile의 email 삭제)
- 시트 25번 `face_score`는 `double` → `double precision`으로

## 5. 먼저 필요한 것 (내가 직접)

- 솔라피 가입, 발신번호 등록, API Key·Secret 발급, 충전. 키는 `application.properties`에만 (채팅에 붙이지 않음).
- 가입 완료(원장 member 생성)는 서버2 회원 생성 API·mTLS가 먼저 필요 → 이번 범위 밖.

## 6. 로컬 환경

- PostgreSQL 17, 서비스 `postgresql-x64-17`, DB `db2`, psql은 `C:\Program Files\PostgreSQL\17\bin\psql.exe`. IntelliJ Database 창에도 연결함. Docker 안 씀. **Redis는 설치 안 됨.**
- `external-server/.../application.properties`는 `.gitignore` 대상. 항목은 `application.properties.example`.
- internal-server는 로컬 H2 메모리 DB.
