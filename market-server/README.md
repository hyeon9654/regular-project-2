# Fink! 서버4 시황 서버

서버4인 market-server는 외부 시장 데이터를 수집하고 시황을 분석하는 역할을 맡습니다. 서버3인 ai-server는 Fink 내부 데이터를 바탕으로 이상거래 탐지 등 내부 분석을 담당합니다. 현재 서버4에는 기본 FastAPI 애플리케이션과 상태 확인 API가 있습니다.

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

## 데이터와 자격 증명

- 서버4에서 Fink 내부 DB에 직접 접근하지 않습니다.
- 외부 데이터 API 키와 토큰은 환경 변수 등 로컬 설정으로 전달하고 Git에 등록하지 않습니다.
