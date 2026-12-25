# 세션 인수인계

마지막 갱신: 2026-12-25 · 브랜치 `주석암` · 이 파일은 `주석암`에 커밋한다 (main 머지 때는 뺀다)

다음 세션의 Claude는 이 파일과 `CLAUDE.local.md`를 먼저 읽고, "지금 하던 것"의 첫 `[ ]`부터 이어서 알려 준다. 도우미의 틀린 답은 **지침만 바꿔서 고치려고 하지 않는다**(코드로 먼저, 아래 ②의 "정함").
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

- 지금은 **소명 업무 에이전트**(아래 AX ②, T1 끝, T2 거의 끝). A2 연락처 바꾸기는 그 뒤 (아래 "회원정보 수정·탈퇴" 묶음)

**이상거래 보고서 작성 AX (12-22 정함)** — FDS(팀원)가 사건을 잡은 뒤, 챗봇 하나에서 Gemini가 툴을 골라 안내·조사·초안을 하고 사람이 확인·결정
- [x] 1번 단계마다 할 일 알려 주기(12-22): 따로 안 만듦. "상신 단계에서는 뭐 해?"처럼 지금 도우미에 물으면 됨. 빠졌던 가이드북 조항만 채움. 단계를 자동으로 붙이는 계획(C2~C12)은 취소
  - `guide_book.txt` 제37조 ② 고치기·제40조 추가(12-22, 40개 조항·121조각, 12-23에 제36조 ④ 위험 등급 정하는 방법 추가, DB `external-server`에 저장함). 다른 PC·RDS도 다시 저장: `ai-server`에서 `.venv\Scripts\python.exe -c "from rule.save import save_doc; print(save_doc('guide_book.txt'))"` = 121 (`python -m rule.save`는 법령만 넣음). 홀딩해제·오탐종결은 바꾸는 코드가 없어 이름 뜻으로 씀 → 소명 담당께 확인
