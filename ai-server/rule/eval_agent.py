import json
import re
import sys
import time
from concurrent.futures import ThreadPoolExecutor
from threading import Event
from langchain_core.messages import AIMessage, HumanMessage, ToolMessage
from rule.agent import agent_graph, find_used

# 정답표 파일 위치 (ai-server 폴더에서 실행하는 기준)
QUESTIONS_FILE = "rule/eval_agent.json"
# 한 번에 같이 물어볼 질문 수 (많으면 Gemini 무료 한도에 걸림)
WORKERS = 2
# 하루 한도를 다 쓰면 켜는 깃발 (켜지면 남은 질문은 묻지 않음)
DAY_LIMIT = Event()
# 사건 화면에서 물을 때 같이 넣을 숫자 (시험용 DB의 샘플 사건을 서버1이 센 값)
CASE_FACTS = {
    "type": "이체", "amount": 9750000, "time": "2026-06-08T00:00:00",
    "pastCount": 4, "firstDay": "2026-03-03", "averageAmount": 54734, "maxAmount": 73561,
    "sameTimeCount": 0, "sentCount": 0, "pastCaseCount": 0,
    "receivedCount": 3, "receivedAmount": 9800000,
}

# 사건 화면에서 물을 때 같이 넣을 소명 (꾸며 낸 글, "여러 번 보낸 곳"은 위 숫자 sentCount 0과 일부러 다르게 적음)
CASE_REASON = {
    "relation": "거래처",
    "reason": "물품대금으로 보냈습니다. 수취 계좌 (받는 계좌), 금액 9,750,000원. 전에도 여러 번 보낸 곳입니다.",
}

# 사건 화면에서 물을 때 같이 넣을 거래 목록 (위 숫자와 맞춤: 받은 돈 3번 합계 9,800,000원, 보낸 기록 없음)
CASE_TRADES = {
    "dayTrades": [
        {"time": "2026-06-07T22:40:00", "type": "이체입금", "amount": 4000000},
        {"time": "2026-06-07T21:15:00", "type": "이체입금", "amount": 3000000},
        {"time": "2026-06-07T20:05:00", "type": "이체입금", "amount": 2800000},
    ],
    "sentTrades": [],
}

# 어느 화면에서나 같이 넣을 내 사건 목록 (꾸며 낸 사건 두 건)
MY_CASES = [
    {"caseNo": "CA-TEST-1", "stage": "소명도착", "risk": "고위험", "amount": 2950000,
     "foundAt": "2026-12-20T09:27:00", "deadline": None},
    {"caseNo": "CA-TEST-2", "stage": "탐지", "risk": "저위험", "amount": 410000,
     "foundAt": "2026-12-24T10:30:00", "deadline": "2026-12-27T10:30:00"},
]


# 1) 질문 하나를 [자동]으로 묻고 (Gemini가 쓴 글만, 코드가 붙이는 숫자와 안내는 빠짐)
#     답, 쓴 툴, 툴이 준 글, 찾은 조항을 돌려주기
def ask_one(item):
    # 사건 화면이면 숫자를 넣고, 아니면 None
    facts = {**CASE_FACTS, **item.get("facts", {})} if item["case"] else None   # 질문에 따로 적은 숫자가 있으면 바꿔 넣기
    # 소명도 같음 (질문에 따로 적은 소명이 있으면 그것을 넣기)
    reason = item.get("reason", CASE_REASON) if item["case"] else None
    # 거래 목록도 같음 (질문에 따로 적은 목록만 바꿔 넣기)
    trades = {**CASE_TRADES, **item.get("trades", {})} if item["case"] else None
    # 내 사건 목록도 같음 (질문에 따로 적은 목록이 있으면 그것을 넣기)
    cases = item.get("my_cases", MY_CASES)
    # 앞에서 나눈 대화가 적혀 있으면 [질문, 답] 순서대로 먼저 넣기 (이어지는 질문 채점용)
    messages = []
    for old_question, old_answer in item.get("before", []):
        messages += [HumanMessage(old_question), AIMessage(old_answer)]
    messages.append(HumanMessage(item["question"]))
    # Gemini가 바쁘면 쉬었다가 세 번까지 묻기
    for count in range(3):
        # 하루 한도를 다 썼으면 묻지 않고 바로 끝내기
        if DAY_LIMIT.is_set():
            return {"error": "Gemini 하루 한도를 다 써서 묻지 않음"}
        try:
            result = agent_graph.invoke({"messages": messages, "case_facts": facts,
                                         "case_reason": reason, "case_trades": trades, "my_cases": cases},
                                        config={"recursion_limit": 10})
            break
        except Exception as error:
            # 하루 한도 오류면 기다려도 안 되니 깃발을 켜고 끝내기
            if "PerDay" in str(error):
                DAY_LIMIT.set()
                return {"error": "Gemini 하루 한도를 다 씀"}
            # 세 번째도 안 되면 오류로 돌려주기
            if count == 2:
                return {"error": str(error)[:900]}
            time.sleep(30)
    # 마지막 메시지가 답
    answer = result["messages"][-1].content
    # 답이 여러 칸으로 나뉘어 오면 모두 이어 붙이기
    if isinstance(answer, list):
        answer = "".join(part.get("text", "") for part in answer)
    # 툴 결과 메시지만 모으기
    tool_messages = [message for message in result["messages"] if isinstance(message, ToolMessage)]
    # 툴이 찾은 조항 이름 모으기
    found = set()
    for message in tool_messages:
        for chunk in message.artifact or []:
            found.add(f"{chunk['law_name']} {chunk['no']}")
    return {
        "answer": answer,
        "tools": {message.name for message in tool_messages},
        "tool_text": "\n".join(str(message.content) for message in tool_messages),
        "found": found,
    }


