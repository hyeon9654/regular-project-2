# 세션 인수인계

마지막 갱신: 2026-12-11 · 브랜치 `주석암` · 이 파일은 `주석암`에 커밋한다 (main 머지 때는 뺀다)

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

- **고객 계좌 개설(12-05)**: 서버1 `POST /api/customer/accounts`(pin·accountPassword → `PinCheckService` → BCrypt → `AccountSendService` mTLS) → 서버2 `POST /internal/accounts`(`AccountNoMaker` 5번 시도). 여러 계좌 허용, 201 `{accountNo, balance:0}`. 201·400·401·423·503 통과. 로그인도 `PinCheckService` 사용. 토큰 없는 POST는 CSRF가 먼저 막아 403.
- **신분증 확인 M13·M14(12-06)**: `idcard` 패키지. `POST /api/customer/id-cards`(multipart `idType`·`image`, jpg·png 5MB) → 구글 Vision → `IdCardParser`(제목으로 종류 확인, 이름=주민번호 위 줄, 주민번호는 생년월일 계산 뒤 버림) → Redis `idcard:read:` 10분. `POST /id-cards/confirm` 204 → 서버2 `POST /internal/members/{id}/same-person` `{same}` → `idcard:done:` 10분, `@Audit("신분증 확인")`. 계좌 개설이 done 없으면 400 `IDCARD_NOT_DONE`, 성공하면 지움. 공통 400(칸 빠짐·오타)·413 `FILE_TOO_BIG` 처리기 추가. 실제 사진으로 200·422·204·201·400·503 통과(사진→204→201 한 번에는 못 봄: 내 번호가 회원 1에 묶임).
- **신분증 가리기·얼굴 확인(M15)·사본 저장(12-08)**: 사진 세우기(`PhotoFixer`) → 구글 → 주민번호 뒷 7자리 덮기(못 찾으면 422) → 가린 사진 Redis 10분. 사진마다 `cardId`(UUID)를 붙여 신분증·얼굴 통과 표시와 비교(다시 찍으면 예전 표시 무효).
  - 얼굴: `POST /api/customer/id-cards/face`(AWS Rekognition, 80점 이상, 회원별 1시간 5번). `face:done:`은 해시 `cardId`·`score`.
  - 개설 순서(`AccountService`): 신분증·얼굴·PIN → `IdCardCopyService.findReady`·`saveCopy`(S3 `idcard/사진번호.jpg` + DB1 `identity`) → 서버2 → Redis 비움 → `addAccountId`(실패해도 로그만).
  - 설정: `idcard.bucket`, `face.check-on`·`idcard.copy-on`(기본 true, AWS 키 없는 PC는 둘 다 false).
  - 통과: 얼굴 없이·다른 사진 400 `FACE_NOT_DONE`, 201과 계좌 ID 기록, 서버2 꺼짐 503 뒤 같은 사진 재시도 201(`identity` 한 줄 그대로). 개설 시험은 통과 표시와 단색 그림을 redis-cli로 넣어서 함.
  - **처음부터 끝까지 통과(12-09, 데스크톱)**: 실제 면허증·셀카로 로그인 → 신분증 200 → confirm 204 → 얼굴 204(87.7점) → 개설 201. DB2 account·DB1 identity(계좌 ID 채워짐)·S3 사진(뒷 7자리만 가려짐) 확인. 버킷 줄이 없을 때 502 `PHOTO_SAVE_FAILED`가 나고 identity·원장 둘 다 안 남는 것도 확인.
  - 시험 안 함: 노트북 새 AWS 키로 얼굴 비교, 얼굴 422·429·502, `copy-on=false`.

서버2 (internal-server)
- **공통 예외**(`common/exception/`, 서버1과 같은 모양). `member`는 `BusinessException`. `ledger`는 컨트롤러 안 핸들러 그대로.
- **패키지 이름(12-07 main)**: 두 서버 모두 `com.bank.external`·`com.bank.internal` → `external`·`internal`. 커밋 안 한 로컬 파일은 직접 옮겨야 함.
- 로컬 테스트 `OtpStoreTest`·`AuditAspectTest`·`ServerCallerCheckerTest`는 지움(12-07).

