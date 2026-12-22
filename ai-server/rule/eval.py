import json
from rule.search import search_chunks
import sys

# 정답표 파일 위치 (ai-server 폴더에서 실행하는 기준)
QUESTIONS_FILE = "rule/eval_questions.json"


# 1) 정답표 읽기 (file_name = 채점할 파일)
def read_questions(file_name):
    # 파일을 열고, 다 읽으면 저절로 닫기
    with open(file_name, encoding="utf-8") as file:
        # JSON 글을 파이썬 목록으로 바꿔 돌려주기
        return json.load(file)

# 2) 질문 하나 채점: 1등이 정답인지, 3개 안에 정답이 있는지
def check_one(item):
    # 질문과 가까운 조각 찾기 (기준 점수보다 낮은 것은 이미 빠져 있음)
    chunks = search_chunks(item["question"])
    # 찾은 조항 번호만 꺼내 목록 만들기
    found = [chunk["no"] for chunk in chunks]
    # 엉뚱한 질문이면 (정답이 None)
    if item["answer"] is None:
        # 하나도 안 찾았으면 잘 거른 것
        blocked = len(found) == 0
        return {"first": blocked, "three": blocked, "chunks": chunks}
    # 1등이 정답인지 (찾은 게 없으면 틀림)
    first = len(found) > 0 and found[0] == item["answer"]
    # 찾은 것 안에 정답이 있는지
    three = item["answer"] in found
    # 결과 돌려주기
    return {"first": first, "three": three, "chunks": chunks}

# 점수 한 줄 보여 주기 (맞은 수 / 전체 수, 백분율)
def show_score(name, ok, total):
    # 질문이 하나도 없으면 나눌 수 없으니 없다고만 보여 주기
    if total == 0:
        print(f"{name}  질문 없음")
        return
    # 맞은 수와 백분율 보여 주기
    print(f"{name}  {ok}/{total}  ({round(ok / total * 100)}%)")

def run_all(file_name):
    # 정답표 읽기
    questions = read_questions(file_name)
    # 정답이 있는 법 질문만 모으기
    laws = [item for item in questions if item["answer"] is not None]
    # 정답이 None인 엉뚱한 질문만 모으기
    others = [item for item in questions if item["answer"] is None]

    # 맞은 개수를 셀 칸 세 개 (처음엔 0)
    first_ok = 0
    three_ok = 0
    blocked_ok = 0
    # 틀린 것 모으기 (질문 칸, 채점 결과) 두 개씩 묶어서
    wrong = []

    # 법 질문 하나씩 채점
    for item in laws:
        result = check_one(item)
        # 1등이 맞으면 하나 더하기
        if result["first"]:
            first_ok += 1
        # 3개 안에 있으면 하나 더하기
        if result["three"]:
            three_ok += 1
        # 1등이 틀렸으면 틀린 것에 넣기
        if not result["first"]:
            wrong.append((item, result))

    # 엉뚱한 질문 하나씩 채점
    for item in others:
        result = check_one(item)
        # 다 걸렀으면 하나 더하기
        if result["first"]:
            blocked_ok += 1
        # 못 걸렀으면 틀린 것에 넣기
        else:
            wrong.append((item, result))

    # 성적표 세 줄
    show_score("법 질문 1등 정답", first_ok, len(laws))
    show_score("법 질문 3개 안", three_ok, len(laws))
    show_score("엉뚱한 질문 거르기", blocked_ok, len(others))
    # 한 줄 띄우고 틀린 것 보여 주기
    print()
    print("틀린 것:")
    for item, result in wrong:
        # 찾은 조항과 점수를 "제4조 0.45" 모양 글로 만들기
        found = [f"{chunk['no']} {chunk['score']:.2f}" for chunk in result["chunks"]]
        # 질문, 정답, 찾은 것 한 줄로
        print(f"- {item['question']} | 정답 {item['answer']} | 찾음 {found}")

# 이 파일을 실행하면 채점하기
if __name__ == "__main__":
    # 명령 뒤에 파일 이름을 적었으면 그 파일, 안 적었으면 손으로 쓴 정답표
    file_name = sys.argv[1] if len(sys.argv) > 1 else QUESTIONS_FILE
    # 채점하고 성적표 보기
    run_all(file_name)