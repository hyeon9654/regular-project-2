# 세션 인수인계

마지막 갱신: 2026-11-30 · 브랜치 `주석암` · 이 파일은 `주석암`에 커밋한다 (main 머지 때는 뺀다)

다음 세션의 Claude는 이 파일과 `CLAUDE.local.md`를 먼저 읽고, 아래 "지금 하던 것"의 첫 `[ ]` 섹션부터 이어서 알려 준다.
진행 방식(내가 직접 치고, Claude는 한 섹션씩 **짧게**)과 흐름(planner → 이 체크리스트 → 섹션)은 `CLAUDE.local.md`를 따른다.

## 1. 끝난 것

자세한 변경 기록: `git log --oneline main..주석암`

서버1 (external-server)
- **JWT·Security 설정**, **고객 로그인 API** `POST /api/auth/customer/login` (기기 확인, PIN, 5회 잠금). 실행 확인 완료.
- **전역 예외 처리**: 모든 에러 `{code, message}`. 401·403은 `security/SecurityErrorHandler`.
- **엔티티를 새 시트에 맞춤**: Member(phone, withdrawn, email, birthDate), Credential, Device(1인 1기기), `common/entity/BaseTime`.
- **문자 발송 준비**: 솔라피 SDK·설정, `sms/SmsSender`·`SmsErrorCode`(502). 서버 실행 확인.

서버2 (internal-server)
- **감사로그 AOP** (`common/audit/`). ⚠️ 팀 확정(11-30): 감사로그는 **서버1에서만** → 서버1로 옮겨 DB1 `audit`(23번)에 기록하도록 다시 만들고, 서버2 쪽은 지운다.

## 2. 지금 하던 것: 회원가입 문자 인증 (발송 + 확인)

API: `POST /api/auth/customer/signup/otp` (발송), `.../signup/otp/verify` (확인). SecurityConfig는 이미 이 경로를 덮어서 안 고친다.

⏸️ **3-2에서 멈춤**: 인증번호 저장 위치(아래 "남은 결정" 첫 줄)를 팀과 상의 중. **DB면** 아래 체크리스트대로 3-2부터, **Redis면** planner로 흐름표·섹션을 다시 짠다.

- [x] enum(OtpPurpose, OtpChannel), OtpEntity 필드·메서드 · [x] 1. 솔라피 SDK · [x] 2. SmsSender
- [ ] 3. 발송 서비스 `OtpService.sendSignupOtp`
  - [x] 3-1. 가입한 번호 거절: `MemberRepository.existsByPhone`, `OtpErrorCode.ALREADY_SIGNED_UP`(409) — 어느 쪽이든 그대로 씀
  - [ ] 3-2. 1분 재발송 제한: `OtpRepository.findTopByDestinationAndPurposeOrderByCreatedAtDesc`, `OtpEntity.canResend(now)`, `RESEND_TOO_SOON`(429)
  - [ ] 3-3. 6자리(`makeCode`, SecureRandom) → BCrypt → `createForSignup` 저장 → 문자 → `return expiresAt` · 확인: compileJava
- [ ] 4. 발송 API · `OtpController`, `dto/OtpSendRequest`(phone `@Pattern`), `OtpSendResponse`(expiresAt) · 확인: otp 줄·문자 도착, 60초 안 재요청 429
- [ ] 5. 확인 서비스 · `verifySignupOtp` (`noRollbackFor`), NOT_FOUND·ALREADY_USED·EXPIRED·TOO_MANY_FAILS·MISMATCH
- [ ] 6. 확인 API · `POST /verify`, `OtpVerifyRequest`(phone, code `\d{6}`)

흐름표 (DB 방식)
- 발송: now → 가입한 번호 거절 → 최근 SIGNUP 기록이 1분 안이면 거절 → 6자리 → BCrypt → 저장(만료 now+3분) → 문자 → expiresAt. 문자 실패 시 저장도 롤백.
- 확인: now → 최근 기록(없으면 NOT_FOUND) → isFinished → isTimeOver → isTooManyFails → matches(틀리면 addFail, 5회면 TOO_MANY_FAILS) → finish(now)

## 3. 정한 것

- **DB 이름(팀 시트 11-30)**: DB1 = 서비스(서버1), DB2 = 원장(서버2, 로그 테이블 없음). 로컬 서버1 DB 이름은 아직 `db2`.
- **고객 인증**: 가입 = 문자 인증(솔라피). 통장 개설 = 신분증 OCR + 얼굴 비교(시트 25번). 다른 은행 연결·1원 인증 안 함.
- **인증번호**: 6자리, BCrypt, 유효 3분, 재발송 1분 뒤, 5번 틀리면 끝.
- **회원가입 발송**: 가입한 번호면 409. 문구 `[FINK] 인증번호 123456 (3분 안에 입력해 주세요)` (프로젝트 이름 FINK).
- **에러 코드 enum**: `implements ErrorCode`, 필드 이름은 `status`·`message` (`getStatus()` 약속 때문).
- **enum은 `EnumType.STRING`**. enum 값을 추가하면 로컬 DB CHECK 제약을 다시 만든다.
- **주소**: `/api/customer/**`, `/api/staff/**`.
- **JWT**: Nimbus(oauth2-resource-server). Spring Boot 4.2 / Security 7.1 / Jackson 3. 토큰에는 id(sub)와 role만.
- **ddl-auto=update는 컬럼을 안 지운다**: 필드 이름을 바꾸면 예전 컬럼을 직접 DROP.

## 4. 남은 결정

회원가입
- **인증번호 저장 위치 (팀과 상의, 2026-12-01)**: (1) DB `otp` 테이블 — 지금 코드 그대로, 시트 6번과 맞음 / (2) Redis(해시·틀린 횟수 TTL 3분, 재발송 키 1분, 인증완료 키 10분) + 기록은 `audit` — 더 깔끔, Redis·감사로그는 어차피 만듦. 대신 시트 6번 정리(직원 로그인 인증 포함), `OtpEntity`·`OtpChannel` 지움. Claude 추천 (2).
- 확인 API 응답: (A, 추천) 200만 / (B) 가입용 토큰 발급
- 번호 형식 `01[016789]\d{7,8}`(하이픈 없이). 상태 코드: 429(재발송·5회), 409(이미 씀), 400(없음·만료·틀림), 502(문자)

팀과
- 시트 `8-1·8-2·8-4` 탭은 아직 예전 DB 이름
- 비밀번호 찾기를 이메일로 할지 (안 쓰면 email 삭제)
- 시트 25번 `face_score` → `double precision`

## 5. 다음 순서

1. 팀 결정 듣기 → DB면 3-2부터 / Redis면 Redis 설치 → planner로 다시 짜기
2. 회원가입 문자 인증 끝내기 (섹션 4~6)
3. 서버1 감사로그(AOP → DB1 `audit`) 옮기기
4. refresh 토큰(Redis)

## 6. 로컬 환경

- PostgreSQL 17, 서비스 `postgresql-x64-17`, DB `db2`, psql `C:\Program Files\PostgreSQL\17\bin\psql.exe`. Docker 안 씀. **Redis 설치 안 됨.**
- `application.properties`는 `.gitignore` 대상(항목은 `.example`). 솔라피 키·발신번호(본인 번호) 들어 있음, SMS 권한만, 키 만료 90일. **허용 IP는 집 PC만** → 노트북·다른 곳은 솔라피 콘솔에서 IP 추가.
- internal-server는 로컬 H2 메모리 DB.
