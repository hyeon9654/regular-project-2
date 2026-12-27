# Fink! 서버3 시황 (이슈 묶기, AI 피드백, AI 도우미)

서버3(ai-server)의 `market` 폴더는 서버1이 모은 텔레그램 시황 글을 비슷한 것끼리 묶어 이슈를 만들고, 채점한 예측에 AI 피드백을 쓰고, 직원 질문에 답하는 AI 도우미를 돌립니다. 서버3 작업 일꾼(`job_worker.py`)이 이상거래 탐지와 함께 돌립니다.

시황은 인터넷, DB 계정, 바깥 키가 없습니다. 서버1과는 HTTP 주소 없이 Redis로만 주고받습니다(12-14부터).

## 서버1과 주고받는 길 두 가지

| 길 | 방향 | Redis 키 | 쓰는 곳 |
|---|---|---|---|
| 작업 큐 | 서버1 → 서버3 | `ai:jobs:<종류>:ready` (List), `ai:jobs:<종류>:job:<번호>` (Hash) | 이슈 묶기 `market`, AI 피드백 `market-feedback`, AI 도우미 `market-assistant` |
| 요청과 답 | 서버3 → 서버1 | `ai:market:requests` (List), `ai:market:reply:<요청번호>` (List) | 묶을 글, 임베딩, Gemini 질문, 도구 대화, 피드백 대상, 후속 글 후보, 도구 자료 |

- 작업 큐는 서버3 담당자가 만든 것을 그대로 씁니다. 서버1이 Hash에 `QUEUED`와 보내는 값을 쓰고 List에 번호를 넣으면, `job_worker.py`가 꺼내 일하고 결과를 같은 Hash의 `result`에 씁니다. 오류가 나면 3번까지 다시 하고, 그래도 안 되면 `FAILED`가 됩니다.
- 서버1은 1초마다 결과를 읽어 DB에 저장한 뒤 Hash를 지웁니다. 부탁한 지 1시간이 넘도록 끝나지 않으면(일꾼이 꺼져 있음) 그 회차를 실패로 남기고 지웁니다.
- 요청과 답은 원장 큐와 같은 모양입니다. 서버3이 `{id, type, body, deadline}`을 넣고, 서버1 일꾼 3개가 꺼내 `{status, body}`를 답 자리에 넣습니다(60초 뒤 저절로 지워짐). 서버3은 자료 30초, Gemini 150초까지 기다리고, 답이 없으면 줄에 남은 자기 요청을 빼고 오류로 처리합니다.
- 답의 `status`: 200 성공, 400 보낸 값이 틀림, 429 Gemini 무료 한도 초과(1분 뒤 다시, 3번까지), 500 서버1 오류, 502 Gemini 오류(1분 뒤 다시), 503 서버1에 Gemini 키가 없음.

## 이슈 묶기 (거래일 06:05 ~ 18:05, 10분마다)