- [x] 2번 거래 조사("이 거래 평소랑 달라?", 12-22 planner): 툴 `check_case`. 서버1이 같은 계좌·같은 종류·완료된 지난 거래와 비교한 숫자를 SQL로 세고 Gemini는 말로 설명만
- [x] **① 도우미 채점(12-23 저녁, `read_reason` 넣기 전)**: `python -m rule.eval_agent all` = 46/58(못 잰 것 2). 가장 급한 문제는 "왜 고위험이야?"에 이유를 지어냄(3번 중 3번) → T1 지침 고칠 때 같이. 자세한 것은 `docs/agent-eval.md`. 5분쯤 걸림. 무료 키 하루 500번(한국 시간 오후 5시에 다시 참), 시연하는 날에는 채점하지 않기
- [ ] **② 소명 업무 에이전트 (12-23 직원 업무를 직접 해 보고 다시 정함)**: Gemini가 툴을 스스로 골라 씀. 지금 `agent.py` 그래프(agent ↔ tools)에 **새 툴 4개**만 더함. 있는 것은 `search_rule`·`search_guide`·`check_case`
  - 왜 이 4개: 사건 화면에는 이번 거래 한 건만 보이고 "거래내역 조회" 메뉴는 예시 값이라 거래를 한 건씩 볼 곳이 없음 · 소명과 거래를 맞춰 볼 수 없음 · 내 업무 목록에 기한·금액·위험이 없음
  - **T1 `read_reason`** (소명 읽기)
    - [x] `rule/CaseReasonService`(12-23, 연습 사건과 샘플 300건으로 확인, 가려서 `CaseReason`에 담기, 2,000자까지) · [x] `RuleJob`에 `caseReason`(null은 "사건 화면 아님"만) · [x] `RuleAskService`에서 부르기(내 사건 확인은 `findFacts`가 먼저) · [x] `RuleAskServiceTest` 고치기(Claude가 씀, 6개 통과) · [x] `rule` 일감 10분 만료(`setTimeOver`) · [x] ① 채점 · [x] 서버3 툴과 소명 넘기기 · [x] 툴 목록에 넣고 지침 고치기 · [x] 다시 채점(12-23 밤, 45개 질문 60/69. 두 번 모두 물은 질문만 보면 79 → 85%. 그 뒤 "이거 사기 맞지?"도 고침 3/3, 고친 뒤 전체는 다시 안 잼) · [ ] 직원 웹에서 연습 사건으로 물어보기(직접 함, 일꾼 새로 켜기)
    - 남은 문제: "사기 당한 고객이 비밀번호도 바꾸고 싶대"(툴 2개는 맞게 고르는데 답에서 사기 신고를 빠뜨림) · "홀딩 해제인데 왜 저위험이야?"(제36조를 안 찾음) · "이 거래 평소랑 다르면 다음에 뭐 해야 해?"(가끔 가이드북을 안 찾고 할 일을 지어냄)
    - 정함(12-23, 12-24 다시 강조): **틀린 답을 지침만 바꿔서 고치려고 하지 않기.** 그 질문만 맞고 다른 표현이나 다른 답이 틀어짐. `CASE_RULE`·`REASON_RULE`·툴 설명에 "~하면 ~해라"를 더하는 것도 똑같이 지침임. 고칠 때는 ① **코드로 먼저**(자료를 코드가 같이 가져오기, 답 뒤에 붙이기, 다시 묻기) ② 코드로 안 되는 이유가 있을 때만 문장을 고치고, 사용자에게 먼저 말하기 ③ 규칙에 없는 **다른 표현**으로도 채점하기(틀린 질문의 말을 규칙에 그대로 옮기지 않기)
  - **T2 거래 찾기** (툴 하나를 둘로 나눔: `find_sent` 같은 받는 계좌로 보낸 기록, `find_day` 직전 24시간 입출금)
    - [x] 서버1 `CaseTradeService`(6개월 5건 / 24시간 10건, 계좌번호·메모는 안 꺼냄, 샘플 사건 7개로 확인) · [x] 일감 `caseTrades` · [x] 서버3 툴 2개, 소명을 읽고 이어 부르기 6/6(`REASON_RULE`은 `read_reason`이 돌려주는 글 뒤에) · [x] 찾은 목록은 코드가 답 뒤에 붙이기 · [x] 답이 빈 글이면 한 번 더 묻기 · [x] 사건 값(숫자·소명·거래)을 딕셔너리 하나로 묶기(값이 늘 때마다 함수를 다 고치지 않게) · [ ] 전체 채점(57개 97번, '다른 표현'이 틀리면 부탁하는 규칙 대신 코드가 자료를 같이 가져오게 바꾸기) · [ ] 직원 웹에서 확인
  - **대화 기록 (12-24 정함: DB1에 저장, 수업 `python_study/day25_RAG/Service.py` 6번 코드 위주)**
    - [x] M1 직원 웹 말풍선(`RuleHelper.jsx`·`staff.css`, 사건마다 방 따로, Enter 보내기, [새 대화]. 가짜 응답 서버로 확인, 진짜 서버로는 아직) · [ ] M2 T2 전체 채점(기억 없는 `agent_graph`로. 무료 한도가 오후 5시쯤 찬 뒤) · [x] M3 `rule/chat.py`: `PostgresSaver`+`memory.setup()`, DB1 `chat` 스키마에 표 4개(`deploy/rule-account.sql`에 권한. 다른 PC·RDS는 이 파일을 관리자로 다시 실행하고 `pip install -r rule/requirements.txt`. 팀 시트에 표 4개 알리기는 아직) · [x] M4 `chat_agent_graph`, `get_recent`(앞 질문 2개와 답만, 툴 자료는 뺌), 이번 질문의 툴만 답에 붙이기, `rag_pointer`(세 버튼 모두 화면에 보인 답과 `laws`까지 저장). 가짜 Gemini로만 시험함 · [x] M5 `history_pointer`·`delete_pointer`(12-25, 가짜 Gemini로 확인, DB1로도 됨. [자동] 답이 실패하면 답 없는 질문이 기록에 남음) · M6 서버1: [x] M6-1 `makeRoom`(12-25) · [x] M6-2a `RuleJob`에 `room` 넣어 보내기(12-25, `RuleAskServiceTest` 6개 통과) · [x] M6-2b 질문 속 긴 번호 `TextHider`로 가리기(12-25, `RuleAskServiceTest` 6개와 임시 확인 4개 통과) · [x] M6-2c 서버3이 `rag_pointer`로 답하기(12-25, `test_rule_worker` 5개 통과, 가짜 Gemini로 DB1 저장·다시 읽기·지우기 확인) · M6-3 대화 조회·삭제 주소: [x] a 서버3 `do_job`(`work`가 READ·DELETE면 불러오기·지우기, 12-25, `test_rule_worker` 8개 통과) · [x] b-1 보낼 DTO `TalkWork`·`TalkJob`(12-25) · [x] b-2 받을 DTO `Talk`·`TalkList`(12-25) · [x] c-1 `waitAnswer`·`deleteJob`이 다른 일감도 받게 하기(12-25) · [x] c-2 넣기·기다리기·지우기를 `sendJob`으로 묶기(12-25, `RuleAskServiceTest` 6개 통과) · [x] d-1 `CaseCheckService.isMine`(12-25)(담당이 바뀐 사건의 옛 대화는 안 보여 줌, 추천대로 잡아 둠) · [x] d-2 서비스 `readTalks`·`deleteTalks`(12-25, 임시 확인 4개 통과) · [x] e-1 불러오기 주소 `GET /api/staff/rules/talks`(12-25) · [x] e-2 지우기 주소 `DELETE`(12-25, 서버1 테스트 실패 0) · [x] f 웹이 세 버튼 모두 사건 번호를 보냄(12-25) · [x] M7 웹에서 불러오기·[새 대화]로 삭제, 안내 글 고치기(12-25, 가짜 응답 서버로 화면 확인) · [ ] M7-2 서버1·서버3·진짜 Gemini를 모두 켜고 확인(사건 표가 있는 DB가 필요. 이 PC `fink_service`는 12-23에 바뀐 `init2.sql` 전의 옛 버전이라 빈 DB에 새로 넣기) · [ ] M8 이어지는 질문 채점
    - 수업 코드에서 바꿀 곳: `thread_id`는 서버1이 직원 번호+사건 번호로 만듦(웹이 보내면 남의 대화를 볼 수 있음) · 쓴 툴은 마지막 질문 뒤 메시지에서만 모으기(앞 질문의 거래 비교가 또 붙지 않게) · Gemini에는 최근 질문 3개만 · [법률]·[은행 업무] 답과 코드가 붙인 목록도 기록에 남기기 · 질문 속 긴 번호는 `TextHider`로 가리기 · 남은 결정: 언제 지울지
  - **모아서 한 번에 할 테스트 (12-25 정함: 기능마다 따로 켜지 않고 한 번에)**
    - 준비: [x] 이 PC `fink_service2`에 `init2.sql` 넣기(빈 DB는 만듦. `fink_ledger_app` 비밀번호가 안 맞아 `SET`에 `postgres` 계정으로) · [x] 서버1을 `fink_service2`로 켜기, 서버3 일꾼·직원 웹 켜기(12-25)
    - [x] M7-2 대화 이어 묻기·새로고침·[새 대화](12-25) · [x] T1·T2·T4를 직원 웹에서(12-25) · 남은 문제(12-25 넘어가기로 함): 소명에 없는 말을 고객이 적었다고 답함(3번 중 1번). 툴 설명의 예시만 뺐고, 줄었는지는 아직 안 잼 · [x] M2·M8 전체 채점(12-25, 91/112. 약한 곳은 다른 표현 7/18) · [ ] `pytest`·`fakeredis` 설치하고 `test_fds_detection`·`test_job_worker`
  - **돌려 말한 질문 돕기** (12-25 만듦): Gemini가 툴을 안 골랐을 때만, 예시 질문과 임베딩으로 비교해 소명 확인·위험 등급이면 코드가 툴을 골라 줌. 시험 결과는 `docs/agent-eval.md`
    - [x] 툴 7개 돌려 말한 질문 재기(12-25, 54/56) · [x] `pick.py` · [x] `agent_node`에서 쓰기 · [x] 새 질문으로 다시 채점(12-25, 소명 확인 6→8/12, 위험 등급 6→12/12) · [x] 인사 예시 4개 더 넣기("고생했어"에 끼어들던 것) · [x] 지침 2번의 "조항"을 "조항이나 기록"으로 넓히기(12-25) · [x] 전체 채점 다시(12-25, 모두 새 말로 97/112) · [ ] `pick.py`에 거래 비교·소명 읽기도 넣을지 정하기(툴을 안 쓴 3개)(자료를 찾고도 "찾지 못했습니다"라고 답하는 것, 원인은 12-25에 찾음)
  - **T3 `request_reason`** (소명 요청, 실행)
    - [ ] `RuleAskResponse`에 `action` · [ ] 서버3 툴 · [ ] 웹 확인 창(Claude가 씀). 직원이 [실행]을 눌러야 이미 있는 `POST /api/staff/reviews/{no}/request`를 부름. 이유: 소명 글에 "요청 보내라"가 있어도 저절로 실행되지 않게
  - **T4 `find_cases`** (급한 내 사건 찾기, 지금 하는 것)
    - 12-25 정함: T3보다 먼저 만들고, 켜서 하는 테스트는 그 뒤에. 보여 줄 것은 5건
    - 순서: ① 내가 처리할 사건(`소명도착`, 기한 없는 `탐지`, 보고서가 반려된 `동결유지`), 고위험·오래된 것부터 ② 고객 소명을 기다리는 사건, 기한이 가까운 것부터. `동결`은 이번에 뺌
    - 사건 번호는 Gemini에 안 보냄: 툴 글에는 빼고 목록은 코드가 답 뒤에 붙임. 저장된 앞 답을 다시 보낼 때도 목록을 잘라야 함
    - [x] T4-1 `MyCase` · [x] T4-2 `MyCaseService`(SQL은 `fink_service2`에서 직원 5명 모두 맞음. 반려·기한 남은 사건은 샘플에 없어 못 봄) · [x] T4-3 `ask`에서 찾아 `RuleJob`에 넣기(`RuleAskServiceTest` 8개 통과) · [x] T4-4 서버3 일꾼과 `AskState` · [x] T4-5 `find_cases` 툴(가짜 Gemini로 확인) · [x] T4-6 `get_recent`에서 목록 자르고 답 뒤에 붙이기(가짜 Gemini로 6/6) · [x] T4-7 웹 안내 글(빌드 통과)
  - 마무리: [ ] 법령·가이드북 툴을 둘 다 쓰면 답을 따로 받아 코드가 이어 붙이기(`find_answer` 다시 쓰기, 아직 시험 안 함) · [ ] 지침 줄이고 다시 채점 · [x] (12-25, 이 PC DB에 다시 넣음. 배포 DB에도 `save_doc` 해야 함) 가이드북 제37조 ②를 새 단계에 맞게 고치기(기한초과·검토중·반려 단계를 새로 안 씀, 기한이 지나면 `탐지`에서 바로 `동결`) → `save_doc` 다시 · [ ] `recursion_limit` 늘리기 · [x] `test_rule_worker` 고치기(4개 통과) · [ ] 가이드북 제41조 판정 기준 · [ ] 툴을 맞게 고르는지 채점하고 `docs/agent-eval.md`에 기록
  - 이번에 뺌: 서류 비교 읽기·다시 요청(`findPapers`, Redis에 분석 결과가 0개라 시험 못 함. 소연 님께 돌리는 법을 들은 뒤) · 툴로 안 만드는 것: 상신·결재·동결·해제
  - 날짜: 12-23~24 T1과 ① 채점 · 12-25 T2 · T4를 먼저 하고 한 번에 테스트, T3를 할지는 그 뒤에 정함 · 12-27 마무리
  - 연습 사건(이 PC): `MK-20261223-0558C`(회원 3009, 60만 원, 소명도착). 소명은 "처음 한 번만 보냄", 낸 확인증은 150만 원·12-12라 거래와 다름
  - 먼저 만든 부품(12-23): [x] `RuleAskServiceTest` 고치기 · [x] `TextHider`(숫자 10개 이상 가림, 띄어 쓴 번호·10자리 안 되는 번호·이름은 못 가림) · [x] `CaseReason` · [x] `PaperCheck`·`CasePapers`(`state` DONE·WAIT·FAIL·NONE) · [x] `ExplanationReader.findLast`
  - 시험 사건: `init2.sql`에는 보고서 칸이 열리는 사건이 없음(소명이 있는 사건은 모두 끝났거나 상신, 읽기 툴 시험은 이걸로 됨). C 시험은 `탐지`·`기한초과`인 내 사건. 서류까지 보려면 서버1을 `local` 프로필로 켜고 `POST /api/staff/incidents/mock-detections` `{requestNo, riskLevel:"고위험"}` → 그 회원이 앱에서 소명 내기 → 담당하기. 올린 파일은 Google Vision으로 나갈 수 있으니 시험용만
  - 조심: 소연 님(hsyonii) Java 파일은 안 고침 · Gemini 무료 키라 샘플 사건만 · 값은 `InjectedState`로 넣기(Gemini가 지어내지 못하게)
