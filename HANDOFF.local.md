# 세션 인수인계

마지막 갱신: 2026-12-04 · 브랜치 `주석암` · 이 파일은 `주석암`에 커밋한다 (main 머지 때는 뺀다)

다음 세션의 Claude는 이 파일과 `CLAUDE.local.md`를 먼저 읽고, 아래 "지금 하던 것"의 첫 `[ ]` 섹션부터 이어서 알려 준다.
진행 방식(내가 직접 치고, Claude는 한 섹션씩 **짧게**, **부품 먼저**)과 흐름(planner → 이 체크리스트 → 섹션)은 `CLAUDE.local.md`를 따른다.

## 1. 끝난 것

자세한 변경 기록: `git log --oneline main..주석암`

서버1 (external-server)
- **JWT·Security**, **고객 로그인** `POST /api/auth/customer/login` (기기 UUID → memberId → PIN, 5회 잠금). 전역 예외 `{code, message}`.
- **엔티티**: DB1 member 없음(12-03). credential(`@Id Long memberId`, pinHash…)·device(`Long memberId` unique)는 DB2 member_id 값을 숫자로만 가짐. `common/entity/BaseTime`.
- **회원가입 문자 인증** 발송·확인 (Redis `OtpStore`: 코드 3분, `wait:` 30초, `done:` 10분). 솔라피 502.
- **감사로그 AOP**(`common/audit/`), **요청 로그**(`common/log/RequestLogFilter`, `X-Request-Id`, `request_log`).
- **mTLS(12-03)**: 사설 CA `fink-ca`, `scripts/make-dev-certs.ps1`(→ `C:\fink-certs`). 서버2 `client-auth=need` + `SecurityConfig` CN 명단(`external-server`). 서버1 `config/InternalClientConfig` 빈 `internalClient`(RestClient). 로컬 확인은 `openssl s_client`.
- ⚠️ 테스트 `OtpStoreTest`가 git에 없음 → 노트북 확인.

## 2. 지금 하던 것: 고객 회원가입 (아이디·비밀번호 없음, DB1 member 없음)

- 받는 것: 이름, 생년월일, 전화(문자 인증 done), 이메일(선택), 주소, PIN 6자리, 기기 UUID. 로그인은 그대로 UUID+PIN.
- 저장: DB2 member(이름·생일) + profile 1판(전화·이메일·주소) / DB1 credential(PIN 해시)·device(UUID).
- 흐름: 서버1 `POST /api/auth/customer/signup` → mTLS 서버2 `POST /internal/members` → `{memberId, memberNo, created}` → 서버1이 credential·device 저장 → done 삭제. 원격 호출은 트랜잭션 **밖**.
- 서버1 순서: done 확인(400 `OTP_NOT_DONE`) → 기기 중복(409 `DEVICE_TAKEN`) → PIN 해시 → 서버2 등록 → credential 이미 있으면 409 `ALREADY_SIGNED_UP` → `SignupSaver.save` → done 삭제. 실패하면 done 남김.
- 서버2 순서: 전화로 최근 profile 찾기 → 그 회원 최신 판이 같은 번호·`isNowUsing`이면 `isSamePerson` ? 200 기존 값 : 409 `PHONE_TAKEN` → 없으면 회원 코드 만들기(겹치면 다시, 5번 넘으면 503 `TRY_AGAIN`) → member + `ProfileEntity.first` 저장 201. 예외는 `MemberController` 안 `@ExceptionHandler`.
- 서버1 에러 바꾸기: 서버2 409 → `ALREADY_SIGNED_UP` / 그 밖 → `LEDGER_BAD_ANSWER` 502 / 연결 실패 → `LEDGER_DOWN` 503
- 완료 조건: 201·memberNo, DB2 member·profile 1줄씩, DB1 credential·device 1줄씩, done 없음 / 가입 직후 로그인 200 / done 없음 400 / 기기 중복·다른 사람 번호·재가입 409 / 형식 400 / 서버2 꺼짐 503 / DB1만 지우고 재가입 → 201 같은 memberNo

- [x] S1~S14. 서버1 정리(credential·device를 Long memberId로, member 패키지·login_id 삭제, 로컬 DB 정리) · `SignupRequest`·`SignupResponse` · `InternalErrorCode` · 서버2 `member/`: `MemberErrorCode`·`MemberException`, `MemberEntity`·`ProfileEntity`(+`common/entity/BaseTime`, `@EnableJpaAuditing`), `isSamePerson`·`first`·`isNowUsing`, `MemberRepository`·`ProfileRepository`
- [ ] S15. `MemberAddRequest`(name, birthDate, phone, email, address)+검사 · `MemberAddResponse`(memberId, memberNo, created)
- [ ] S16. `makeMemberNo` (`M-` + 오늘 `yyyyMMdd` + `-` + 숫자 4자리 무작위)
- [ ] S17. `MemberService.addMember` → S18. `MemberController` 201/200 · openssl로 201, 재전송 200 같은 id, 다른 이름 409, 빈 이름 400
- [ ] S19. `InternalMemberRequest`·`Response` → S20. `InternalMemberClient.addMember`(에러 바꾸기, 시간 제한 3s/5s) → S21. `SignupSaver.save` → S22. `SignupService.signup` → S23. `/signup` 201 → S24. 완료 조건 전부 + M5
- 나중: 기기 변경 본인 확인, 약관 동의, D10 탈퇴 회원 재가입(지금은 409)

