# Fink! 서버3 시황 (이슈 묶기, AI 피드백, AI 도우미)

서버3(ai-server)의 `market` 폴더는 서버1이 모은 텔레그램 시황 글을 비슷한 것끼리 묶어 이슈를 만들고, 채점한 예측에 AI 피드백을 쓰고, 직원 질문에 답하는 AI 도우미를 돌립니다. 따로 있던 서버4(market-server)를 서버3에 합치면서 이 폴더로 옮겼습니다. 서버3의 이상거래 탐지(`/predict`)와 같은 프로세스에서 돌고, 시황 주소는 모두 `/market`으로 시작합니다.

시황은 인터넷, DB 계정, 바깥 키가 없습니다. 글 받기, 임베딩과 AI 질문(Gemini), 결과 저장은 모두 서버1 시황 내부 API(`/internal/market/...`)로 합니다.

## 이슈 묶기 (거래일 07:05, 16:05)

1. 서버1이 `POST /market/jobs/issues`로 묶기를 부탁합니다. 서버3은 바로 `true`를 돌려주고 뒤에서 일합니다. 이미 묶는 중이면 `false`입니다.
2. 서버1에서 그 회차에 묶을 글을 받습니다 (아침 회차는 앞 거래일 07:00부터, 오후 회차는 그날 07:00부터 회차 시각까지).
3. 서버1을 거쳐 Gemini 임베딩으로 글을 벡터로 바꾸고 HDBSCAN으로 묶습니다.
4. 글 수, 최근성, 채널 수로 점수를 매깁니다 (조회수는 넣지 않음). 서버1을 거쳐 Gemini에게 제목, 요약, 업종, 종목을 받습니다.
5. 상위 20개를 서버1에 보냅니다. 서버1이 run, issue, citation 표에 저장합니다.

## AI 피드백 (거래일 08:40, 늦게 채점된 예측은 09:00~17:30 30분마다)

1. 서버1이 아침 8시 ECOS 값으로 예측을 채점한 뒤, 피드백을 기다리는 예측이 있으면 `POST /market/jobs/feedback`으로 부탁합니다. 답하는 방식은 이슈 묶기와 같습니다.
2. 서버1에서 채점은 끝났고 피드백이 없는 예측을 받습니다. 예측마다 방향·범위, 근거 글, 근거 이슈, 실제 등락률과 채점 4줄, 그날 장 마감 뒤 이슈 10개, 업종 등락률이 들어 있습니다.
3. 예측마다 서버1을 거쳐 Gemini에게 피드백 글과 근거 이슈별 평가(사실: 일어남·안 일어남·알 수 없음, 영향: 주원인·일부·무관, 이유)를 받습니다. 빠진 평가는 "알 수 없음", "무관"으로 채웁니다.
4. 서버1에 보냅니다. 서버1이 run("AI 피드백"), prediction.feedback, evaluation 표에 저장합니다.

## AI 도우미 (직원 웹 T4)

1. 직원 웹이 지금까지 대화를 서버1 `POST /api/staff/market/assistant`로 보내면, 서버1이 초대한 직원인지 확인하고 시황 사용자 번호를 붙여 `POST /market/assistant`로 넘깁니다.
2. 랭그래프 에이전트가 질문에 맞는 도구를 골라 서버1에서 자료를 받고 답합니다. 도구는 이슈 찾기, 시장 값 보기, 내 예측과 피드백(질문한 직원 것만), 채점 규칙 4개입니다.
3. LLM은 서버1 `/internal/market/ai/chat`을 거쳐 Gemini를 부릅니다. 답과 쓴 도구 이름을 돌려주고, 대화는 저장하지 않습니다.
4. 예측 방향과 범위를 대신 정하지 않고, 종목을 사고팔라는 질문은 거절하도록 시스템 안내에 적었습니다.

## 파일

| 파일 | 하는 일 |
|---|---|
| `controller.py` | `POST /market/jobs/issues`, `/market/jobs/feedback`, `/market/assistant` 주소와 토큰 확인 (서버4 `main.py`를 옮김) |
| `issue_service.py` | 글 고르기, HDBSCAN 묶기, 점수, Gemini 요약 |
| `feedback_service.py` | AI 피드백 질문 만들기, 답 확인, 서버1에 보내기 |
| `assistant_service.py` | AI 도우미 랭그래프 에이전트와 도구 4개 |
| `server1_client.py` | 서버1 시황 내부 API 부르기 |
| `config.py` | `market/.env` 읽기 |
| `requirements.txt` | 시황에 더 필요한 라이브러리 (httpx, numpy, scikit-learn, langgraph, langchain-core) |

서버3 `start.py`가 `app.include_router(market_router)`로 시황 주소를 붙이고, `ai-server/requirements.txt`가 `-r market/requirements.txt`로 시황 라이브러리를 함께 설치합니다. 그 밖의 서버3 파일은 바꾸지 않았습니다.

## 로컬 실행

서버3을 켜면 시황도 같이 켜집니다. Python 3.12가 설치된 Windows PowerShell에서 저장소 루트 기준으로 실행합니다.

```powershell
cd ai-server
py -3.12 -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r requirements.txt
.\.venv\Scripts\python.exe start.py
```

포트는 서버3 설정 `AI_PORT`(기본 8000)를 따릅니다. 다른 터미널에서 상태를 확인합니다. 서버3 `GET /health`는 HTTP 200과 `{"status":"ok"}`를 반환합니다.

```powershell
Invoke-RestMethod http://127.0.0.1:8000/health
```

## 설정

`market/.env.example`을 같은 폴더에 `.env`로 복사해서 채웁니다. 토큰은 방향마다 하나씩 두 개이고, 서버1 `application.properties`와 같은 값을 넣습니다.

| 서버3 `market/.env` | 서버1 설정 | 방향 |
|---|---|---|
| `SERVER1_API_TOKEN` | `market.internal.token` | 서버3 → 서버1 |
| `MARKET_INBOUND_TOKEN` | `market.server4.token` | 서버1 → 서버3 |

서버1 설정에는 `market.server4.url`에 서버3 주소(예: `http://127.0.0.1:8000`)와 `market.gemini.api-key`도 넣습니다. 비어 있으면 서버1이 07:05, 16:05 이슈 묶기와 08:40 AI 피드백을 쉬고, AI 도우미는 503을 돌려줍니다. 서버1 설정 이름의 `server4`는 예전 이름 그대로입니다.

## 데이터와 자격 증명

- 시황은 Fink 내부 DB에 직접 접근하지 않습니다.
- Gemini에는 공개 시황 글과 시장 값, 직원이 쓴 예측 글과 질문만 갑니다. 사번과 이름은 보내지 않습니다. 무료 등급은 보낸 글이 Google 서비스 개선에 쓰일 수 있습니다.
- 토큰은 `market/.env` 로컬 설정으로 전달하고 Git에 등록하지 않습니다. 토큰이 비어 있으면 시황 문은 늘 닫혀 있습니다(401).