- [ ] **③ 보고서 초안 쓰기 (따로, 시간이 남으면)**: "판정 근거 및 조치 사유" 칸 초안. LangGraph 쓰기 → 검사 → 한 번 다시 쓰기 → 마무리. ②의 T1·T2 부품을 같이 씀. 판정·조치는 사람이. 시작할 때 planner로 다시 정리
- 구조: `agent.py`의 [자동] 그래프는 그대로, 툴만 더함. 사건 번호를 웹에서 서버1로 넘기는 일은 2번에서 필요한 만큼만. 2·3번의 사건 내용은 서버1이 권한을 확인하고 일감에 넣고, 툴은 거기서 꺼냄(서버3은 사건 표를 못 봄). Gemini는 툴을 불렀을 때만 받음
- 지킬 것: 상신·결재·동결은 툴로 안 만듦(사람이 누름) · 툴을 더할 때마다 질문 10개쯤으로 맞게 고르는지 시험 · "전에 보낸 적 없음"은 DB1에 남은 기록 안에서라고 적기 · 조사 결과를 "모델이 잡은 이유"라고 말하지 않기(FDS는 점수·저위험/고위험만 주고 이유는 안 줌)
- 남은 결정: 2·3번은 사건 내용이 Gemini로 나감 → 추천은 개발 때 샘플 사건만 무료 키, 배포는 유료 키 · FDS 담당에게 묻기: 점수를 많이 올린 항목 3개도 줄 수 있는지

**AX 2번: 거래 조사 (끝, 참고용)** — 웹 `{question, kind, caseNo}` → 서버1이 권한 확인·숫자 세기 → 일감 `{question, kind, caseFacts}` → 툴이 꺼내 씀. 답 모양 `{answer, laws}`는 그대로
- 시험용 DB(집 PC, 12-22 만듦): `fink_ledger`(init.sql)·`fink_service`(init2.sql, 11분 걸림). 사건 21,900건, `TEST-001` 담당 = 홀딩해제 1,490·동결해제 410·동결유지 179·상신 27(소명도착은 없음 → 3번 때 만들기). 팀장은 `TEST-011`. 서버1은 켤 때 DB 주소만 `fink_service`로 바꾸고 `ddl-auto=none`
- 시험용 DB(`bank_external`을 쓰는 PC, 12-23): 원래 쓰던 `bank_internal`에 init.sql, `bank_external`에 init2.sql을 넣음(사건 21,900·소명 26,263·직원 14). DB 주소를 안 바꿔도 됨. 예전 자료 백업은 `C:/fink-backup/*_20261223.dump`. 채울 때 배운 것: psql은 `\connect` 뒤에 `\encoding UTF8`을 다시, `\pset pager off`, `init.sql`의 `REVOKE ... ON DATABASE fink_ledger`는 DB 이름을 바꿔야 함, `fink_ledger_app`에 원장 DB `CONNECT` 필요. `rule_chunk`는 244줄이라 가이드북이 옛 버전일 수 있음 → 제41조를 넣을 때 `save_doc` 다시
- 비교할 것: 이번 거래(종류·금액·시각) · 지난 거래 수와 가장 오래된 날 · 평균·최대 금액 · 같은 시간대(6시간씩) 수 · 같은 받는 계좌로 보낸 횟수 · 전에 탐지된 사건 수. 동결 기록은 DB1에 새로 안 쌓여서 뺌(추천)
- 조심: 권한 확인은 `ask`의 `try` 밖에(404가 502로 바뀜) · 넣기와 지우기에 같은 `RuleJob` · 툴은 `InjectedState`로 받음(Gemini에 안 보임, 12-22 시험함), 사건이 없어도 `case_facts`에 `None` 넣기 · 남의 사건·미배정은 404 · `@Audit`는 `CaseCheckService.findFacts`에(같은 클래스 안에서 부르면 안 걸림)
- 정함(12-22): `check_case`는 서버1이 미리 센 숫자를 쓰는 **지금 방식 그대로**. 툴 안에서 SQL을 돌리는 방식은 안 함(서버3이 고객 거래를 직접 안 봄, `infra/README.md`와도 맞음) · K7부터는 바꿀 내용을 먼저 보여 주고 확인받은 뒤에 고침 · 나중에 툴이 많아지면(대여섯 개) 툴이 서버1 API를 불러 값을 가져오는 방식으로 바꿈: 서버1에 API와 서버3 전용 인증 추가, `RuleJob`은 값 대신 사건·직원 번호, `check_case`에서 호출. SQL·내 사건 확인·`make_case_text`·웹은 그대로
- **2번 거래 조사 끝(12-22):** 이 PC에서 웹→서버1→DB→서버3→Gemini 끝까지 확인(사건 질문 4.6초, 규정 질문도 사건 화면에서 정상). 24시간 받은 돈이 원장과 맞는지는 따로 대조 안 함.
- 직원 웹(12-23): 이름 "업무 도우미", "사용 방법"에 예시 6개와 답할 수 없는 것, 유사도 점수는 화면에서 뺌. 사건 번호는 근거 조항이 없는 답에만 나옴. 위험 등급 안내는 서버3이 답 뒤에 붙임. 바뀐 "사용 방법" 화면은 아직 눈으로 못 봄
- 남은 것(급하지 않음): 사건 화면에서는 규정만 물어도 서버1이 숫자를 세어 감사로그에 "사건 조사"로 남고, 못 보는 사건이면 404
- 이 PC에서 켜기: Redis → 서버1(`bootRun --args`로 DB 주소 `fink_service`, `ddl-auto=none`, `demo.employee-no=TEST-001`) → `ai-server`에서 `python -m rule.rule_worker` → 직원 웹. 12-23에 모두 껐음

