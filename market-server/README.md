# Fink! 서버4 시황 서버

서버4인 market-server는 서버1이 모은 텔레그램 시황 글을 비슷한 것끼리 묶어 이슈를 만듭니다. 서버3인 ai-server는 Fink 내부 데이터를 바탕으로 이상거래 탐지 등 내부 분석을 담당합니다.

서버4는 사설 서브넷에 있어 인터넷, DB 계정, 바깥 키가 없습니다. 글 받기, 임베딩과 AI 질문(Gemini), 결과 저장은 모두 서버1 시황 내부 API(`/internal/market/...`)로 합니다.

## 하는 일 (거래일 07:05, 11:55, 16:05)

1. 서버1이 `POST /jobs/issues`로 묶기를 부탁합니다. 서버4는 바로 `true`를 돌려주고 뒤에서 일합니다. 이미 묶는 중이면 `false`입니다.
2. 서버1에서 그 회차에 묶을 글을 받습니다 (아침 회차는 앞 거래일 07:00부터, 점심과 오후 회차는 그날 07:00부터 회차 시각까지).
3. 서버1을 거쳐 Gemini 임베딩으로 글을 벡터로 바꾸고 HDBSCAN으로 묶습니다.
4. 글 수, 최근성, 채널 수로 점수를 매깁니다 (조회수는 넣지 않음). 서버1을 거쳐 Gemini에게 제목, 요약, 업종, 종목을 받습니다.
5. 상위 20개를 서버1에 보냅니다. 서버1이 run, issue, citation 표에 저장합니다.

## 로컬 실행

Python 3.12가 설치된 Windows PowerShell에서 저장소 루트 기준으로 실행합니다.

```powershell
cd market-server
py -3.12 -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r requirements.txt
.\.venv\Scripts\python.exe -m uvicorn main:app --host 127.0.0.1 --port 8001
```

다른 터미널에서 상태를 확인합니다. `GET /health`는 HTTP 200과 `{"status":"ok"}`를 반환합니다.

```powershell
Invoke-RestMethod http://127.0.0.1:8001/health
```

## 설정

`.env.example`을 `.env`로 복사해서 채웁니다. 토큰은 방향마다 하나씩 두 개이고, 서버1 `application.properties`와 같은 값을 넣습니다.

| 서버4 `.env` | 서버1 설정 | 방향 |
|---|---|---|
| `SERVER1_API_TOKEN` | `market.internal.token` | 서버4 → 서버1 |
| `SERVER4_INBOUND_TOKEN` | `market.server4.token` | 서버1 → 서버4 |

서버1 설정에는 `market.server4.url=http://127.0.0.1:8001`과 `market.gemini.api-key`도 넣습니다. 비어 있으면 서버1이 07:05, 11:55, 16:05 이슈 묶기를 쉽니다.

## 데이터와 자격 증명

- 서버4에서 Fink 내부 DB에 직접 접근하지 않습니다.
- 토큰은 `.env` 로컬 설정으로 전달하고 Git에 등록하지 않습니다. 토큰이 비어 있으면 서버4 문은 늘 닫혀 있습니다(401).
