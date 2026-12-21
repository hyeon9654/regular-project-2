import numpy as np
import onnxruntime as ort
from tokenizers import Tokenizer

# 단어장 읽기
tokenizer = Tokenizer.from_file("rule/model/tokenizer.json")
# 512토큰이 넘으면 뒤를 자르기
tokenizer.enable_truncation(512)
# 모델 읽기
session = ort.InferenceSession("rule/model/model.onnx")


# 1) 글을 숫자 384개로 바꾸기
def get_embedding(text):
    # 글을 토큰 번호로 바꾸기
    encoded = tokenizer.encode(text)
    # 번호 목록을 모델이 받는 모양으로 만들기
    ids = np.array([encoded.ids])
    # 모델에 넣기
    result = session.run(None, {
        "input_ids": ids,                        # 토큰 번호
        "attention_mask": np.ones_like(ids),     # 모두 진짜 글자라는 표시 (1)
        "token_type_ids": np.zeros_like(ids),    # 글이 하나라는 표시 (0)
    })
    # 토큰마다 나온 숫자들을 평균 내서 하나로 만들기
    vector = result[0][0].mean(axis=0)
    # 길이를 1로 맞추기
    vector = vector / np.linalg.norm(vector)
    # 파이썬 목록으로 돌려주기
    return vector.tolist()


# 2) 이 파일을 실행하면 결과 보기
if __name__ == "__main__":
    # 질문 하나를 숫자로 바꾸기
    vector = get_embedding("query: 지급정지는 언제 해야 해?")
    # 숫자 개수 보기
    print(len(vector))
    # 앞의 숫자 3개만 보기
    print(vector[:3])