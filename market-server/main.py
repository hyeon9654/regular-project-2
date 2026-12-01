from fastapi import FastAPI

app = FastAPI(title="Fink! market-server")


@app.get("/health")
def health():
    """서버4가 요청에 응답하는지 확인한다."""
    return {"status": "ok"}
