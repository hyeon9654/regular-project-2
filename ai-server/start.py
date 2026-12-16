import os
from contextlib import asynccontextmanager
from pathlib import Path

import uvicorn
from dotenv import load_dotenv
from fastapi import FastAPI

from controller import router
from service import FdsService
from market.controller import router as market_router  # 시황 이슈 묶기 /market/... (옛 서버4)


load_dotenv(Path(__file__).with_name(".env"))

@asynccontextmanager
async def lifespan(app):
    app.state.fds = FdsService.from_environment()
    yield


app = FastAPI(title="regular-project-2 ai-server", lifespan=lifespan)
app.include_router(router)
app.include_router(market_router)


if __name__ == "__main__":
    uvicorn.run(
        app,
        host=os.getenv("AI_HOST", "127.0.0.1"),
        port=int(os.getenv("AI_PORT", "8000")),
    )