1. 서버1이 run 번호를 미리 받아 작업 큐 `market`(번호 `active`)에 `{runId, scheduledFor, submittedAt}`을 넣습니다. 앞 회차가 아직 끝나지 않았으면 넣지 않습니다.
2. 서버1에서 그 회차에 묶을 글을 받습니다 (앞 거래일 같은 시각부터 회차 시각까지 하루치, 월요일이면 금요일부터). 주소만 있거나 20자 미만인 글, 1500자 넘는 브리핑 글은 빼고, 남은 글에서 머리말(증권사·작성자 줄), 인사, 채널 홍보, 출처, 면책 문구, 중국어 원문 줄, 꾸밈 기호를 지웁니다. 같은 증권사 머리말 때문에 다른 소식끼리 가깝게 나오는 것을 줄이려는 것이고, 지운 글은 임베딩과 Gemini 요약에만 쓰고 원문(message) 표는 그대로입니다.
3. 서버3 안에서 ko-sroberta ONNX 모델(`model/ko_sroberta.onnx`, 128토큰, 768차원)로 글을 벡터로 바꾸고 HDBSCAN으로 묶습니다. 인터넷과 키가 필요 없고 글 200개에 약 40초 걸립니다. 모델 폴더에 파일이 없으면 예전처럼 서버1을 거쳐 Gemini 임베딩을 씁니다(90개마다 1분 기다림).
4. 글 수, 최근성, 채널 수로 점수를 매깁니다 (조회수는 넣지 않음). 후보 30개 중 앞 회차 후보와 묶은 글이 절반 이상 겹치는 후보는 앞 회차의 답을 물려받고, 나머지 새 후보만 서버1을 거쳐 Gemini에게 제목, 요약, 업종, 종목, 시장 관련 여부, 같은 소식인 앞 이슈 번호를 한 번에 받습니다. 질문에는 이미 정리한 후보의 번호와 제목도 넣어 새 후보가 그 이슈와 같은 소식인지 고르게 합니다. 새 후보가 없으면 Gemini를 부르지 않습니다. 앞 회차 답은 `job_worker.py`가 켜져 있는 동안만 기억하므로, 다시 켠 뒤 첫 회차는 30개를 모두 묻습니다.
5. 같은 소식으로 표시된 이슈를 앞 이슈에 합치고 점수를 다시 매깁니다. 임베딩이 글 양식(머리말, 말투)을 크게 봐서 같은 소식이 두 묶음으로 갈릴 때가 있어서입니다. Gemini 질문이 실패하면 합치지 않습니다.
6. 시장과 무관한 이슈를 빼고 상위 20개를 작업 큐 결과 칸에 씁니다. 서버1이 미리 받은 run 번호로 run, issue, citation 표에 저장합니다.

## AI 피드백 (거래일 08:40, 늦게 채점된 예측은 09:00~17:30 30분마다)

1. 서버1이 아침 8시 ECOS 값으로 예측을 채점한 뒤, 피드백을 기다리는 예측이 있으면 작업 큐 `market-feedback`에 부탁합니다. 넣는 값과 방식은 이슈 묶기와 같습니다.
2. 서버1에서 채점은 끝났고 피드백이 없는 예측을 받습니다(요청 `feedback-targets`). 예측마다 방향·범위, 근거 글, 근거 이슈(업종 태그, 묶은 글 5개), 실제 등락률과 채점 4줄, 그날 16:05 이슈 10개(16:05 회차가 없으면 빈 목록), 업종 등락률이 들어 있습니다. 대상일 09:00부터 다음 거래일 07:00 앞까지 올라온 글은 요청 `feedback-messages`로 날짜마다 한 번 받습니다.
3. 코드가 번호를 붙인 출처 목록을 만듭니다. 지수(코스피, 코스닥 등락률), 채점(총점), 근거 이슈마다 업종 등락률과 코스피 대비 차이(KRX), 후속 글 후보, 그날 이슈입니다. 후속 글 후보는 근거 이슈의 글과 ONNX 유사도가 0.65 이상인 글을 근거 이슈마다 5개까지 고릅니다(12-15 정답 쌍 241개로 잰 값: 0.65에서 정밀도 0.60, 재현율 0.78, 0.80에서도 정밀도 0.88이라 유사도만으로는 출처를 정하지 않음).
4. 예측마다 서버1을 거쳐 Gemini에게 묻습니다. 피드백 문장마다 출처 번호, 근거 이슈마다 같은 일을 다룬 후속 글 번호(후보 안에서만), 그 글이 움직임의 이유로 말했는지와 그 출처, 이유를 받습니다.
5. 코드가 검사합니다. 출처 번호가 없거나 목록에 없는 문장, 단 출처에 없는 숫자를 쓴 문장(반올림과 10 이하 개수, 직원 예측 범위의 숫자는 허용)이 있으면 문제를 알려 주고 한 번 다시 묻습니다. 그래도 틀린 문장은 빼고, 남은 문장이 2개 미만이면 "자동 피드백을 만들지 못했습니다"로 둡니다.
6. 판정은 코드가 정합니다. 후속 글(`fact`)은 AI가 같은 일이라고 고른 후속 글이 있으면 "후속 글 있음", 없으면 "후속 글 없음"입니다(안 일어났다고 단정하지 않음). 원인 언급(`impact`)은 고른 글 안에 출처가 있을 때만 "원인 언급", AI가 없다고 하면 "언급 없음", 나머지는 "확인 못 함"입니다. AI 이유가 검사에 걸리면 코드가 후속 글 수와 업종 숫자로 이유를 만듭니다.
7. 작업 큐 결과 칸에 씁니다. 서버1이 run("AI 피드백"), prediction.feedback(문장 끝에 `[1,4]` 꼴 출처 번호), evaluation, footnote(출처마다 한 줄), quality(검사 기록) 표에 저장합니다. 설계는 팀 밖 문서 `feedback-sources.md`에 정리했습니다.