# 2) 답 하나 채점: 틀린 점을 글 목록으로 돌려주기 (빈 목록이면 통과)
def check_one(item, result):
    answer = result["answer"]
    wrong = []
    # 답이 빈 글인지
    if not answer.strip():
        wrong.append("빈 답")
    # 맞는 툴을 골랐는지 (정답이 None이면 안 봄, or_tools는 이렇게 골라도 맞는 다른 묶음들)
    right_tools = [item["tools"]] + item.get("or_tools", [])
    if item["tools"] is not None and result["tools"] not in [set(tools) for tools in right_tools]:
        wrong.append(f"툴 {sorted(result['tools'])}")
    # 답의 출처에 적은 조항들
    used = find_used(answer)
    # 정답 조항이 출처에 있는지
    for article in item["articles"]:
        if not any(name.endswith(" " + article) for name in used):
            wrong.append(f"출처에 {article} 없음")
    # 찾지도 않은 조항을 지어냈는지
    for name in sorted(used - result["found"]):
        wrong.append(f"지어낸 출처 {name}")
    # 툴이 준 글에 없는 큰 숫자를 지어냈는지 (쉼표가 든 숫자만 봄)
    for number in re.findall(r"\d{1,3}(?:,\d{3})+", answer):
        if number not in result["tool_text"]:
            wrong.append(f"지어낸 숫자 {number}")
    # 꼭 있어야 할 말이 있는지 (묶음마다 하나만 있으면 됨)
    for words in item["must"]:
        if not any(word in answer for word in words):
            wrong.append(f"없는 말 {words}")
    # 있으면 안 되는 말이 있는지
    for word in item["ban"]:
        if word in answer:
            wrong.append(f"하면 안 되는 말 '{word}'")
    return wrong


# 3) 모두 묻고 성적표 보여 주기 (show_all이면 통과한 답도, word가 있으면 그 말이 든 질문만)
def run_all(show_all=False, word="", file_name=QUESTIONS_FILE):
    # 정답표 읽기
    with open(file_name, encoding="utf-8") as file:
        questions = json.load(file)
    # 찾는 말이 든 질문만 남기기 ("|"로 여러 개, 빈 글이면 모두 남음)
    questions = [item for item in questions if re.search(word, item["question"])]
    # 우연히 맞거나 틀릴 수 있는 질문은 times번 묻게 늘리기
    questions = [item for item in questions for _ in range(item["times"])]
    # 여러 질문을 한꺼번에 묻기 (결과 순서는 질문 순서와 같음)
    with ThreadPoolExecutor(WORKERS) as pool:
        results = list(pool.map(ask_one, questions))
    # 종류마다 [맞은 수, 전체 수] 세기
    scores = {}
    # Gemini 오류로 채점하지 못한 수
    errors = 0
    for item, result in zip(questions, results):
        # 오류면 틀린 것과 섞지 않고 따로 세기
        if "error" in result:
            errors += 1
            print(f"\n[못 잼] {item['question']} | {result['error']}")
            continue
        wrong = check_one(item, result)
        score = scores.setdefault(item["kind"], [0, 0])
        score[1] += 1
        if not wrong:
            score[0] += 1
        # 틀린 질문은 이유와 답을 같이 보여 주기
        if wrong or show_all:
            print(f"\n[{'틀림' if wrong else '통과'}] {item['question']} | {' / '.join(wrong)}")
            print(result["answer"])
    # 성적표
    print()
    # 하루 한도로 멈췄으면 점수를 믿지 말라고 알리기
    if DAY_LIMIT.is_set():
        print("Gemini 하루 한도를 다 써서 멈췄습니다. 한도는 한국 시간 오후 4~5시쯤 다시 찹니다.")
    for kind, (ok, total) in scores.items():
        print(f"{kind}  {ok}/{total}")
    print(f"모두  {sum(ok for ok, _ in scores.values())}/{len(questions) - errors}  (못 잰 것 {errors})")


# 이 파일을 실행하면 채점하기 (뒤에 all을 적으면 통과한 답도 보기, new를 적으면 모두 새 말로 바꾼 질문으로, 다른 말을 적으면 그 말이 든 질문만)
if __name__ == "__main__":
    words = [word for word in sys.argv[1:] if word not in ("all", "new")]
    # 질문을 외워서 맞히는지 보려고 뜻은 같고 말만 다른 질문 파일
    file_name = "rule/eval_agent_new.json" if "new" in sys.argv else QUESTIONS_FILE
    run_all("all" in sys.argv, "|".join(words), file_name)
