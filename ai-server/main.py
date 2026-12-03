from fastapi import FastAPI
import uvicorn

app = FastAPI(title="regular-project-2 ai-server")

@app.get("/health")
def health():
    """서버가 떠 있는지 확인하는 용도."""
    return {"status": "ok"}

# 이 파일을 직접 실행했을 때만 아래가 동작한다 (다른 곳에서 import할 땐 안 함)
if __name__ == "__main__":
    # 위에서 만든 app을 8000번 포트로 띄운다
    uvicorn.run(app, host="127.0.0.1", port=8000)