## AI 도우미 (직원 웹 T4)

1. 직원 웹이 지금까지 대화를 서버1 `POST /api/staff/market/assistant`로 보내면, 서버1이 초대한 직원인지 확인하고 시황 사용자 번호를 붙여 작업 큐 `market-assistant`에 질문마다 새 번호로 넣습니다.
2. 랭그래프 에이전트가 질문에 맞는 도구를 골라 서버1에서 자료를 받고 답합니다. 도구는 이슈 찾기, 시장 값 보기, 내 예측과 피드백(질문한 직원 것만), 채점 규칙 4개입니다.
3. LLM은 서버1 요청 `chat`을 거쳐 Gemini를 부릅니다. 답과 쓴 도구 이름을 결과 칸에 쓰고, 대화는 저장하지 않습니다. 직원이 기다리므로 다시 하지 않고, 실패하면 답 없이 끝냅니다(서버1이 502).
4. 서버1은 0.5초마다 결과를 보며 150초까지 기다리고, 끝나면 그 질문을 Redis에서 지웁니다.
5. 예측 방향과 범위를 대신 정하지 않고, 종목을 사고팔라는 질문은 거절하도록 시스템 안내에 적었습니다.

## 파일

| 파일 | 하는 일 |
|---|---|
| `controller.py` | 작업 입구 3개. `job_worker.py`가 작업 종류에 맞게 부르면 받은 값을 꺼내 서비스에 넘깁니다: `issues()` 이슈 묶기(`market`), `feedback()` AI 피드백(`market-feedback`), `assistant()` AI 도우미(`market-assistant`, 오류면 다시 하지 않고 답 없음) |
| `issue_service.py` | 글 고르기, HDBSCAN 묶기, 점수, Gemini 요약, 같은 소식 합치기, 결과 만들기 |
| `text_cleaner.py` | 임베딩 전에 글에서 머리말, 출처, 면책 문구, 꾸밈 기호 지우기 |
| `embedder.py` | 글을 벡터로 바꾸기 (ONNX 모델, 모델 파일이 없으면 서버1 Gemini 임베딩) |
| `model/` | 임베딩 모델 파일을 두는 곳 (`ko_sroberta.onnx`, `tokenizer.json`, `tokenizer_config.json`, Git에는 올리지 않음) |
| `feedback_service.py` | AI 피드백 출처 목록(후속 글 찾기, 업종 숫자), 질문 만들기, 출처 번호와 숫자 검사, 결과 만들기 |
| `assistant_service.py` | AI 도우미 랭그래프 에이전트와 도구 4개 |
| `server1_client.py` | 서버1에 Redis로 묻기 (요청과 답) |
| `config.py` | `ai-server/.env`의 `AI_JOBS_REDIS_URL`, `MARKET_EMBEDDING_DIR` 읽기 |
| `requirements.txt` | 시황에 더 필요한 라이브러리 (numpy, scikit-learn, onnxruntime, tokenizers, langgraph, langchain-core) |

같은 소식 합치기 시험은 `ai-server/test_issue_merge.py`, 머리말 지우기 시험은 `ai-server/test_text_cleaner.py`, 임베딩 시험은 `ai-server/test_embedder.py`, AI 피드백 출처 시험은 `ai-server/test_feedback_sources.py`, 작업 입구 시험은 `ai-server/test_market_controller.py`입니다 (`ai-server` 폴더에서 `python -m unittest test_market_controller test_issue_merge test_text_cleaner test_embedder test_feedback_sources -v`, Gemini·Redis 없이 돕니다. 모델 파일이 없으면 ONNX 시험 2개는 건너뜁니다).

