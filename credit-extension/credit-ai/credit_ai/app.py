"""HTTP liveness only. Importing this module never opens a database or starts a worker."""

from fastapi import FastAPI

app = FastAPI(title="Fink Credit AI", docs_url=None, redoc_url=None, openapi_url=None)


@app.get("/health")
def health() -> dict[str, str]:
    return {"status": "UP", "service": "credit-ai", "model": "NOT_IMPLEMENTED", "workers": "DISABLED"}
