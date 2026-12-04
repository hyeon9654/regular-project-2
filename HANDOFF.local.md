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
- **mTLS(12-03)**: 사설 CA `fink-ca`, `scripts/make-dev-certs.ps1`(→ `C:\fink-certs`). 서버2 `client-auth=need` + `SecurityConfig` CN 명단. 서버1 빈 `internalClient`(RestClient), 시간 제한 `spring.http.clients.*` 3s/5s.
- **고객 회원가입(12-04)**: 서버1 `POST /api/auth/customer/signup`(`SignupService` → `SignupSendService` mTLS → `SignupSaver`) → 서버2 `POST /internal/members`(`MemberService`, `MemberNoMaker`). 같은 사람 재전송은 서버2가 기존 회원 200, 서버1은 credential 있으면 409. 실패하면 done 남김. S24 완료 조건 전부 통과(201·로그인 200·400·409×3·서버2 꺼짐 503·DB1만 지우고 재가입 같은 memberNo).

서버2 (internal-server)
- **공통 예외**(`common/exception/`, 서버1과 같은 모양). `member`는 `BusinessException`. `ledger`는 컨트롤러 안 핸들러 그대로.
- 테스트 `OtpStoreTest`·`AuditAspectTest`는 커밋하지 않기로 함 (로컬에만 둠).

## 2. 지금 하던 것

- 없음. 다음 기능은 "5. 다음 순서" 1번부터 planner로 시작.
- 회원가입 나중 할 것: 기기 변경 본인 확인, 약관 동의, D10 탈퇴 회원 재가입(지금은 409), 회원정보 수정(`ProfileEntity` 다음 판 메서드), DB2 member·profile 줄 수 직접 확인(H2라 못 봄, D4 뒤).

## 2-1. 멈춘 것
- **서버1 로그 B5~B7**: 직원 로그인이 없음 → "직원 로그인 서버1에 만들기" planner 먼저. C `member_event`는 허유현 님과 칸 정한 뒤.
- **mTLS M3-다음**: `LedgerController`가 회원 ID도 요구. 12-04 main 취합으로 `JdbcLedgerRequestStore`가 들어옴 → 503이 풀렸는지 확인 필요.
- **이상탐지 거래 맥락(T1~T6)**: `transfer`에 `log_request_id`·`source_ip`·`device_id` 칸. 허유현 님과 합의 후. 자세한 건 12-02 커밋 `86da20f`의 HANDOFF.

## 3. 정한 것

- **회원 코드(12-04 팀)**: `M-YYYYMMDD-NNNN` (가입 날짜 + 숫자 4자리 무작위, 예 `M-20261010-1234`).
- **DB 이름**: DB1 = 서비스(서버1), DB2 = 원장(서버2). 로컬 서버1 DB 이름은 아직 `db2`. 서버2 로컬은 H2 `create-drop`(엔티티가 테이블을 만듦).
- **로그는 서버1에만** (DB1). 서버2는 콘솔 로그만.
- **인증번호**: Redis, 6자리, BCrypt, 3분, 재발송 30초, 5번 틀리면 끝. 가입한 번호 409는 가입 단계에서(서버2).
- 번호 형식 `01[016789]\d{7,8}`. **에러 코드 enum**: `implements ErrorCode`, `status`·`message`. 두 서버 모두 `BusinessException` + `GlobalExceptionHandler`.
- **주소**: `/api/customer/**`, `/api/staff/**`. **JWT**: Nimbus, sub(id)와 role만.
- **ddl-auto=update는 컬럼·테이블을 안 지운다**: 엔티티를 바꾸면 직접 DROP.

## 4. 남은 결정 (팀과)

- 회원가입: **12-03 시트 고친 것 알리기**(DB1 credential login_id·pw_hash 삭제, member_id FK 표시 빼기, DB2 member.password_hash 삭제) · **init.sql(hsyonii)**: member.password_hash 삭제, 회원 코드 CHECK `^M-[0-9]{8}-[0-9]{4}$`·시드, profile.email NOT NULL 빼기 · **D4** 서버2 로컬 H2→PostgreSQL · **D5** 전화번호 숫자만(시드는 하이픈)
- 서버2 예외 통일: `member`는 공통 처리기로 옮김(12-04). `ledger`도 옮길지 hyeon9654 님과.
- `origin/main`에 `HANDOFF.local.md`가 들어가 있음 → 지울지 정하기
- 인증서 스크립트 공지(`scripts/make-dev-certs.ps1`, 서버1·2 모두 인증서 없으면 안 켜짐)
- `LedgerEntry` 칸(channel, occurred_at)과 init.sql ledger 칸이 다름
- **서버 시간대 한국으로 통일**: 지금 `now()`·`@CreatedDate`는 JVM 기본 시간대를 따르고 설정이 없음 → EC2(UTC)면 9시간 밀림. 서버1·2 main에서 지정 vs EC2 `-Duser.timezone=Asia/Seoul`. 코드는 시간대 없이 `now()`로 통일(`MemberNoMaker` 포함)
- 허유현 님(FDS): `member_event` 칸 · audit action 이름·보관 기간 · 배포 Redis 위치, ALB · 로그 보기(Grafana/CloudWatch)

## 5. 다음 순서

1. 직원 로그인 서버1에 만들기 (planner) → B5~B7
2. refresh 토큰(Redis) · `GlobalExceptionHandler`에 405 추가 (지금은 500)
3. (선택) 서버1 `InternalErrorCode`의 `LEDGER_DOWN`·`LEDGER_BAD_ANSWER` → `INTERNAL_*`로 이름 바꾸기

## 6. 로컬 환경

- PostgreSQL 17, DB `db2`, psql `C:\Program Files\PostgreSQL\17\bin\psql.exe`. IntelliJ Database: User `postgres`, Database `db2`.
- `application.properties`는 `.gitignore` 대상(항목은 `.example`). 두 서버 모두 mTLS 줄 필요(`C:\fink-certs`). 솔라피 허용 IP는 장소 따라 바뀜(502면 콘솔 IP 추가).
- **Redis**: 노트북 = redis-windows(`redis-server.exe` 창) · 데스크톱 = WSL Ubuntu(창 켜 두기, `redis-cli ping`).
- **로컬 테스트 고객**(데스크톱 `db2`만): member_id 9001 / 기기 `test-device-9001` / PIN `246810`. 서버2가 H2라 서버2에는 없음.
- **curl**: 윈도우 curl은 mTLS PEM을 못 씀(→ `openssl s_client`), 한글 본문은 `--data-binary @파일`(UTF-8)로 보내야 깨지지 않음.

다른 PC에서 처음 할 것
1. `git pull` → `scripts/make-dev-certs.ps1` 실행 → 두 서버 `application.properties`에 mTLS 줄 + 시간 제한 2줄
2. 로컬 `db2` 정리: `DROP TABLE member CASCADE`, `ALTER TABLE credential DROP COLUMN login_id, DROP COLUMN pw_hash`, `ALTER TABLE device DROP COLUMN registered_at` (Claude에게 부탁)
3. Redis 켜기 → 서버1 실행