회원 앱 (front/member-app, **프론트 코드는 Claude가 쓴다** 12-07)
- **서버1 연결(12-09)**: 가입·로그인·계좌 개설만 실제 API(`joinExample=false`), 홈·이체·소명은 예시 그대로. 기기 UUID(shared_preferences), 가입한 기기면 M1, 아니면 M4. M15 셀카는 보내기 전 ML Kit(`common/face_check.dart`: 얼굴 1명·정면 20도·눈 뜸). 원본 `face_check.dart`가 커밋에 빠져 있어서 12-09에 다시 씀(`5905dfb`) → 다른 PC에 원본이 있으면 커밋하지 말고 지우고 pull.
- **실기기로 처음부터 끝까지 통과(12-09, 집 PC)**: 가입 → 로그인 → 신분증 → 맞아요 → 셀카(얼굴 89.95점) → 개설 201. DB2 회원 `M-20261209-1906`·계좌 `110-379-122035`, DB1 `identity`에 계좌 ID 기록 확인. S3 사진은 확인 못 함(이 PC에 aws 명령 없음).
- **M5 주소 = 카카오 우편번호 검색(12-09, `8f2d568`)**: `common/address_search.dart`(웹뷰 `webview_flutter`) + 상세 주소 칸, 서버로는 한 줄로. 웹은 직접 입력. **휴대폰에서 검색 화면은 아직 안 봄.**
- Flutter는 한글 경로에서 셰이더 도구가 죽음 → `C:\flutter`(연결 폴더), `PUB_CACHE=C:\pub-cache`로 해결. Git Bash 말고 PowerShell에서 켜기.
- **안드로이드 빌드(12-09)**: 프로젝트 경로에 한글이 있으면 Gradle이 멈춤. junction은 Gradle이 원래 경로로 풀어서 안 됨 → `subst R: "...\front\member-app"` 후 `R:\`에서 `flutter run`(재부팅하면 다시 subst). `android/gradle.properties`에 `kotlin.incremental=false`(드라이브가 달라 캐시 깨짐). SDK도 한글 경로라 NDK(ninja)가 깨짐 → `C:\android-sdk` junction + `flutter config --android-sdk C:\android-sdk`(PC마다 한 번). 데스크톱 AVD: Pixel 7 API 37, Front=Webcam0, Rear=None(앱이 앞 카메라로 신분증도 찍음).

## 2. 지금 하던 것

**AWS 배포 (12-11 시작, 내 개인 계정, 서울) — 배포는 12-28(팀 일정). D1-4까지 하고 멈춤, 다시 할 때 D1-5부터**
- 12-28 전에 미리 할 것(며칠 걸릴 수 있음): EC2 vCPU 한도 확인·증가 신청 · 솔라피 허용 IP는 키 주인에게 부탁(탄력적 IP를 먼저 받아 두면 됨) · 도메인 DNS 레코드(퍼지는 데 시간) · 하루 전 리허설 권장. `LedgerClient`(Q12)는 안 바꾸기로 해서 mTLS 넣고 배포(D5 필요).
- 대상: 서버1·2·3 + 직원 웹(서버1 Nginx가 화면 파일) + 고객 앱(release APK). 서버4는 팀이 서버3(`ai-server/market`)에 합치고 지움(INTEGRATION-14).
- 구조(EC2 3대): 퍼블릭 = 서버1 EC2(Nginx HTTPS + Spring + **Redis 직접 설치**, 탄력적 IP = 솔라피 허용 IP, NAT 없이 밖으로 나감) · 프라이빗 = 서버2·서버3 EC2(설치할 때만 NAT 잠깐) · 프라이빗 DB = RDS DB1(pgvector, 임베딩) + RDS DB2. 직원 VPN은 나중(월 $75). ElastiCache는 안 씀(멈출 수 없어 24시간 요금).
- 열 길: 서버2 → 서버1 6379(Redis) · 서버1 → 서버2 8081(mTLS: 자정 사본 동기화·계좌 목록·원장, 아직 HTTP) · 서버1 → 서버3 8000 · 서버3 → 서버1 8080(시황 `SERVER1_API_URL`, 서버3은 인터넷 필요 없음).
- 시작 전 확인: 요금 상태(크레딧·프리 티어) · EC2 vCPU 한도(t3.small 3대 = 6) · 루트 말고 IAM 사용자 + MFA · 솔라피 허용 IP는 키 주인 계정에 등록.
- 도메인: 내 도메인의 하위 주소(예 `fink.내도메인`) A 레코드 → 서버1 IP. 새로 안 삼. HTTPS는 Let's Encrypt.
- 비용: 시연·시험할 때만 켬. 멈춘 RDS는 7일 뒤 저절로 켜짐 → 다시 멈추기. 신분증 S3·IAM은 EC2 역할로(접근 키 안 씀).
- [ ] D1 앱 준비: [x] D1-1 jar 빌드 통과 · [x] D1-2 `bootJar`에서 `application.properties` 빼기(`3a00ab8`, 두 jar에 `.example`만 남은 것 확인) · [x] D1-3 배포용 설정 틀 `deploy/`(서버1·2 `.properties` + `server1·2.env.example`, 비밀값은 `${}`, `deploy/*.env`는 gitignore) · [x] D1-4 시간대는 코드 안 고치고 D3·D4·D6에서 · 직원 웹 빌드 ← 다음
  - `.example`에 없던 것: 서버1 `fink.ledger.client.enabled=true`(없으면 `LedgerClient` 안 만들어져 계좌 목록·이체 안 됨) → 팀에 알리기. DB1은 전체 SQL이 없어 `ddl-auto=update`, DB2는 `validate`.
  - env 파일은 EC2에서 새로 만들기(윈도우 CRLF면 값 끝에 `\r` 붙음).
- [ ] D2 VPC·서브넷(가용 영역 2개)·라우팅·보안그룹 + 요금 알림(Budgets)
- [ ] D3 RDS 2개 + pgvector + 테이블 + **파라미터 그룹 `timezone=Asia/Seoul`**(init2.sql `DEFAULT CURRENT_TIMESTAMP`가 UTC로 안 찍히게)
- [ ] D4 EC2 3대 + Java·Python 설치, 서버1에 Redis(비밀번호, 6379는 서버2 보안그룹에만) + `timedatectl set-timezone Asia/Seoul`
- [ ] D5 배포용 인증서(서버2 사설 주소로 SAN, Redis TLS는 서버1 사설 주소로 · 선택)
  - 12-11 정함: 지금은 mTLS 넣고 배포(가입만 큐, 신분증·개설·계좌 목록·이체·자정 사본은 아직 HTTP). Q9~Q12 다 큐로 바꾸면 → `deploy/*.properties`의 인증서·`internal.url`·`fink.ledger.*`·`server.ssl.*` 줄 삭제, 서버2 8081 닫기, 인증서 삭제
- [ ] D6 서버 올리기 + `systemd`(java에 `-Duser.timezone=Asia/Seoul`)
- [ ] D7 도메인 연결 + Nginx + HTTPS + 직원 웹
- [ ] D8 고객 앱 release APK (`API_URL=https://…`)
- [ ] D9 처음부터 끝까지 시험 + 켜고 끄는 법 정리

**서버1 → 서버2 호출을 Redis 큐로 (12-10 결정, 우리 코드는 12-11에 다 옮김)**
- 방식: 서버1 `LedgerQueue.ask(type, memberId, request, 답DTO.class)` → `LPUSH queue:ledger {id,type,memberId,body,deadline=지금+5초}` → `BLPOP reply:id` 5초(없으면 `LREM` 후 503 `LEDGER_DOWN`, Redis 오류도 503, 답 깨짐 502, 400 이상이면 `QueueAnswerException(status, code)`) · 서버2 `QueueWorker`(`SmartLifecycle`, 일꾼 `queue.worker-count`=4, `BRPOP` 2초) → `type`으로 처리기 표에서 `QueueHandler` 고름(없으면 400 `UNKNOWN_TYPE`, 마감 지난 줄·깨진 줄은 버림) → `BusinessException`은 실패 답 → `reply:id` 30초.
- 새 일 붙이기 = 서버2 그 패키지에 `@Component` 처리기 하나(`QueueJson.read`가 `@Valid` 대신 검사) + 서버1에서 `ask` 한 줄 + 두 서버 `QueueTypes` 글자 같게.
- 두 서버 모두 `commons-pool2` 필수(없으면 BRPOP/BLPOP마다 새 연결 + `TCP_KEEP...` 경고). 서버1 `redis.timeout=10s`·`pool.max-active=32`·`max-wait=2s`, 서버2 `redis.timeout=10s`.
- [x] Q1~Q8 (12-10~11): 서버2 받는 쪽, 서버1 보내는 쪽, **가입(`SignupSendService`)을 큐로** + `AuthErrorCode.PHONE_TAKEN`(남의 번호 409를 "이미 가입"으로 잘못 알리던 버그 고침). 통과: 새 번호 201, 같은 사람 409 `ALREADY_SIGNED_UP`, 남의 번호 409 `PHONE_TAKEN`, 서버2 끔 503 + 줄 0 + 다시 켜도 회원 안 생김, 일꾼 시작·멈춤 로그.
- [ ] **팀 공유**: 초안은 12-11 대화에 있음(제안 형식: 왜·어떻게 도나·처리기/`ask` 예시·정할 것 4개). 노션 🗣️ 팀 회의에 올릴지 정하기. "전에는 RestClient의 mTLS가 막던 것을 이제 Redis 설정이 막아야 함" 한 줄 넣기
- [x] Q3-2 `SamePersonHandler` → Q9 `SamePersonSendService` 큐로 (12-11 코드 확인, 실행 시험 전)
- [x] Q5 `OpenAccountHandler` → Q10 `AccountSendService` 큐로 (12-11 코드 확인, 실행 시험 전)
- [ ] Q10-시험(나중, 컴파일은 통과): 두 서버 켜고 앱으로 신분증 → 맞아요 → 얼굴 → 개설 201, 서버2 끄고 503
- [x] Q11 지우기(12-11, 컴파일 통과): 서버2 `MemberController`·`AccountController`만 (`AccountReadController`는 hyeon9654 님 것, 그대로). 서버1 `InternalClientConfig`는 우리 코드에선 안 쓰지만 hyeon9654 님 테스트 `LocalMtlsTransferServer`가 `@Import` → 지울지 hyeon9654 님과
- Q12 `LedgerClient`(이체·잔액·원장, hyeon9654 님 코드)는 **안 바꿈**(12-11 결정: 우리가 만든 것만 큐로) → mTLS는 계속 필요, 배포 D5 그대로 · 인증서·`client-auth=need`·`internal.url` 지우지 않음
- 팀에 알릴 것: 12-02 "메시지 큐 안 씀" 뒤집음 · 배포 Redis: 프라이빗 서브넷+보안그룹(서버1·2만)·AUTH·TLS 필수, EC2 직접 설치면 `fink-ca`로 Redis mTLS도 가능(ElastiCache는 불가) → 허유현 님 Redis 위치 결정과 같이 · README·CLAUDE.local.md의 mTLS 설명 고치기
- 안 하는 것: 처리 중 목록(BLMOVE), 다시 시도, 계좌 개설 멱등성, 부하 시험, 기다리는 시간 늘리기(사용자가 기다리는 방식이라 5초 유지). RabbitMQ·"접수 후 나중에 알림" 방식은 이체 큐 때·발표 "다음 단계"로
- 커밋 실수: `fa490f0`은 HANDOFF만 바꿨는데 메시지가 `feat(SignupSendService)…` (그대로 둠)

**회원정보 수정·탈퇴 (12-11 planner, 추천대로 결정)**
- 정함: 수정은 PIN 받음 · 연락처는 가입용 문자 인증(`otp:signup:done:`) 재사용 · 이메일 null 허용, 주소 필수 · 바뀐 게 없으면 새 판 없이 200 · 탈퇴 = 모든 계좌 잔액 0 + 동결 없음(진행 중 이체·소명은 팀과) · 재가입은 새 memberNo · 탈퇴 때 DB1 credential·device 지움
- 서버1 `external.member`: `GET·PUT /api/customer/me`, `PUT /me/phone`, `POST /me/leave`(204, `@Audit`). 큐 `FIND_PROFILE`·`CHANGE_INFO`·`CHANGE_PHONE`·`LEAVE_MEMBER`. DB2는 profile 다음 판 줄만 추가
- A1 보기·이메일·주소: [x] A1-1~A1-5 서버2 끝(12-11, `5f85667`~`6fbd004`, 컴파일 통과: `makeNext`·`isSameInfo`, `MEMBER_LEFT`, `ProfileResponse`·`InfoChangeRequest`, `findNowProfile`·`toResponse`·`findProfile`·`changeInfo`, `FindProfileHandler`·`ChangeInfoHandler`) · [ ] **A1-6 ← 다음** 서버1 `QueueTypes` 2줄 + 새 패키지 `external/member/dto`(IntelliJ New → Package `member.dto`)에 `MyInfoResponse`·`InfoChangeRequest(pin,email,address)`·`InternalInfoRequest(email,address, from())` · [ ] A1-7 서버1 `MemberSendService` · [ ] A1-8 서버1 서비스·컨트롤러 + curl
- A2 연락처: [ ] A2-1 `isUsedByOther` 빼기 · [ ] A2-2 서버2 `changePhone`·처리기 · [ ] A2-3 서버1 `PUT /me/phone`
- B 탈퇴: [ ] B-1 `makeLeft` · [ ] B-2 `HAS_MONEY`·`ACCOUNT_FROZEN` · [ ] B-3 잔액·동결 확인 public 메서드(**hyeon9654 님께 부탁**) · [ ] B-4 서버2 `leave`·처리기(이미 탈퇴면 `newlyLeft:false` 200) · [ ] B-5 서버1 `LeaveSaver.deleteLogin` · [ ] B-6 서버1 보내기 · [ ] B-7 서버1 서비스·컨트롤러
- 나중(12-11): PIN 변경 `PUT /api/customer/me/pin`(서버1·DB1만, 큐 없음, 지금 PIN 확인 → 새 PIN BCrypt → `credential.changePin`) · PIN 잊음(문자 인증 → 새 PIN)은 기기 변경과 같이
- 팀에 알릴 것: 탈퇴 회원 계좌로 들어오는 입금 거절(hyeon9654) · 앱 화면은 서버 끝난 뒤 Claude가

**신분증 사본 저장 마무리** (서버1 `idcard`, 코드는 끝남)
- [x] B5 `identity` 테이블을 `external-server/src/main/resources/db/init2.sql`에 넣기 (`fb42409`, 팀 공유는 아직 확인 안 함)
- [x] 작은 정리: `IdCardCopyService` 4줄 import를 `org.springframework.transaction.annotation.Transactional`로 (지금은 jakarta 것, 동작은 함)
- [ ] D 배포 때: 팀 계정에 새 버킷(서울, 비공개, SSE-KMS, 5년)·서버1 EC2 IAM 역할(Rekognition `CompareFaces`, `idcard/*` `PutObject`) · 개설 안 된 사본 정리 `CopyCleanService`(계좌 ID가 비어도 계좌는 있을 수 있음 → 서버2에 확인하고 지우기)
- 정함: 셀카는 저장 안 함(점수만) · 주민번호 뒷 7자리만 가림, 면허번호·일련번호는 안 가림(12-08 → S3 비공개·암호화 필수) · 구글 Vision 그대로 · 앱이 백엔드에 맞춤
- 아직 안 정함(추천): S3 5년은 거래 끝난 날부터 · M12에 생체정보·고유식별정보(면허번호) 동의 추가(Judy)
- README 185·250줄은 "신분증은 서버3 안에서"라고 되어 있음 → abjsky1 님께 확인하고 고치기
- 그 밖의 M11~M18: M12 약관 동의 기록 없음, M16 생년월일·같은 숫자 반복 막기 없음

나중 할 것·팀 공유
- **파일 처리 개선 변화량·트래픽(12-09, 아직 안 정함)**: 무엇을 개선할지, 무엇을 잴지부터 고민. 떠올린 후보(정해진 것 아님): 요청 크기·응답 시간을 전후로 재 보기 · 앱 카메라 화질 · Redis 사진 보관 · S3 직접 올리기
- 신분증 팀 공유: 앱(Judy)은 사진을 jpg로 보내기(아이폰 heic는 구글이 못 읽음), 5MB 이하, 탭 값 `RESIDENT`/`DRIVER`, 다르면 422 "다시 찍어 주세요", 사진 칸은 `image`(앱은 지금 `photo`)이고 contentType 지정, 개설 때 `pin`도 보내기
- 계좌 팀 공유: 계좌번호 `110-NNN-NNNNNN` 무작위 · DB2 `account.password_hash`(서버1이 BCrypt) · D3 개설 직후 잔액 조회 503(ledger 줄 없음) · D5 비밀번호 변경 방식 · DB1 account 생기면 `TransferRepository` 경로 바뀜 → hyeon9654
- 신분증 나중 할 것: 면허 기간 검사(`~` 끝 날짜 < 오늘이면 400 `ID_TIME_OVER`) · 502(구글 실패) 시험 · 앱 연결 때 다른 번호로 가입해 사진→204→201 한 번에 시험
- 계좌 나중 할 것: 멱등성(따닥·재전송, 요청 번호) · DB1 사본 채우기(동기화 기능) · 계좌 조회 `GET /api/customer/accounts`
- 앱 남은 것: 홈 계좌 목록(`GET /api/customer/accounts` 없음 → 개설한 계좌가 홈에 안 보임) · 로그인 응답에 이름 없음
- 보류(12-09): M14 "신분증 정보가 맞나요?"에서 찍힌 값 고치기 → 서버1 `confirm`이 고친 값을 받아야 해서 지금은 다시 찍기로만
- `IdCardParser` 이름 정규식 `[가-힣]{2,4}`인데 주석은 "2~5글자" → 5글자 이름 안 잡힘, 하나로 맞추기
- 토큰 흐름(노션 개념 정리 "JWT 토큰은 원장 서버까지 어떻게 가나"): 서버1→서버2 memberId 자리 통일(본문·주소·헤더) · 배포 때 JWT 서명을 KMS 비대칭 키로(A안) · 서버2도 토큰 검사(B안)는 원장 코드라 hyeon9654 님과
- 회원가입 나중 할 것: 기기 변경 본인 확인(재설치 포함), 약관 동의, D10 탈퇴 회원 재가입(지금은 409), 회원정보 수정(`ProfileEntity` 다음 판 메서드).

## 2-1. 멈춘 것
- **서버1 로그 B5~B7**: 직원 로그인이 없음 → "직원 로그인 서버1에 만들기" planner 먼저. C `member_event`는 허유현 님과 칸 정한 뒤.
- **mTLS M3-다음**: `LedgerController`가 회원 ID도 요구. 12-04 main 취합으로 `JdbcLedgerRequestStore`가 들어옴 → 503이 풀렸는지 확인 필요. `ServerCallerChecker`(새 패키지 `internal.ledger`로 옮김)가 12-07에 쓴 PC에만 있고 커밋 안 됨(노트북에는 없음) → 없으면 원장 요청이 모두 `LEDGER_NOT_READY`, 이체 붙일 때 커밋.
- **이상탐지 거래 맥락(T1~T6)**: `transfer`에 `log_request_id`·`source_ip`·`device_id` 칸. 허유현 님과 합의 후. 자세한 건 12-02 커밋 `86da20f`의 HANDOFF.

## 3. 정한 것

- **회원 코드(12-04 팀)**: `M-YYYYMMDD-NNNN` (가입 날짜 + 숫자 4자리 무작위, 예 `M-20261010-1234`).
- **DB 이름**: DB1 = 서비스(서버1), DB2 = 원장(서버2). 로컬은 PostgreSQL `external-server`·`internal-server`, 둘 다 `ddl-auto=update`(엔티티가 테이블을 만듦).
- **로그는 서버1에만** (DB1). 서버2는 콘솔 로그만. **인증번호**: Redis, 6자리, BCrypt, 3분, 재발송 30초, 5번 틀리면 끝. 가입한 번호 409는 가입 단계에서(서버2).
- 번호 형식 `01[016789]\d{7,8}`. **에러 코드 enum**: `implements ErrorCode`, `status`·`message`. 두 서버 모두 `BusinessException` + `GlobalExceptionHandler`.
- **주소**: `/api/customer/**`, `/api/staff/**`. **JWT**: Nimbus, sub(id)와 role만. **ddl-auto=update는 컬럼·테이블을 안 지운다**: 엔티티를 바꾸면 직접 DROP.

## 4. 남은 결정 (팀과)

- 회원가입: **12-03 시트 고친 것 알리기**(DB1 credential login_id·pw_hash 삭제, member_id FK 표시 빼기, DB2 member.password_hash 삭제) · **init.sql(hsyonii)**: member.password_hash 삭제, 회원 코드 CHECK `^M-[0-9]{8}-[0-9]{4}$`·시드, profile.email NOT NULL 빼기 · **D5** 전화번호 숫자만(시드는 하이픈)
- 서버2 예외 통일: `member`는 공통 처리기로 옮김(12-04). `ledger`도 옮길지 hyeon9654 님과.
- `fink-front` Gitlink가 `d8ae423`으로 다시 들어옴(main에도 있음) → 팀에 알리고 지우기
- `origin/main`에 `HANDOFF.local.md`가 들어가 있음 → 지울지 정하기 · 인증서 스크립트 공지(`scripts/make-dev-certs.ps1`, 서버1·2 모두 인증서 없으면 안 켜짐)
- `LedgerEntry` 칸(channel, occurred_at)과 init.sql ledger 칸이 다름
- **서버 시간대 한국으로 통일**: 지금 `now()`·`@CreatedDate`는 JVM 기본 시간대를 따르고 설정이 없음 → EC2(UTC)면 9시간 밀림. 서버1·2 main에서 지정 vs EC2 `-Duser.timezone=Asia/Seoul`. 코드는 시간대 없이 `now()`로 통일(`MemberNoMaker` 포함)
- 허유현 님(FDS): `member_event` 칸 · audit action 이름·보관 기간 · 배포 Redis 위치, ALB · 로그 보기(Grafana/CloudWatch)

## 5. 다음 순서

-1. **회원정보 수정 A1-6부터** (서버1) → A2 연락처 → B 탈퇴(B-3은 hyeon9654 님께 먼저 부탁) · Redis 큐 팀 공유 · 큐 전환 앱 시험
0. 휴대폰에서 M5 카카오 주소 검색 확인 (앱 데이터 삭제하면 회원가입부터 나옴, 대신 기기 UUID도 지워짐)
1. 직원 로그인 서버1에 만들기 (planner) → 멈춘 "서버1 로그 B5~B7"
2. 계좌 조회 `GET /api/customer/accounts` 또는 원장→DB1 사본 동기화 (planner, D3 결정 필요)
3. refresh 토큰은 안 씀(12-11: 15분 지나면 간편비밀번호 다시, 앱 401 처리 있음, 팀원과 확인) · 앱 백그라운드 N분 뒤 다시 잠그기(정할 것) · `GlobalExceptionHandler`에 405·415 추가 (지금은 500, 415 = 파일 주소에 JSON 보냄 `HttpMediaTypeNotSupportedException`)
5. (선택) 서버1 `InternalErrorCode`의 `LEDGER_DOWN`·`LEDGER_BAD_ANSWER` → `INTERNAL_*`로 이름 바꾸기

## 6. 로컬 환경

- PostgreSQL 17, DB `external-server`(서버1)·`internal-server`(서버2, 12-05부터 H2 대신, `ddl-auto=update`). `db2`는 옛 백업. psql `C:\Program Files\PostgreSQL\17\bin\psql.exe`. IntelliJ Database: User `postgres`.
- `application.properties`는 `.gitignore` 대상(항목은 `.example`). 두 서버 모두 mTLS 줄 필요(`C:\fink-certs`). 솔라피 허용 IP는 장소 따라 바뀜(502면 콘솔 IP 추가).
- **구글 Vision 키**: 서버1 `google.vision.api-key` (콘솔 board-vision → 사용자 인증 정보 → `vision-server`). 결제 계정 연결 확인 필요.
- **S3 개발용 버킷**: `fink-idcard-dev-4m8t`(내 계정, 서울, SSE-KMS). `fink-face-local` 키로 `idcard/*` 올리기만 됨(보기·지우기는 콘솔). 시험 그림만 올리기.
- **Redis**: 이 PC(12-10) = 바탕화면 `Redis-8.12.1-Windows-x64-msys2`(redis-windows, 6379). redis-cli는 PowerShell에서 `& "$env:USERPROFILE\Desktop\Redis-8.12.1-Windows-x64-msys2\redis-cli.exe"`(기본 WSL은 `docker-desktop`이라 거기엔 redis-cli 없음, Ubuntu는 꺼져 있음). 가입 시험은 `otp:signup:done:번호`를 `SET ... EX 600`으로 넣고 `POST /api/auth/customer/signup`(번호는 따옴표로) · 노트북 = redis-windows(**`start.bat`으로 켜기**: System32에서 켜면 저장 실패 → MISCONF로 쓰기 전부 거절. redis-cli는 그 폴더 안) · 데스크톱 = WSL Ubuntu(창 켜 두기, `redis-cli ping`) · DB `bank_external`을 쓰는 PC = 바탕화면 `Redis` 폴더의 redis-windows(12-08 확인).
- **로컬 테스트 고객**(노트북, 12-05 실제 가입): member_id 1 / 기기 `test-device-1` / PIN `246810` / 계좌 7개 / 이름·생년월일은 가짜(1995-01-01)인데 **내 실제 번호가 묶여 있음** → 이 번호로 실제 이름 재가입 불가. 잠기면 `UPDATE credential SET failed_count=0, locked=NULL WHERE member_id=1`.
- **집 PC(12-09)**: 경로에 한글 없음 → `subst R:`·`C:\android-sdk` 필요 없음. Flutter `C:\Users\seoka\flutter`, adb `%LOCALAPPDATA%\Android\Sdk\platform-tools`. 예전 회원 1(계좌 7개)은 12-09에 DB1·DB2에서 지우고, 앱으로 실제 정보 회원 2 새로 가입. 앱은 debug APK로 설치: `flutter build apk --debug --dart-define=API_URL=http://localhost:8080` → `adb install -r build\app\outputs\flutter-apk\app-debug.apk`. **`adb reverse tcp:8080 tcp:8080`은 자주 풀림** → "서버 연결 안 됨"이면 다시 걸기. release APK는 http 막혀서 안 됨.
- **시험용 회원**(DB `bank_external`·`bank_internal`을 쓰는 PC, 12-07): member_id 2 / 회원 코드 M-20261207-3786 / 기기 `desktop-device-1` / PIN은 위와 같음 / 번호(01000000001) 가짜. 12-09에 DB2 이름·생년월일을 실제 값으로 UPDATE → 실제 면허증 confirm 204. 계좌 `110-342-872229`(비번 1234). 서버1 `application.properties`에 `idcard.bucket=fink-idcard-dev-4m8t` 필요.
- 시험할 때 토큰은 PowerShell에서 `$TOKEN = (Invoke-RestMethod ... ).accessToken`으로 담기 (cmd에 긴 토큰을 붙여넣으면 malformed 401).
- **curl**: 윈도우 curl은 mTLS PEM을 못 씀(→ `openssl s_client`), 한글 본문은 `--data-binary @파일`(UTF-8)로 보내야 깨지지 않음.

다른 PC에서 처음 할 것
1. `git pull` → `scripts/make-dev-certs.ps1` 실행 → 두 서버 `application.properties`에 mTLS 줄 + 시간 제한 2줄 + 서버1 구글 키 + **Redis 큐 줄**(서버2: `spring.data.redis.*` 4줄·`queue.worker-count`, 서버1: `redis.timeout`·`lettuce.pool.*` 2줄, `.example` 보고 옮기기) → Gradle 새로고침(`commons-pool2`)
2. PostgreSQL에 DB `"external-server"`·`"internal-server"` 만들기, 서버2 `application.properties`를 PostgreSQL로 (Claude에게 부탁). 테스트 고객은 회원가입으로 새로 만들기
3. AWS 키(얼굴 비교): IAM 사용자 `fink-face-local`에서 **그 PC용 액세스 키를 새로 만들어** `내 사용자 폴더/.aws/credentials`에 `[default]`로 저장 (키는 옮기지 않음, 사용자당 2개까지)
4. Redis 켜기 → 서버1 실행
