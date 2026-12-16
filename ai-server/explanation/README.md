# 소명 대조 API

AI 서버의 `POST /internal/explanations/review`에 OCR 응답의 `explanationId`, `documents`와 고객 소명 `narrative`를 함께 보낸다.
`X-Explanation-Token` 헤더에는 서버의 `EXPLANATION_INBOUND_TOKEN` 값을 사용한다.

## 모델 연결

`ai-server/.env`에 아래 값을 설정하고 서버를 다시 시작한다. 주소와 모델명은 예시다.
OpenAI Chat Completions 형식과 `response_format.json_schema`를 지원하는 모델 서버가 필요하다.
소명과 OCR 원문 전체가 전달되므로 고객 자료 처리가 허용된 서버만 지정한다.

```dotenv
EXPLANATION_LLM_URL=http://127.0.0.1:8001/v1/chat/completions
EXPLANATION_LLM_MODEL=local-model
```

인증이 필요하면 `EXPLANATION_LLM_API_KEY`에 Bearer 토큰을 설정한다.
주소나 모델명이 없으면 501, 파일 번호나 파일 내 페이지 번호가 중복되면 422를 반환한다.

## 판정 확인

`findings`의 각 항목에는 주장, 판정, 이유와 원문 인용 목록이 담긴다.
일치와 불일치는 인용이 필수다. 확인불가는 빈 목록을 허용한다.
모델 호출 실패, 형식 오류, 지정 페이지에 없는 인용은 전체 요청을 502로 처리한다.
서버는 인용 문구의 존재만 확인하므로 판정과 인용의 의미가 맞는지는 담당자가 검토한다.

`ai-server`에서 `python -m pytest explanation/tests/test_review.py -q`로 모델 연결 없이 API를 테스트할 수 있다.