서버3 `job_worker.py`가 작업 큐 `market`(일꾼 1개), `market-feedback`(1개), `market-assistant`(2개)를 돌리고, 꺼낸 일은 `controller.py`로 넘깁니다. `ai-server/requirements.txt`가 `-r market/requirements.txt`로 시황 라이브러리를 함께 설치합니다(Redis 라이브러리는 `ai-server/requirements.txt`에 있음).

## 로컬 실행

Python 3.12가 설치된 Windows PowerShell에서 저장소 루트 기준으로 실행합니다. Redis가 먼저 켜져 있어야 합니다.

```powershell
cd ai-server
py -3.12 -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r requirements.txt
.\.venv\Scripts\python.exe job_worker.py
```

`start.py`로 서버3을 켜면 `job_worker.py`도 함께 켜지므로 마지막 줄은 따로 실행하지 않아도 됩니다.

Python 3.15로 만든 가상환경에는 onnxruntime이 설치되지 않습니다(12-14 기준 설치 파일 없음). 3.12로 만듭니다.

### 임베딩 모델 파일

모델 파일은 440MB라 Git에 올리지 않습니다. 코랩 노트북(시황임베딩ONNX.ipynb, `jhgan/ko-sroberta-multitask`를 CPU 런타임에서 ONNX로 내보냄)이 만든 `market_embedding.zip`을 받아 아래 세 파일을 `ai-server/market/model/`에 풉니다. 다른 폴더에 두려면 `ai-server/.env`에 `MARKET_EMBEDDING_DIR`로 그 폴더를 적습니다.

| 파일 | 크기 | 하는 일 |
|---|---|---|
| `ko_sroberta.onnx` | 440MB | 토큰 번호를 넣으면 길이 1인 768차원 벡터가 나옴 (평균 풀링 포함) |
| `tokenizer.json` | 0.75MB | 글을 토큰 번호로 자르는 규칙 |
| `tokenizer_config.json` | 1KB | 채움 토큰 `[PAD]` |

12-14 확인: PyTorch 모델과 코사인 0.999999, 정답 쌍 241개(12-03, 12-11 글)에서 묶음 F1 0.793으로 Gemini 임베딩(0.779)과 비슷하거나 조금 낫습니다.

## 설정

`ai-server/.env`에 Redis 주소 하나를 넣습니다. 서버1 `application.properties`의 `ai.jobs.redis.url`과 같은 Redis입니다. 다른 컴퓨터의 Redis면 `rediss://`(암호화)만 됩니다.

| 서버3 `ai-server/.env` | 서버1 설정 |
|---|---|
| `AI_JOBS_REDIS_URL` | `ai.jobs.redis.url` |
| `MARKET_EMBEDDING_DIR` (넣지 않아도 됨, 기본 `ai-server/market/model`) | 없음 |

서버1 설정이 비어 있으면 서버1이 06:05 ~ 18:05 10분마다 이슈 묶기와 08:40 AI 피드백을 쉬고, AI 도우미는 503을 돌려줍니다. 서버1에는 `market.gemini.api-key`도 넣어야 Gemini 요청에 답합니다(없으면 503). 12-14에 HTTP 연결 설정(`market.internal.token`, `market.server3.url`, `market.server3.token`, `market/.env`의 `SERVER1_API_URL`, `SERVER1_API_TOKEN`, `MARKET_INBOUND_TOKEN`)을 뺐습니다. 넣어 둔 값은 지워도 됩니다.

## 데이터와 자격 증명

- 시황은 Fink 내부 DB에 직접 접근하지 않습니다.
- Gemini에는 공개 시황 글과 시장 값, 직원이 쓴 예측 글과 질문만 갑니다. 사번과 이름은 보내지 않습니다. 무료 등급은 보낸 글이 Google 서비스 개선에 쓰일 수 있습니다.
- Redis 주소는 `ai-server/.env` 로컬 설정으로 전달하고 Git에 등록하지 않습니다.
