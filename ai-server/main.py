from fastapi import FastAPI

app = FastAPI(title="regular-project-2 ai-server")


@app.get("/health")
def health():
    """서버가 떠 있는지 확인하는 용도."""
    return {"status": "ok"}


