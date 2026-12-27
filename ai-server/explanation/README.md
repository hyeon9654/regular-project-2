# 소명 대조 API

AI 서버의 `POST /internal/explanations/review`에 OCR 응답의 `explanationId`, `documents`와 고객 소명 `narrative`를 함께 보낸다.
`X-Explanation-Token` 헤더에는 서버의 `EXPLANATION_INBOUND_TOKEN` 값을 사용한다.

## 모델 연결

`ai-server/.env`에 아래 값을 설정하고 서버를 다시 시작한다. 주소와 모델명은 예시다.
OpenAI Chat Completions 형식과 `response_format.json_schema`를 지원하는 모델 서버가 필요하다.
소명과 OCR 원문 전체가 전달되므로 고객 자료 처리가 허용된 서버만 지정한다.

```dotenv
EXPLANATION_LLM_URL=http://127.0.0.1:11434/v1/chat/completions
EXPLANATION_LLM_MODEL=qwen2.5:7b
EXPLANATION_LLM_TIMEOUT_SECONDS=180
```

인증이 필요하면 `EXPLANATION_LLM_API_KEY`에 Bearer 토큰을 설정한다.
LLM 제한 시간은 기본 180초이며 1~240초로 조정할 수 있다. 모델 연결 제한은 최대 10초다.
Redis 소명 작업은 OCR과 LLM 호출을 포함해 작업 시작 후 최대 600초 동안 실행 결과를 받을 수 있다.
주소나 모델명이 없으면 501, 파일 번호나 파일 내 페이지 번호가 중복되면 422를 반환한다.

## 판정 확인

`findings`의 각 항목에는 주장, 판정, 이유와 원문 인용 목록이 담긴다.
일치와 불일치는 인용이 필수다. 확인불가는 빈 목록을 허용한다.
모델 호출 실패, 형식 오류, 지정 페이지에 없는 인용은 전체 요청을 502로 처리한다.
서버는 인용 문구의 존재만 확인하므로 판정과 인용의 의미가 맞는지는 담당자가 검토한다.

`ai-server`에서 `python -m pytest explanation/tests/test_review.py -q`로 모델 연결 없이 API를 테스트할 수 있다.

## 직원 웹에서 검토와 결재 실행

1. 기존 DB1에 `init2.sql`의 소명·결재 테이블이 있다면 DB 소유자 계정으로 [권한 SQL](../../external-server/src/main/resources/db/explanation_workflow_grants.sql)을 적용한다. 기존 DB에 초기화 스크립트 전체를 다시 실행하지 않는다.
2. 직원 웹의 `front/staff-web/.env.local`에서 `VITE_SERVER_LOGIN=true`, `VITE_SERVER_EVIDENCE=true`를 각각 한 줄에 넣고 Vite를 재시작한다. 회원 앱은 `flutter run --dart-define=IS_EXAMPLE=false --dart-define=SERVER_EXPLANATIONS=true`로 실행한다.
3. 사원으로 로그인해 `/evidence`에서 담당 사건을 연다. 미배정 테스트 사건(FDS-000)은 먼저 담당하기를 누른다. 소명과 재소명 요청은 요청 시점부터 72시간 동안 제출할 수 있다. 회원이 제출하면 담당자가 파일 원본과 거래 정보를 확인할 수 있다.
4. AI 대조를 쓰려면 서버1에 기존 AI 작업용 `AI_JOBS_REDIS_URL`을 설정하고, 서버1의 `explanation.ai-token`과 AI 서버의 `EXPLANATION_INBOUND_TOKEN`을 맞춘다. 서버1은 기본적으로 `http://127.0.0.1:8000`을 호출한다. 각 서버가 같은 증빙 경로를 사용하도록 맞춘다. Google Vision OCR 인증과 LLM 연결이 필요하다. 접수가 완료되면 Spring 작업자가 제출본을 분석하며 담당자는 분석 실패 후 다시 요청할 수 있다.
5. 담당자가 직접 종합 판정, 조치, 팀장, 검토 의견을 입력하고 서명해 상신한다. AI 장애 시에도 원본을 검토해 상신할 수 있다. 지정 팀장은 `/approvals`에서 원본과 보고서를 보고 서명 후 승인 또는 반려한다. 반려 시 사유를 입력해야 한다. 수정본은 이전 보고서를 참조하는 새 버전으로 저장한다.

동결 유지는 결재 결과와 이력을 기록한다. 해제 승인은 회원과 담당자에게 처리 대기로 표시한다. 이 기능은 원장에 동결을 생성하거나 해제하지 않는다.

## 분석 작업과 보관

기존 PostgreSQL에 소명, 증빙 정보, 직원 판정과 결재 이력을 기록한다. 자동 분석 상태와 AI 결과는 제출본 ID별로 전용 Redis에 저장하며, 성공·실패 기록에는 7일 TTL이 적용된다. Redis 등록에 실패하면 최근 24시간 안에 접수된 최신 소명도착 건을 주기적으로 다시 확인한다. 결과가 만료되면 자동으로 재분석하지 않는다. 직원은 대상 제출본의 증빙을 직접 검토하거나 분석을 다시 요청할 수 있다.

## PostgreSQL 통합 테스트

로컬 전용 빈 PostgreSQL 데이터베이스 `review_test`에서 실행한다. 테스트는 로컬 postgres 사용자로 접속해 테이블과 데이터를 만든 뒤 롤백한다. `REVIEW_TEST_PORT`에 테스트 DB 포트를 지정하고 `external-server`에서 `.\gradlew.bat test --tests "external.incident.*"`를 실행한다. 포트가 없으면 PostgreSQL 테스트는 건너뛴다.
