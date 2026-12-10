def get_health() -> dict[str, str]:
    return {"status": "ok"}


def predict_transfer(request_no: str) -> dict[str, str | None]:
    return {
        "requestNo": request_no,
        "status": "not_evaluated",
        "riskScore": None,
    }


# ONNX로 내보낸 모델을 사용하는 경우의 예시입니다.
# 모델 준비 후 onnxruntime을 설치하고 FastAPI lifespan 시작 시 한 번 호출합니다.
# from pathlib import Path
#
# from onnxruntime import InferenceSession
#
#
# def load_model() -> InferenceSession:
#     model_path = Path(__file__).resolve().parent / "models" / "model.onnx"
#     return InferenceSession(str(model_path), providers=["CPUExecutionProvider"])