**업무 규정 도우미 (12-20 planner)** — 직원이 물으면 공개 법령 조항을 벡터로 찾아 근거와 함께 답함. `python_study/day25_RAG` 모양(함수, 번호 주석, `ingest_doc`·`search_chunks`·`agent_node`·`workFlow`)을 따름
- 정함: 시황 도우미와 따로 만듦. 시황 코드는 불러다 쓰기만 하고 안 고침 · 공개 법령만(Gemini 무료 등급이라 사건·고객 정보는 안 보냄) · pgvector는 DB1에(0.8.6, RDS PG 17.12와 같은 버전, 이 PC `external-server` DB에 켬 12-20. 팀원 PC에는 없으니 `init2.sql`에 안 넣고 JPA 엔티티도 안 만듦 → `JdbcTemplate`)
- 추천대로 잡아 둠(바꿔도 됨): 일꾼은 `rule_worker.py`로 따로 켬 · 대화 기억 없음(12-24에 바꿈 → AX ② "대화 기록") · 법 2개(통신사기피해환급법·전자금융거래법)로 끝까지 만든 뒤 감독규정 추가 · 배포에 넣을지는 12-26에 정함
- 구조(12-20 바꿈): 저장·검색은 파이썬이 DB1 `rule_chunk`에 바로(day25 방식, `psycopg2`). AI 서버용 계정 `fink_ai_app`은 이 표만 조회·추가·삭제. 질문은 직원 웹 → 서버1 `POST /api/staff/rules/ask` `{question}` → 작업 큐 종류 `rule` → 서버3 → `{answer, laws:[{lawName, articleNo, title, text, lawDate, score}]}`
- **팀에 묻기**: `infra/README.md`는 서버3이 DB 비밀번호를 안 받는다고 함 → `rule_chunk`만 되는 계정으로 직접 연결해도 되는지. 배포 때 보안그룹에서 서버3 → DB1 열기. 안 된다고 하면 저장·검색만 서버1로
- 정함(12-20): Gemini도 파이썬에서 바로 부름(day25 방식). 키는 `ai-server/.env`에만. 시황 `chat` 요청은 안 씀. 배포 때 AI 서버가 인터넷에 나갈 수 있어야 함(`explanation/ocr.py`의 Google Vision도 같음)
- 표 `rule_chunk`: chunk_id, law_name, article_no, title, part_no, content(검색용 조각), full_text(조항 전체), law_date, embedding vector(384), created_at · UNIQUE(law_name, article_no, part_no) · 다시 넣을 때는 한 거래에서 그 법만 지우고 새로
- 임베딩 모델(12-20): `exp-models/dragonkue-KoEn-E5-Tiny`(384칸, 512토큰, 150MB, Apache 2.0). 우리 법령에 질문 20개로 비교해 3등 안 20/20(ko-sroberta 18/20) → 시황 `embedder`는 안 씀. 질문 앞 `query: `, 조각 앞 `passage: `, 평균 풀링을 직접. 유사도는 업무 질문 0.43 이상·엉뚱한 질문 0.24 이하
- 조심: `tokenizers`는 0.23.3으로 고정(1.0.0은 `encode`가 없어 시황 `embedder.py`도 오류 → abjsky1 님께 알리기) · 기다리기 50초(Nginx 60초) · 법령 폴더 이름 `data` 금지(gitignore) · 부칙은 버림 · `laws`는 LLM 글이 아니라 도구가 찾은 목록으로
- 모델 파일 2개(`model.onnx`·`tokenizer.json`)는 `ai-server/rule/model/`에, git에 안 올림(PC마다 허깅페이스에서 받기) · 배포하면 `ai.jobs.redis.url`(`deploy/`에 없음)·`CREATE EXTENSION vector`
- [x] S1 법령 글 `rule/law/refund_law.txt`(32개 조항, 시행 2026-10-02, 부칙 뺌. 전자금융거래법은 S9 뒤에 추가) · [x] S2 `split_doc`(조항 → ①②③ → 250자, 앞에 조항 이름, 조각 128개·최대 174토큰) · [x] S3 `rule/embedding.py` `get_embedding`(숫자 384개 나옴)
- [x] S4 표 `db/rule_chunk.sql`(집 PC `external-server`에 만듦. 예전 DB `db2`에도 빈 표가 있음 → SQL 실행 전에 `SELECT current_database()` 확인) · [x] S5 DB 계정 `fink_ai_app`(권한은 `rule_chunk.sql` 아래쪽. 배포 RDS에서는 `CREATE ROLE`을 손으로 먼저 → 이 SQL, 비밀번호는 파일에 안 적음) · [x] S6 `rule/db.py` `get_conn` · `rule/save.py` `save_doc`(집 PC DB에 128줄 들어감, 실행 `python -m rule.save` 20초) · S7~S10은 없어짐
- [x] S11 `rule/search.py` `search_chunks`(가까운 3줄, `MIN_SCORE` 0.35, `law_name·no·title·full_text·score` 딕셔너리). 22개 시험(12-20): 법 질문 1등 0.45~0.64, 단어만 0.39~0.54, 엉뚱 0.16~0.38("비밀번호 바꾸는 법" 0.38) → 기준만으로 다 못 거르니 Gemini에게 "조항에 없으면 찾지 못했다고 답하기"를 꼭 시킴. 같은 조항이 두 번 나오면 `full_text`는 한 번만 보냄
- [x] S12 `rule/agent.py` `@tool search_rule`(조항 전체 글을 법 이름+조항 번호로 한 번씩 이어 붙임, 없으면 "관련 조항을 찾지 못했습니다.") · [x] S13 `agent_node`·`workFlow`·`rag_agent`(지침 4줄: 먼저 찾기·조항 내용만·없으면 "관련 조항을 찾지 못했습니다"·끝에 출처. `gemini-3.5-flash-lite`는 temperature 무시. 12-21 LangGraph로 확정: 나중에 CR 도구(조회·만들기)를 붙일 계획이라서. 은행 데이터를 Gemini에 보내는 도구를 붙이면 무료 등급은 학습에 쓰일 수 있으니 유료 등급으로 바꾸기. `laws`는 대화 목록의 `ToolMessage`에서 꺼내야 함)
- [x] S14 `rule/rule_worker.py` `ask_rule`(12-21, redis-cli로 `ai:jobs:rule:job:id`에 status QUEUED·payload `{question}` + `LPUSH ai:jobs:rule:ready id` → SUCCEEDED·`{answer, laws}` 확인). 켜기 `python -m rule.rule_worker`(Redis 먼저, `.env`에 `AI_JOBS_REDIS_URL=redis://localhost:6379`). 실패는 `answer: None`(다시 안 함 → 서버1 502). `laws`는 `ToolMessage.artifact`에서 같은 조항 한 번, Gemini가 안 쓴 조항도 들어가니 S18 화면 이름은 "찾은 조항". **S16 조심: `rule` 일감은 만료가 없음(`fds`만) → 서버1이 결과 읽고 지우기, 시황 도우미 방식 보기**
- [x] S15 서버1 `external.rule`(12-21): `RuleErrorCode`(502 `RULE_NO_ANSWER`·503 `RULE_OFF`, 400·403은 공통) · `dto/RuleAskRequest`(question 500자, 서버3 일감으로도 씀) · `dto/RuleLaw`·`dto/RuleAskResponse`(서버3 결과 = 직원 웹 답, 칸 이름이 파이썬과 같아야 함)
- [x] S16 `RuleAskService.ask`(12-21, 컴파일만 확인): 503 `RULE_OFF` → 새 UUID로 `AiJobs.submit("rule")` → `waitAnswer` 0.5초마다 최대 50초 → `finally` `deleteJob`(시황 `MarketRedis.finish` 불러 씀, 실패해도 로그만) → 답 없거나 `answer` null이면 502 `RULE_NO_ANSWER`. Redis 오류는 잡아서 502
- [x] S17 `RuleController` `POST /api/staff/rules/ask`(12-21 집 PC 시험 통과: 200 답+제4·8조, 400 빈 질문, 403 고객 토큰, 502 일꾼 꺼짐 50초 뒤·일감 지워짐). 시험 때 서버1 실행 인자 `--ai.jobs.redis.url=redis://localhost:6379 --demo.employee-no=TEST-001 --demo.end-time=... --server.address=127.0.0.1`(끝나면 지우기)
- [x] S18 직원 웹 `/rules`(12-21 브라우저 확인: 체험 계정 로그인 → 메뉴 → 답 3초·별표 없음·찾은 조항 제4·8조 펼치기, 일꾼 꺼짐이면 50초 뒤 빨간 문구. 화면 최소 폭 1200px은 기존 그대로): S18-1 `agent.py` 지침 5번 "마크다운 기호 쓰지 않기" + flash-lite가 어겨서 `rag_agent`에서 `answer.replace("**", "")` · [x] S18-2 화면(12-21 Claude가 씀, front-build는 세션 시작 때 읽은 옛 훅 경로에 막힘 → `front-build.md` 경로를 `front/staff-web/ front/member-app/`로 고침, 다음 세션부터 적용. build·lint 통과)(`staffApi`에 `askRule`, `pages/staff/RuleAsk.jsx`, 메뉴·라우트, 고객 정보 쓰지 말라는 안내, "찾은 조항" 펼쳐 보기, 기다림 표시, 502·503 문구)
- [x] S19 배포용 `deploy/rule-account.sql`(12-21 집 PC에서 두 번째 실행도 오류 없음, connlimit 5·timeout 10s, `rule.db` 128). RDS 순서: 이 파일(관리자) → `\password fink_ai_app` → `rule_chunk.sql` → AI 서버 `python -m rule.save`
- **배포에 넣으려면(12-26 결정, 배포 담당에게)**: 위 SQL · AI 서버 venv·모델 2개·`.env`(`RULE_DB_*`·`GEMINI_API_KEY`·`AI_JOBS_REDIS_URL=rediss://`, 다른 컴퓨터면 TLS 필수) · `rule_worker` systemd · AI 서버 인터넷·RDS 5432 보안그룹 · 서버1 `ai.jobs.redis.url`(deploy에 없음)
- S11-2 검색 정확도 시험(12-21 추가, 시간이 없어 S18까지 먼저 끝낸 뒤에 함. 질문 25개는 파일로 저장함, 트러블슈팅 기록용. 집 PC 22개 시험은 질문이 파일로 안 남음): [x] S11-2-1 정답표 `rule/eval_questions.json`(법 질문 20 + 엉뚱 5, 12-21 저장) · S11-2-2 `rule/eval.py` 채점(검색만 채점, Gemini 안 부름): [x] S11-2-2a `read_questions`(정답표 읽기) · [x] S11-2-2b `check_one`(질문 하나: 1등 맞음·3등 안·걸러짐) · [x] S11-2-2c `run_all` 25문제 돌려 % 세 줄(**기준선 12-21: 1등 15/20 75% · 3개 안 17/20 85% · 거르기 4/5 80%**, `MIN_SCORE` 0.35) · [x] S11-2-2d 틀린 것 출력(실행 `python -m rule.eval`). 틀린 6개: 3개 안에도 없음 = 제7조("억울하면"→제4조 0.55)·제2조("정확히 뭐야"→제13조의4 0.60)·제13조("채권 소멸"→제9조 0.63, 정답표는 맞음) / 3개 안 = 제5조 2등·제13조의4 3등 / 못 거름 = "비밀번호 바꾸는 법" 0.39. **83문제 기준선(엉뚱 27개): 1등 71% · 3개 안 82% · 거르기 48%**. 원인=작은 모델이라 점수가 0.45~0.60에 몰리고 엉뚱·법 질문 점수가 겹침, 정리 `docs/rule-search-eval.md`. 고칠 후보: 키워드 검색 섞기 · 큰 모델 · `MIN_SCORE`·`LIMIT` / [x] S11-2-3 `MIN_SCORE` 0.40으로 바꿈(거르기 48→78%, 법 질문 그대로). 남은 엉뚱 6개 0.41~0.48 · S11-2-4 질문 자동 생성 `rule/make_questions.py` → `rule/eval_questions_auto.json`(조각 128개 × 6 = 법 약 770 + 엉뚱 약 200, 정답=그 조각의 조항, 조문 단어 베끼기 금지, 손 질문 83개와 따로 채점): [x] S11-2-4a `read_chunks`(128개) · [x] S11-2-4b `make_law`(제목 낱말 1개만·누가/언제/절차… 하나씩, 그래도 "이의" 3/6 남음=작은 모델 한계로 받아들임) · [x] S11-2-4c 721개 저장(`batch` 4개씩 약 8분, 횟수 초과로 7조각 실패·제12조 0개, 가리키는 말 16개, 제목 낱말 46% → 4e에서 쓴 것/안 쓴 것 나눠 채점) · [ ] S11-2-4d `make_other`·`make_all_other`(코드 끝 12-22. **실행만 남음**: `python -m rule.make_questions`, 법 721개는 두고 엉뚱한 질문 약 200개만 붙임. 무료 하루 500번을 다 써서 12-22 17시쯤부터 됨. 만든 뒤 신분증·대리인·본인 확인 질문이 섞였는지 보기 = 제2조의4에 답이 있음) · [ ] S11-2-4e: [x] `eval.py`가 파일 골라 채점(`python -m rule.eval 파일`, **자동 721개 기준선 12-22: 1등 64% · 3개 안 78%**) · 제목 낱말로 나눠 채점은 안 함(12-22, 비교 시험으로 고칠 방법을 정해서 필요 없어짐)
- **가이드북 도구 (12-22 시작)** — 은행 업무 질문이 법 조항으로 끌려가는 문제를 풀려고. 같은 표 `rule_chunk`에 `law_name`만 다르게 넣고, Gemini가 도구 2개(`search_rule` 법령 · `search_guide` 업무) 중 고름. 정함: 임베딩 모델은 그대로, 찾는 개수 3 → 5(비교 `docs/rule-search-eval.md` 5-3)
  - [x] G1 `rule/law/guide_book.txt`(39개 조항·116조각, 가상 은행 예시 문서. Claude가 씀) · [x] G2 `search_chunks(question, guide=False)` · [x] G3 서로 다른 조항 8개(`MAX_RULES`)·`MIN_SCORE` 0.30(자동 721개 찾은 것 안 78 → **95%**. 거르기는 30%로 떨어짐, 도구 고르기로 풂) · [x] G4 가이드북 DB에 넣기(집 PC 12-22) `save_doc('guide_book.txt')` = 116 · [x] G5 `make_text`·`search_guide` 도구·지침 고치기(섞인 질문은 두 도구, 용어는 글자 그대로, 값이 없으면 출처 없이 못 찾음) · [x] G6 도구 고르기 시험(손으로 만든 질문 10개 모두 맞음, 모델은 `gemini-3.5-flash-lite` 유지: 2~14초. Helium 36~121초·Hydrogen 6~35초, 둘은 무료 횟수가 금방 끝남) · [ ] G6-1 같은 질문 10개로 `MAX_RULES` 5와 8의 답 비교(8이 나쁘면 5) · [x] G6-2 `find_used`로 직원 화면에는 답에 쓴 조항만 보이게(8개가 다 나오면 이상한 조항이 섞여 보임) · [x] G7 직원 웹 글에 가이드북 넣기(근거 조항, 기준일) · [x] G7-2 브라우저 확인(옆 창) · [ ] G8 노트북·RDS DB에도 가이드북 넣기 · Gemini 키: `.env`에 무료 키(프로젝트 `rule-free`, 결제 연결 금지)만 켜 두고 유료 키(`SpringStudy`, 크레딧 0원)는 `#`. 배포 직전에 $10 충전하고 `#`을 바꿔 끼우기. 노트북 `.env`도 무료 키로 바꿔야 함(안 바꾸면 402)
  - **버튼 세 개 (12-22 결정: [자동]=에이전트(Gemini가 툴을 고름, 랭그래프) · [법률]·[은행 업무]=RAG(직원이 고름). Gemini를 1번만 불러 같은 질문 3개 평균 11.7 → 4.5초, 섞인 질문은 [자동]으로)**: [x] B1 `agent.py` `RULES`·`find_answer(question, kind)`(답이 여러 칸으로 오면 이어 붙이기, 첫 칸만 쓰면 답이 끊길 수 있음) · [x] B2 `auto_answer`·`rag_agent(question, kind="AUTO")` · [x] B3 `rule_worker.py`가 `kind` 넘기기, `LLM`에 `timeout=20`·`max_retries=1`(전에는 끝없이 기다려 일꾼이 멈출 수 있었음) · [x] B4 서버1 `RuleKind`(AUTO·LAW·GUIDE)·`RuleAskRequest.kind` · [x] B5 `RuleAsk.jsx`·`askRule` 버튼(Claude) · [x] B6 화면 확인([자동]으로 답 받음 12-22. 네 가지 질문은 일감을 직접 넣어 확인), 쉬운 말로 먼저 답하는 지침·`max_retries=2`. 툴·그래프 코드는 [자동]이 쓰므로 지우지 않음 · [x] B7 모든 직원 화면 오른쪽 옆 창 `RulePanel`(`StaffLayout`에 둠, 본문 `RuleHelper`. 메뉴와 `/rules` 화면은 12-22에 지우고 옆 창만 남김) · [x] B7-2 로그인한 화면의 옆 창에서 실제 답 받아 보기 · [x] B8 가이드북 제36~39조 = 우리 시스템의 이상거래 처리 순서(탐지 → 소명 72시간 → 검토·상신 → 결재. 소명·결재 코드가 바뀌면 같이 고치기) · [x] B8-1 [자동]이 이상거래 동결을 가이드북에서 찾게 고침(화면 확인 12-22) · [x] B8-2 섞인 질문은 두 도구를 한 번에 부르고 빠뜨리지 않게 지침 고침(화면 확인: 법 제3·4조+가이드북 제11조) · [x] B8-3 가이드북 제36·38·39조 문장 다듬고 다시 저장(116). **RAG 만들기 끝(12-22). 남은 것: 서버1 시험 인자 `--pc.check-on=false` 지우기, 노트북 G8, 배포 여부 12-26. 전자금융거래법·G6-1·엉뚱한 질문은 시간 남으면**
  - 조심: 가이드북을 넣은 뒤 `make_questions.read_chunks`는 표 전체를 읽으므로 법 질문을 다시 만들기 전에 법령만 읽게 고치기 · 엉뚱한 질문 200개(S11-2-4d)는 대부분 가이드북에 답이 생기니 만들기 전에 채점 방법부터 다시 정하기 · [ ] S11-2-3 처음 숫자 기록 → 틀린 원인 찾기·고치기(`MIN_SCORE`, 조항 이름 두 번 붙는 것 등) → 다시 재서 전후 비교

