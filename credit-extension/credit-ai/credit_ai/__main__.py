import os

import uvicorn


def main() -> None:
    if os.getenv("CREDIT_AI_WORKERS_AUTOSTART", "false").lower() != "false":
        raise SystemExit("Run the isolated credit_ai.worker explicitly; in-process worker autostart is disabled")
    port = int(os.getenv("CREDIT_AI_PORT", "18000"))
    if port < 1024 or port > 65535 or port in {8000, 8080, 8081, 5432, 6379}:
        raise SystemExit("A dedicated credit-ai port is required")
    uvicorn.run("credit_ai.app:app", host="127.0.0.1", port=port)


if __name__ == "__main__":
    main()