## 2-1. 멈춘 것
- **서버1 로그 B5~B7**: 직원 로그인이 없음 → "직원 로그인 서버1에 만들기" planner 먼저. C `member_event`는 허유현 님과 칸 정한 뒤.
- **mTLS M3-다음**: `LedgerController`가 회원 ID도 요구(`LedgerCallerVerifier`·`LedgerRequestStore` 구현 없음 → ledger API 전부 503). 서버1이 넘기는 방식 정하기.
- **이상탐지 거래 맥락(T1~T6)**: `transfer`에 `log_request_id`·`source_ip`·`device_id` 칸. 허유현 님과 합의 후. 자세한 건 12-02 커밋 `86da20f`의 HANDOFF.

## 3. 정한 것

- **회원 코드(12-04 팀)**: `M-YYYYMMDD-NNNN` (가입 날짜 + 숫자 4자리 무작위, 예 `M-20261010-1234`).
- **DB 이름**: DB1 = 서비스(서버1), DB2 = 원장(서버2). 로컬 서버1 DB 이름은 아직 `db2`. 서버2 로컬은 H2 `create-drop`(엔티티가 테이블을 만듦).
- **로그는 서버1에만** (DB1). 서버2는 콘솔 로그만.
- **인증번호**: Redis, 6자리, BCrypt, 3분, 재발송 30초, 5번 틀리면 끝. 가입한 번호 409는 가입 단계에서(서버2).
- 번호 형식 `01[016789]\d{7,8}`. **에러 코드 enum**: `implements ErrorCode`, `status`·`message`. 서버2는 `ledger` 모양(패키지별 예외 + 컨트롤러 `@ExceptionHandler`).
- **주소**: `/api/customer/**`, `/api/staff/**`. **JWT**: Nimbus, sub(id)와 role만.
- **ddl-auto=update는 컬럼·테이블을 안 지운다**: 엔티티를 바꾸면 직접 DROP.

## 4. 남은 결정 (팀과)

- 회원가입: **12-03 시트 고친 것 알리기**(DB1 credential login_id·pw_hash 삭제, member_id FK 표시 빼기, DB2 member.password_hash 삭제) · **init.sql(hsyonii)**: member.password_hash 삭제, 회원 코드 CHECK `^M-[0-9]{8}-[0-9]{4}$`·시드, profile.email NOT NULL 빼기 · **D4** 서버2 로컬 H2→PostgreSQL · **D5** 전화번호 숫자만(시드는 하이픈)
- 서버2 예외 통일 제안(hyeon9654): 공통 `BusinessException`·`GlobalExceptionHandler`로 `ledger`·`member` 맞추기
- 인증서 스크립트 공지(`scripts/make-dev-certs.ps1`, 서버1·2 모두 인증서 없으면 안 켜짐)
- `LedgerEntry` 칸(channel, occurred_at)과 init.sql ledger 칸이 다름
- 허유현 님(FDS): `member_event` 칸 · audit action 이름·보관 기간 · 배포 Redis 위치, ALB · 로그 보기(Grafana/CloudWatch)

## 5. 다음 순서

1. 회원가입 S15~S18(서버2) → S19~S24(서버1 연결, M5 확인)
2. 직원 로그인 서버1에 만들기 (planner) → B5~B7
3. refresh 토큰(Redis) · `GlobalExceptionHandler`에 405 추가 (지금은 500)

## 6. 로컬 환경

- PostgreSQL 17, DB `db2`, psql `C:\Program Files\PostgreSQL\17\bin\psql.exe`. IntelliJ Database: User `postgres`, Database `db2`.
- `application.properties`는 `.gitignore` 대상(항목은 `.example`). 두 서버 모두 mTLS 줄 필요(`C:\fink-certs`). 솔라피 허용 IP는 장소 따라 바뀜(502면 콘솔 IP 추가).
- **Redis**: 노트북 = redis-windows(`redis-server.exe` 창) · 데스크톱 = WSL Ubuntu(창 켜 두기, `redis-cli ping`).
- **로컬 테스트 고객**(데스크톱 `db2`만): member_id 9001 / 기기 `test-device-9001` / PIN `246810`.

노트북에서 처음 할 것
1. `git pull` → `scripts/make-dev-certs.ps1` 실행 → 두 서버 `application.properties`에 mTLS 줄 추가
2. 로컬 `db2` 정리: `DROP TABLE member CASCADE`, `ALTER TABLE credential DROP COLUMN login_id, DROP COLUMN pw_hash` (Claude에게 부탁)
3. Redis 켜기 → 서버1 실행 → 테스트 고객 넣기(credential·device만, Claude에게 부탁)
4. `OtpStoreTest`·`AuditAspectTest`가 커밋 안 된 채 있으면 커밋