**Redis 스트림 통일 남은 것**
- **12-25 `main`(f4706af)을 `주석암`에 합침**: 이체(`이체`만)는 Redis 큐 대신 서버2로 mTLS로 바로 보냄(hyeon9654 님). 두 서버 모두 `fink.ledger.transfer-mtls.enabled=true`와 인증서가 있어야 하고, 꺼져 있으면 이체가 `CORE_NOT_CONNECTED`로 막힘. 아래 R11과 `server.ssl.*` 지우기는 이것에 맞게 다시 정하기. 합친 뒤 시험: 서버1 276개 중 275 통과·1 건너뜀, 서버2 44개 중 27 통과·17 건너뜀(시험용 PostgreSQL 설정 없음), 서버3은 `pytest`·`fakeredis`가 없어 `test_fds_detection`·`test_job_worker`를 못 돌림
- [ ] R11 끊김 시험(두 서버 새 코드로 켜기, 서버2 `fink.ledger.write.enabled=true`): 정상 이체 200·ledger +2줄 → 잔액 부족 409·그대로 → 서버2 끄고 이체 `RESULT_UNCONFIRMED` → 켜고 같은 requestNo → 완료·ledger +2줄만
- [ ] 이 PC `application.properties` 정리: 서버2는 `server.ssl.*`·`spring.ssl.bundle.pem.server2.*` **지워야 켜짐**(인증서 없으면 실패), 서버1의 `internal.url` 등은 남아도 무해
- 남은 결정: 계좌 비밀번호가 Redis에 평문(배포 Redis TLS, D4) · `internal-server/src/test/ledger-local/`(hyeon9654 님 Python 회귀 시험)은 HTTP 기준이라 안 돌아감 → 지울지 큐로 고칠지 팀과

