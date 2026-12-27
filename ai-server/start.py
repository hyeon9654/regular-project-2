import os
from pathlib import Path

import uvicorn
from dotenv import load_dotenv
from fastapi import FastAPI

from controller import router
from explanation.controller import router as explanation_router
from fds.controller import router as fds_router

load_dotenv(Path(__file__).with_name(".env"))

app = FastAPI(title="regular-project-2 ai-server")
app.include_router(router)
app.include_router(fds_router)
app.include_router(explanation_router)


if __name__ == "__main__":
    from worker_supervisor import running_workers

    with running_workers():  # job_worker.py, and the FDS shadow worker when it is switched on
        uvicorn.run(
            app,
            host=os.getenv("AI_HOST", "127.0.0.1"),
            port=int(os.getenv("AI_PORT", "8000")),
        )