**직원 PC 등록: 내 몫 끝(12-19, S1~S11·P1~P12).** 회사 CA 인증서가 있고 DB1 `workstation`(시트 21)에 "등록"된 PC에서만 직원 로그인. 남은 것은 배포(넘김)와 "나중"
- 정함: PC 인증서 방식(MAC·쿠키 키 안 씀). PC용 CA `fink-pc-ca`를 `fink-ca`와 따로 · CN = PC 이름 · `device_key_hash` = 인증서(DER) SHA-256 64자리
- 흐름: Nginx가 인증서 확인 → `X-Pc-Verify`·`X-Pc-Cert` 헤더(항상 덮어씀) → 서버1 `checkPc`(로그인 1·2단계 맨 첫 줄)
- 추천대로 잡아 둠(바꿔도 됨): 해지된 이름 다시 등록 가능 · `pc.check-on` 기본 켜짐 · 해지 뒤 이미 로그인한 사람은 최대 15분
- 주소: `GET /api/auth/staff/pc`(이 PC 상태), `GET·POST /api/staff/pcs`, `POST /api/staff/pcs/stop`(팀장만)
- 시험 통과(12-19, 집 PC, 진짜 서버1 + Nginx 8443 + 크롬): 팀장이 `/pcs`에서 등록 → `.pfx` 설치 → 새 PC 인증서로 로그인 → 해지 → 로그인 403. `BANK-PC-001`만 등록, 003·005·006은 해지
- 찾은 문제(고침): `.pfx` 키 이름이 모두 `pc`라 한 PC에 명령·마법사로 섞어 설치하면 남의 키를 씀(크롬 `ERR_SSL_DECRYPT_ERROR_ALERT`) → 키 이름에 인증서 일련번호
- 로컬 Nginx: `deploy/nginx/local.conf`, https://localhost:8443. 켜기 `nginx.exe -p C:\nginx-1.30.9 -c <저장소>\deploy\nginx\local.conf`(끄기는 뒤에 `-s quit`). 크롬은 고른 인증서를 기억하니 바꾸려면 시크릿 창을 모두 닫기
- 개발 PC용 `scripts/make-pc-cert.ps1`(키가 TPM 안, 앱 밖 터미널에서). **합치기 전 팀에 알리기**: `pc.check-on`은 안 적으면 켜짐, 개발 PC는 `pc.check-on=false`
- S12 배포 준비(나눔: [x] S12-1 `init2.sql` workstation 표 · [x] S12-2 workstation·role 권한(Claude가 씀 12-16, 아직 실행 안 해 봄) · **[넘김]** S12-3(배포 담당, 12-19) `deploy/external-server.properties`, `ddl-auto` update/none 정하기): `deploy/external-server.properties`에 **`jwt.cookie-secure=true` 빠짐**(없으면 서버1 안 켜짐), `server.address=127.0.0.1`
- **배포 때 PC 인증서 나눠 주기: `.pfx` 간단 방식으로 정함(12-19)**. 팀장이 직원 웹 `/pcs`에서 PC 이름 → 서버1이 키·인증서·CA 도장·workstation 등록을 한 번에 → `.pfx`를 바로 팀장에게 내려줌(비밀번호는 화면에 한 번) → 팀장이 USB·메신저로 새 PC에 옮겨 설치. 링크·Redis 보관·비번 문자는 안 함. 알고 고른 단점: 키가 서버에서 태어나고 `.pfx`를 복사하면 다른 PC도 됨. 에이전트·CSR 방식 안 함. `make-pc-cert.ps1`은 개발용으로만
  - 남은 결정(배포 담당과): CA 위치 — 추천 KMS 서명 키(로컬 `FileStamp`·배포 `KmsStamp`, 인증서 만드는 코드는 하나) vs AWS Private CA(월 400달러, 30일 무료, 코드 두 갈래)
  - **[넘김]** P13 `KmsStamp` · P14 `PcCaMaker` 배포 CA 인증서(배포 담당, KMS일 때만. 서버1 코드라 누가 짤지는 그때 정하기). 로컬 CA는 2027-12-15에 끝남
- 팀에 묻기: Nginx 설정 만든 사람 있는지 · 직원 웹·고객 앱 주소를 나눌지 · 서버3 시황이 8080을 직접 부르는지(그러면 `server.address` 못 막음)
- 나중: 접속 기록 `access`(지금은 로그인한 직원·PC가 어디에도 안 남음, `/pcs`의 접속 기록·감사 로그 표는 예시 값)(시트 22, 없는 사번 실패는 employee_id NOT NULL이라 팀과 정하기) · 쿠키 15분 지나면 401 받고 로그인 화면으로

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

**AWS 배포 [넘김] (12-19, 배포는 내가 안 함. D1~D9 모두 배포 담당이 함) — 배포는 12-28. D1-4까지 해 둠**
- [ ] 배포 담당에게 알리기: PC 인증서 CA 열쇠 위치(KMS 또는 EC2 파일) · Nginx가 `X-Pc-Verify`·`X-Pc-Cert`를 항상 덮어쓰기(`deploy/nginx/local.conf` 참고) · 서버1 8080은 밖에서 막기(가짜 헤더) · `jwt.cookie-secure=true` · 아래 "미리 할 것"과 서버3 설정
- 미리 할 것: EC2 vCPU 한도 · 솔라피 허용 IP(탄력적 IP 먼저) · 도메인 DNS · 하루 전 리허설
- 구조(12-18 그림 `deploy/architecture.html`): 퍼블릭 서브넷 서버1 EC2(Nginx + Spring + Grafana·Loki·Alloy 직접 설치)·ai-server·RDS DB1·ElastiCache Redis · 프라이빗 서브넷 서버2·RDS DB2. VPN은 안 씀
- **서버3 설정 고치기(12-15 발견, hyeon9654 님과)**: `AI_BASE_URL=http://사설IP`면 `AiClientConfiguration`이 막아 서버1이 안 켜짐(https나 localhost만) · `ai.jobs.redis.url`이 `deploy/`에 없음(이상거래 검사·시황 큐, 다른 컴퓨터면 `rediss://`)
- [넘김] D1 직원 웹 빌드 (D1-1~D1-4 끝: jar, `deploy/` 설정 틀. 원장 HTTP 설정은 R12에서 지움)
- [넘김] D2 VPC·보안그룹·Budgets · D3 RDS + `timezone=Asia/Seoul` · D4 EC2 + Redis(비밀번호, `appendonly yes`, `maxmemory-policy noeviction`, 6379는 서버2에만) · D5 배포용 인증서 · D6 systemd(`-Duser.timezone=Asia/Seoul`) · D7 도메인·Nginx·HTTPS · D8 release APK · D9 전체 시험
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

- **규정 도우미 CR 도구 후보(12-21 조사, S18 뒤)**: ①사건 대기열 보기 `GET /api/staff/reviews`(번호·단계뿐, 무료 가능, 시간 남으면 먼저) ②보고서 의견 초안 — 사건 상세 `GET /reviews/{no}` + `search_rule`로 조치·의견 초안만 만들고 제출은 직원이(유료 필요) ③사건 요약(유료) ④시황 요약(시황 도우미와 겹침). AI가 하면 안 됨: 소명 요청·보고서 제출·결재·PC 해지(초안까지만, 버튼은 사람). 정할 것: 도구가 질문한 직원 권한으로 서버1 API를 거쳐 조회하는 방법(서버3이 DB 직접 보면 담당 확인·감사로그 빠짐, planner) · 은행 데이터 보내기 전 Gemini 유료 전환 · 붙일 때 고칠 것(12-21): `rule_worker`·큐는 그대로, `laws`는 `message.name == "search_rule"`만, 일감에 질문한 직원 값 싣기, 기다리기 50초 → 늘리기(시황 150초), 지침 1번
- 큐 Redis 구간 TLS 아직 없음(비밀번호·보안그룹만)
- **Redis 스트림 공유**: 합칠 때 서버1·2 둘 다 새로 켜기 · DB2 `account.request_id` 칸(팀 시트·init.sql) · 이체도 큐로 옮김(12-18 확정, R1~R13) · 배포 Redis는 프라이빗+AUTH+TLS
- **SQL에 없는 표(12-16 확인)**: DB1 `market` 스키마 표 12개(코드가 씀, 시황 담당께 만드는 SQL 묻기) · DB1 `transfer_intent`·DB2 `ledger_request_link`(이체를 켤 때 필요, hyeon9654 님) · `access`·`reconciliation`은 코드도 없음
- 시트·init.sql: credential login_id·pw_hash 삭제, DB2 member.password_hash 삭제, 회원 코드 CHECK, profile.email NOT NULL 빼기, `LedgerEntry` 칸 차이
- **개인정보 KMS 암호화 (배포 12-28 전에 팀과)**: 대상 DB2 member 이름·생일, profile 번호·이메일·주소, DB1 employee 이름·번호. JPA `@Convert`로 저장 때 잠그고 읽을 때 풀기(봉투 암호화) · 번호는 같은 번호 찾기용 해시 칸 추가 · DB2 기존 줄은 UPDATE 금지라 새 판 줄 or 이전 예외 정하기
- 서버 시간대 한국으로 통일(코드 vs `-Duser.timezone`) · `fink-front` Gitlink · `origin/main`의 HANDOFF 지우기
- 허유현 님: `member_event` 칸, audit 이름·기간, 로그 보기 · 탈퇴 회원 계좌 입금 거절(hyeon9654)
- 신분증: 앱은 jpg·5MB·칸 이름 `image` · README "신분증은 서버3 안에서" 고치기(abjsky1) · M12 생체정보 동의(Judy)

## 5. 다음 순서

- main을 `주석암`에 합침(12-23 밤, `bf5940e`까지). `init2.sql`의 단계 규칙과 샘플 사건이 바뀌었으니 새 샘플을 쓰려면 DB를 다시 넣기. main에 `HANDOFF.local.md`·`HANDOFF.md`가 들어가 있음 → 지우기
0. (시간 남으면, RAG는 12-22에 멈춤) S11-2-4d 엉뚱한 은행 질문 약 200개(`make_questions.py`에 `make_other`, Gemini 약 10번) → S11-2-4e `eval.py`로 `eval_questions_auto.json` 채점(제목 낱말 쓴 질문/안 쓴 질문 따로) → `docs/rule-search-eval.md` 0번 표·부록에 기록
1. 직원 감사로그 실제 시험(소명 표 있는 DB) · 계좌 2개 버그 실기기 시험 · `주석암`에만 있는 커밋 21개(12-18 확인, 감사로그·요청 로그 DB 제거·`LedgerQueue`·`OpenWaitScreen` 등) main에 올리기(HANDOFF 빼고, 충돌 없음 확인)
2. 계좌 조회 `GET /api/customer/accounts`(홈에 계좌가 안 보임. 추정 원인: 예전 `LedgerClient`는 `fink.ledger.client.enabled`+mTLS가 있어야 생겨서 없으면 503 `LEDGER_DOWN`. R12로 항상 생기고 R2로 큐 `FIND_ACCOUNTS`라 고쳐졌을 듯. 확인: 두 서버 새로 켜고 토큰으로 curl → 목록 JSON이면 끝, 503이면 서버1 로그. 잔액은 DB1 사본 `/balance/copy`라 사본 동기화(5번) 전엔 비어 보일 수 있음) · 홈 열 때 접수한 개설이 끝났는지 한 번 묻기(앱)
3. A2 연락처 → B 탈퇴 · Redis 스트림 팀 공유
4. 접속 기록(planner) → 서버1 로그 B5~B7 · 서버1 깨진 테스트 `AccountOpenRegressionTest`(`AccountReadFixture`는 R13에서 지움)
5. 원장 → DB1 사본 동기화(planner)
6. 작은 것: 회원가입 `OtpService` 문자 실패 시 30초 대기 키 안 지움(직원은 `deleteWait`로 처리) · `GlobalExceptionHandler` 405·415 · `IdCardParser` 이름 2~4/5글자 맞추기 · 면허 기간 검사 · PIN 변경 · (선택) 앱 접수 화면 공통 `WaitScreen`

## 6. 로컬 환경

**새 PC에서 업무 규정 도우미 준비 (위에서부터 차례로). 노트북은 12-21에 1~7 모두 끝남(DB `bank_external`에 128줄, pgvector 소스 `C:\pgvector`, 관리자 설치는 `C:\pgvector\install-pg17.bat`)**
- 노트북에서 배운 것: venv가 3.14로 만들어져 있었음 → 3.12로 다시 · `onnxruntime`이 requirements에 빠져 있었음(추가함) · 노트북 DB 이름은 `bank_external`이라 6번에 `GRANT CONNECT ON DATABASE bank_external TO fink_ai_app` 필요 · psql `\i`가 한글 주석 때문에 실패 → 먼저 `\encoding UTF8`
1. `git pull`(브랜치 `주석암`). `python_study`는 git에 없음(따로 있는 저장소) → `git add .` 쓰지 않기
2. Python 3.12: `py install 3.12` → `ai-server`에서 `py -3.12 -m venv .venv` → `.venv\Scripts\Activate.ps1` → `python -m pip install -r requirements.txt`. IntelliJ는 `ai-server`를 새 창으로 열고 이 `.venv`를 인터프리터로
3. 모델 파일 2개(`ai-server`에서. 폴더와 `.gitignore`는 pull로 옴):
   - `curl.exe -L -o rule/model/model.onnx "https://huggingface.co/exp-models/dragonkue-KoEn-E5-Tiny/resolve/main/onnx/model.onnx"` → 149,755,303바이트
   - `curl.exe -L -o rule/model/tokenizer.json "https://huggingface.co/exp-models/dragonkue-KoEn-E5-Tiny/resolve/main/tokenizer.json"` → 2,931,715바이트
4. 확인 1(DB 없이 됨): `python -m rule.ingest` → 맨 위 `128`, `python -m rule.embedding` → `384`
5. pgvector 0.8.6(PostgreSQL 17에): Visual Studio Build Tools 2022의 "C++를 사용한 데스크톱 개발" 설치 → **관리자** "x64 Native Tools Command Prompt"에서 `set "PGROOT=C:\Program Files\PostgreSQL\17"` → `git clone --branch v0.8.6 https://github.com/pgvector/pgvector.git` → `cd pgvector` → `nmake /F Makefile.win` → `nmake /F Makefile.win install`
6. DB `external-server`에서 관리자 계정으로: `CREATE ROLE fink_ai_app LOGIN PASSWORD '직접 정하기'` → `external-server/src/main/resources/db/rule_chunk.sql` 실행 → `SELECT count(*) FROM rule_chunk` = 0
7. `ai-server/.env` 만들기(`rule` 안이 아님): `RULE_DB_HOST=localhost`·`RULE_DB_PORT=5432`·`RULE_DB_NAME=external-server`·`RULE_DB_USER=fink_ai_app`·`RULE_DB_PASSWORD=6번에서 정한 것`·`GEMINI_API_KEY=`(둘 다 채팅에 안 쓰기, 집 PC는 12-21에 키 빠져 있었음) → `python -m rule.db` = 0 → `python -m rule.save` = 128 → "지금 하던 것"의 S11부터

**Claude가 가르칠 때(12-20에 받은 말, 노트북에는 집 PC 메모리가 없음)**: 파이썬은 자바에 빗대지 말고 짧은 예와 실제로 나오는 값으로 · 한 번에 몇 줄만 · 전체 그림 먼저 · 왜 그렇게 하는지 같이


- **집 PC는 공인 IP가 바로 붙어 있어 8080에 인터넷 스캐너가 들어옴**(12-15 `request_log`에서 발견, 본 것은 모두 401·403). 로컬 `application.properties`에 `server.address=127.0.0.1` 넣기 · 문자 시험은 한 통으로 묶기(솔라피 요금, 집 IP 바뀌면 허용 IP 다시)
- PostgreSQL 17, DB `external-server`·`internal-server`. `application.properties`는 gitignore(`.example` 참고), 인증서 `C:\fink-certs`(원장 mTLS는 안 씀)
- Redis(이 PC): 바탕화면 `Redis-8.12.1-Windows-x64-msys2`. redis-cli는 `& "$env:USERPROFILE\Desktop\Redis-8.12.1-Windows-x64-msys2\redis-cli.exe"`. `XADD ... *`는 redis-cli 창 안에서
- 시험 회원(이 PC): 회원 6 / 기기 `stream-test-7` / PIN 135790. 실기기는 회원 2 / PIN 135790(12-13 DB1에 다시 넣음). 개설 시험은 `idcard:done:6`·`idcard:photo:6`를 넣고 서버1을 `--face.check-on=false --idcard.copy-on=false`로
- adb는 `$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe`(PATH에 없음). 실기기는 debug APK(`flutter build apk --debug --dart-define=API_URL=http://localhost:8080`) + `adb install -r`
- Flutter: 한글 경로 문제 → `subst R:` 후 `R:\`에서 `flutter run --dart-define=API_URL=http://localhost:8080`, SDK는 `C:\android-sdk`. `adb reverse`는 자주 풀림
- 토큰은 PowerShell `$TOKEN = (Invoke-RestMethod ...).accessToken` · 한글 본문 curl은 `--data-binary @파일`
- 직원 로그인 시험: `TEST-001` 사원·`TEST-002` 팀장(비번은 `init2.sql` 964줄, 집 PC DB도 12-19에 맞춤). Nginx 없이 하려면 실행 인자 `--pc.check-on=false --server.address=127.0.0.1`(끝나면 지우기) · 솔라피 허용 IP는 `/24`까지만 됨(모두 허용 안 됨), 서버1 `jwt.cookie-secure=false`, `front/staff-web/.env.local`에 `VITE_SERVER_LOGIN=true`. `/api/staff/explanations`는 init2 표가 없으면 500 · PowerShell로 직원 시험: `$s` 세션 → `GET /csrf` → `$x = @{"X-XSRF-TOKEN"=$s.Cookies.GetCookies("http://localhost:8080")["XSRF-TOKEN"].Value}` → POST마다 `-WebSession $s -Headers $x`(빠지면 403 `FORBIDDEN`). 체험 계정 인자 `--demo.employee-no=TEST-001 --demo.end-time=...`면 PC·문자 없이 로그인
- 다른 PC: `git pull` → 인증서 스크립트 → 두 서버 properties(Redis 줄은 `.example` 보고, 원장 mTLS 줄은 이제 없음) → DB 만들기 → AWS 키는 그 PC용으로 새로 → Redis 켜기
