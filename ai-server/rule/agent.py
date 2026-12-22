import os
from typing import Annotated

from dotenv import load_dotenv
from langchain_google_genai import ChatGoogleGenerativeAI
from langchain_core.tools import tool
from rule.search import search_chunks
from langchain_core.messages import SystemMessage
from langgraph.graph import StateGraph, MessagesState, START
from langgraph.prebuilt import ToolNode, tools_condition, InjectedState
from langchain_core.messages import SystemMessage, HumanMessage, ToolMessage
import re

# 찾은 조항들을 Gemini가 읽을 글 하나로 이어 붙이기 (두 도구가 같이 씀)
def make_text(chunks):
    # 돌려줄 글을 담을 빈 문자열
    text = ""
    # 찾은 조항을 하나씩 보기
    for chunk in chunks:
        # [문서 이름 조항 번호(제목)] 다음 줄에 조항 전체 글을 이어 붙이기
        text += f"[{chunk['law_name']} {chunk['no']}({chunk['title']})]\n{chunk['full_text']}\n\n"
    # 이어 붙인 글 돌려주기
    return text

# 사건 비교 숫자를 Gemini가 읽을 글로 바꾸기
def make_case_text(facts):
    # "2026-06-08T00:00:00"에서 앞 16글자만 쓰고 T는 빈칸으로 바꾸기
    time = facts["time"][:16].replace("T", " ")
    # 고위험이 된 이유는 모델이 알려 주지 않는다고 맨 앞에 적기 (숫자를 그 이유로 단정하지 않게)
    text = "이 거래가 고위험이나 저위험이 된 이유: 알 수 없음 (탐지 모델이 점수만 주고 이유는 알려 주지 않음)\n"
    text += "아래는 직원이 판단과 보고서의 근거로 쓸 수 있는 사실\n"
    # 이번 거래 (:, 는 숫자에 쉼표를 넣어 줌 9750000 → 9,750,000)
    text += f"이번 거래: {facts['type']} {facts['amount']:,}원, {time}\n"
    # 비교할 지난 거래가 없으면 없다고 적기
    if facts["pastCount"] == 0:
        text += "최근 6개월 안에 비교할 지난 거래가 없음\n"
    # 있으면 비교한 숫자 적기
    else:
        # 이번 금액이 평균의 몇 배인지 (소수 첫째 자리까지)
        times = round(facts["amount"] / facts["averageAmount"], 1)
        text += f"최근 6개월 {facts['type']} {facts['pastCount']}건과 비교함 (가장 오래된 거래 {facts['firstDay']})\n"
        text += f"지난 거래 평균 {facts['averageAmount']:,}원, 최대 {facts['maxAmount']:,}원, 이번 금액은 평균의 {times}배\n"
        text += f"비슷한 시간대에 한 지난 거래: {facts['sameTimeCount']}건\n"
    # 이체일 때만 받는 계좌로 보낸 횟수 적기 (입금, 출금이면 None)
    if facts["sentCount"] is not None:
        text += f"최근 6개월 안에 이 받는 계좌로 보낸 횟수: {facts['sentCount']}번\n"
    # 24시간 안에 받은 돈 적기
    text += f"이번 거래 전 24시간 안에 받은 돈: {facts['receivedCount']}번, 합계 {facts['receivedAmount']:,}원\n"
    # 전에 탐지된 횟수 적기
    text += f"이번 사건 말고 이 계좌가 전에 탐지된 횟수(기간 제한 없이 모두 셈): {facts['pastCaseCount']}번\n"
    # 다 만든 글 돌려주기
    return text

# 1) 법령 찾기 도구 (Gemini가 필요할 때 부름)
@tool(response_format="content_and_artifact") # 돌려준 두 값 중 첫째는 Gemini에게, 둘째는 ToolMessage.artifact에 담아 우리만 씀
def search_rule(question: str):          # 질문 글 하나를 받음 (타입 str을 꼭 적기: LLM이 무엇을 넣을지 이걸 보고 앎)
    """보이스피싱 관련 법령(통신사기피해환급법)을 찾을 때 사용합니다. 사기 신고, 계좌 지급정지, 피해 환급, 이의제기, 사기이용계좌, 대출이나 적금 해지 때 본인 확인 의무, 벌칙과 과태료를 물으면 씁니다."""
    # 법령에서 질문과 가까운 조항 찾기
    chunks = search_chunks(question)
    # 찾은 조항이 없으면 없다고 알려 주기
    if not chunks:
        return "관련 조항을 찾지 못했습니다.", []
    # 이어 붙인 글과 조항 목록 돌려주기
    return make_text(chunks), chunks

# 2) 가이드북 찾기 도구 (Gemini가 필요할 때 부름)
@tool(response_format="content_and_artifact") # search_rule과 같은 모양으로 돌려줌
def search_guide(question: str):          # 질문 글 하나를 받음
    """은행 일반 업무 가이드북을 찾을 때 사용합니다. 예금과 적금, 대출, 카드, 환전과 해외 송금, 통장 분실, 비밀번호, 모바일 앱, 자동이체, 상속, 증명서, 연금,
    직원의 휴가, 교육, 출장비, 발령, 그리고 우리 은행이 이상거래로 멈추거나 동결한 거래의 소명 요청, 보고서, 결재, 해제를 물으면 씁니다."""
    # 가이드북에서 질문과 가까운 조항 찾기 (True = 가이드북)
    chunks = search_chunks(question, True)
    # 찾은 조항이 없으면 없다고 알려 주기
    if not chunks:
        return "관련 조항을 찾지 못했습니다.", []
    # 이어 붙인 글과 조항 목록 돌려주기
    return make_text(chunks), chunks

# 그래프가 들고 다니는 상태 (대화 목록 messages에 사건 숫자 한 칸을 더함)
class AskState(MessagesState):
    # 서버1이 세어 준 사건 비교 숫자 (사건 화면이 아니면 None)
    case_facts: dict | None

# 3) 거래 조사 도구 (Gemini가 필요할 때 부름)
@tool(response_format="content_and_artifact") # 다른 두 도구와 같은 모양으로 돌려줌
def check_case(facts: Annotated[dict | None, InjectedState("case_facts")]):   # 상태의 case_facts 칸을 그래프가 넣어 줌
    """직원이 지금 보고 있는 사건의 거래를 같은 계좌의 지난 거래와 비교할 때 사용합니다. 이 거래가 평소와 다른지, 금액이 큰지, 처음 보내는 계좌인지, 직전에 돈을 받았는지, 전에 탐지된 적이 있는지 물으면 씁니다."""
    # 사건 숫자가 없으면 (사건 화면이 아니면) 안내하기
    if facts is None:
        return "지금 보고 있는 사건이 없습니다. 사건 화면을 열고 다시 물어 주세요.", []
    # 숫자를 글로 바꿔 돌려주기 (찾은 조항은 없으니 빈 목록)
    return make_case_text(facts), []

# .env 파일에 적은 값 읽어 두기
load_dotenv(".env")

# 2) Gemini 모델 설정
LLM = ChatGoogleGenerativeAI(                      # 파이썬에서 Gemini를 부르는 도구
    model="gemini-3.5-flash-lite",                 # 쓸 모델
    google_api_key=os.getenv("GEMINI_API_KEY"),    # .env에 넣은 키 꺼내기
    temperature=0.0,                               # 0 이면 매번 가장 확실한 말만 고름 (지어내기 줄임)
    timeout=20,                                    # 한 번 부를 때 20초까지만 기다림
    max_retries=2                                  # 두번만 부르고 다시 하지 않음
)
# Gemini가 쓸 수 있는 도구 목록 (나중에 CR 도구를 여기에 더함)
tools = [search_rule, search_guide, check_case]
# Gemini에게 "이런 도구들이 있어"라고 알려 둔 모델 만들기
LLM_WITH_TOOLS = LLM.bind_tools(tools)

# 3) agent 칸: 규칙과 지금까지의 대화를 Gemini에 보내고 다음 행동을 받기
def agent_node(state):                        # state = 그래프가 넘겨주는 지금 상태 (대화 목록이 들어 있음)
    # Gemini가 지킬 규칙 만들기
    sys_msg = SystemMessage(content="""너는 은행 직원을 돕는 업무 규정 도우미다.
1. 답하기 전에 질문이 법률인지 업무인지 먼저 정하고, 맞는 도구로 찾는다.
    - 보이스피싱, 사기 계좌, 지급정지, 피해 환급, 본인 확인 의무, 처벌은 search_rule
    - 예금, 대출, 카드, 환전, 분실, 앱, 휴가, 출장 같은 은행 업무와, 이체하다가 이상거래로 멈추거나 동결된 거래의 소명, 보고서, 결재, 해제는 search_guide
    - 도구를 부르기 전에 질문에 들어 있는 일을 모두 센다. 한 질문에 사기와 은행 업무가 같이 있으면 search_rule과 search_guide를 한 번에 둘 다 부른다.
    - 보고 있는 거래가 평소와 다른지, 사기인지, 해제해도 되는지 물으면 check_case를 부른다. 이때는 조항이 없어도 '관련 조항을 찾지 못했습니다'라고 하지 않고 거래를 비교한 결과로 답한다. 
    (예: 보이스피싱을 당했고 카드도 잃어버렸다 → search_rule에는 보이스피싱 피해 지급정지 신청, search_guide에는 카드 분실 신고) 답에는 센 일을 하나도 빠뜨리지 않고, 사기에 대한 답을 먼저 쓴 다음 은행 업무에 대한 답을 쓴다. 한쪽 답이 조항에 없으면 그쪽은 조항을 찾지 못했다고 적는다.
2. 도구가 찾아 준 조항에 있는 내용만으로 답한다. 추측하거나 지어내지 않는다. 질문과 상관없는 조항은 무시한다. 첫 줄에 물어본 것의 답을 쉬운 말 한두 문장으로 먼저 쓴다. 그다음 직원이 할 일이나 조건을 번호로 짧게 적는다.
조항 문장을 통째로 옮기지 않고 쉽게 풀어 쓰되, 지급정지나 소명 같은 법률 용어와 기간, 숫자는 바꾸지 않는다.
풀어 쓸 때도 조항에 없는 이유, 방법, 예시는 덧붙이지 않는다. 조건이 여러 개면 하나만 맞으면 되는지, 모두 맞아야 하는지 꼭 적는다.
3. 은행 일과 상관없는 질문이거나, 오늘 환율이나 지금 금리처럼 물어본 값이 조항에 없으면 '관련 조항을 찾지 못했습니다'라고만 답한다. 이때는 비슷한 내용이나 출처를 적지 않는다.
4. 답 끝에 근거로 쓴 문서 이름과 조항 번호를 적는다. 쓰지 않은 조항은 적지 않는다. (예: 출처 : 통신사기피해환급법 제4조)
5. 굵게(**), 제목(#) 같은 마크다운 기호를 쓰지 않고 일반 글로 쓴다. 목록은 1. 2. 처럼 번호만 붙인다.
6. check_case로 답할 때는 이렇게 쓴다.
    - 도구가 준 숫자만 쓰고 새로 계산하지 않는다. 최근 6개월 거래 몇 건과 비교했는지 꼭 적는다. 5건보다 적으면 '비교할 거래가 적어 참고만 하세요'라고 적는다.
    - 사기인지, 해제할지, 동결할지 정하지 않는다. 평소와 다른 점만 알려 주고 끝에 '판단은 소명과 서류를 함께 보고 하세요'라고 적는다.
    - 숫자는 조항이 아니므로 출처를 적지 않는다. 조항도 같이 썼을 때만 그 조항의 출처를 적는다.
""")   # "이건 지침이다"라고 표시한 메시지
    # 규칙을 맨 앞에 두고 지금까지 쌓인 대화를 붙여 Gemini에게 보내기
    response = LLM_WITH_TOOLS.invoke([sys_msg] + state["messages"])
    # Gemini의 대답을 대화 목록에 더하라고 돌려주기
    return {"messages": [response]}

# 4) 그래프 조립: 칸(노드)을 만들고 화살표(엣지)로 잇기
workFlow = StateGraph(AskState)                       # 대화 목록(messages)을 상태로 들고 다니는 그래프
workFlow.add_node("agent", agent_node)                      # 'agent' 칸 = Gemini에게 묻는 일 (조각 2)
workFlow.add_node("tools", ToolNode(tools))                 # ToolNode: 도구 요청을 보고 그 도구를 실행해 결과를 대화에 붙이는 칸
workFlow.add_edge(START, "agent")                           # 시작하면 먼저 'agent'로
workFlow.add_conditional_edges("agent", tools_condition)    # tools_condition: 도구 요청이 있으면 'tools'로, 없으면 끝으로
workFlow.add_edge("tools", "agent")                         # 도구를 실행한 뒤에는 다시 'agent'로
# 조립한 그래프를 실행할 수 있는 모양으로 만들기
agent_graph = workFlow.compile()

# 답의 출처 줄에서 Gemini가 쓴 조항 이름 찾기
def find_used(answer):
    # 쓴 조항 이름을 담을 곳
    names = set()
    # 지금 읽고 있는 문서 이름
    law_name = ""
    # 답을 한 줄씩 보기
    for line in answer.split("\n"):
        # 출처 줄이 아니면 건너뛰기
        if "출처" not in line:
            continue
        # 문서 이름과 조항 번호를 앞에서부터 차례로 꺼내기 (예: 제4조, 제2조의5)
        for word in re.findall(r"통신사기피해환급법|신입 직원 가이드북 예시|제\d+조(?:의\d+)?", line):
            # 조항 번호면 앞에서 본 문서 이름을 붙여 담기
            if word.startswith("제"):
                names.add(f"{law_name} {word}")
            # 문서 이름이면 기억해 두기
            else:
                law_name = word
    # 쓴 조항 이름들 돌려주기
    return names

# Gemini가 지킬 규칙 (직원이 문서를 골라 주므로 도구 고르는 규칙은 없음)
RULES = """너는 은행 직원을 돕는 업무 규정 도우미다.
1. 함께 준 조항에 있는 내용만으로 답한다. 추측하거나 지어내지 않는다. 질문과 상관없는 조항은 무시한다.
2. 첫 줄에 물어본 것의 답을 쉬운 말 한두 문장으로 먼저 쓴다. 그다음 직원이 할 일이나 조건을 번호로 짧게 적는다.
조항 문장을 통째로 옮기지 않고 쉽게 풀어 쓰되, 지급정지나 소명 같은 법률 용어와 기간, 숫자는 바꾸지 않는다.
풀어 쓸 때도 조항에 없는 이유, 방법, 예시는 덧붙이지 않는다. 조건이 여러 개면 하나만 맞으면 되는지, 모두 맞아야 하는지 꼭 적는다.
3. 은행 일과 상관없는 질문이거나, 오늘 환율이나 지금 금리처럼 물어본 값이 조항에 없으면 '관련 조항을 찾지 못했습니다'라고만 답한다. 이때는 비슷한 내용이나 출처를 적지 않는다.
4. 답 끝에 근거로 쓴 문서 이름과 조항 번호를 적는다. 쓰지 않은 조항은 적지 않는다. (예: 출처 : 통신사기피해환급법 제4조)
5. 굵게(**), 제목(#) 같은 마크다운 기호를 쓰지 않고 일반 글로 쓴다. 목록은 1. 2. 처럼 번호만 붙인다.
"""

# 고른 툴로 조항을 찾아 Gemini에게 한 번만 묻기 (kind: LAW = 법률, GUIDE = 은행 업무)
def find_answer(question, kind):
    # 은행 업무를 골랐으면 가이드북 툴 쓰기
    if kind == "GUIDE":
        tool_func = search_guide.func
    # 법률을 골랐으면 법령 툴 쓰기
    else:
        tool_func = search_rule.func
    # 고른 툴로 찾기 (조항을 이어 붙인 글, 조항 목록을 받음)
    text, chunks = tool_func(question)
    # 찾은 조항이 없으면 Gemini를 부르지 않고 끝내기 (text에 "찾지 못했습니다"가 들어 있음)
    if not chunks:
        return text, []
    # 조항 글 뒤에 질문을 붙이기
    text = f"{text}질문: {question}"
    # 규칙과 글을 Gemini에게 보내고 답 받기
    answer = LLM.invoke([SystemMessage(RULES), HumanMessage(text)]).content
    # 답이 여러 칸으로 나뉘어 오면 모두 이어 붙이기
    if isinstance(answer, list):
        answer = "".join(part.get("text", "") for part in answer)
    # 답 글과 찾은 조항 돌려주기
    return answer, chunks

# Gemini가 툴을 스스로 골라 답하기 (자동 버튼, 에이전트)
def auto_answer(question, case_facts=None):
    # 질문을 대화 목록에 넣고 그래프 시작 (agent ↔ tools는 최대 10번까지만)
    result = agent_graph.invoke({"messages": [HumanMessage(question)], "case_facts": case_facts},
                                config={"recursion_limit": 10})
    # 대화 목록의 마지막 메시지 = Gemini의 최종 답
    answer = result["messages"][-1].content
    # 답이 여러 칸으로 나뉘어 오면 모두 이어 붙이기
    if isinstance(answer, list):
        answer = "".join(part.get("text", "") for part in answer)
    # 툴이 찾은 조항을 모을 빈 목록
    chunks = []
    # 대화 목록을 처음부터 하나씩 보기
    for message in result["messages"]:
        # 툴 결과면 붙어 있는 조항들을 더하기 (없으면 빈 목록)
        if isinstance(message, ToolMessage):
            chunks += message.artifact or []
    # 답 글과 찾은 조항 돌려주기 (find_answer와 같은 모양)
    return answer, chunks

# 5) 버튼에 맞는 방법으로 답을 받고, 답에 쓴 조항만 골라 돌려주기 (kind를 안 주면 자동)
def rag_agent(question, kind="AUTO", case_facts=None):
    # 자동이면 Gemini가 툴을 고르기
    if kind == "AUTO":
        answer, chunks = auto_answer(question, case_facts)
    # 법률이나 은행 업무면 고른 툴로 바로 답하기
    else:
        answer, chunks = find_answer(question, kind)
    # 굵게 표시(**)를 지우기 (지침 5번을 Gemini가 어길 때를 대비, 직원 웹은 글을 그대로 보여 줌)
    answer = answer.replace("**", "")
    # Gemini가 출처에 적은 조항 이름들
    names = find_used(answer)
    # 근거 조항 목록 (서버1에 보낼 laws)
    laws = []
    # 넣은 조항 이름 (같은 조항을 한 번만 넣으려고)
    used = set()
    # 찾은 조항을 하나씩 보기
    for chunk in chunks:
        # 법 이름과 조항 번호로 이름 만들기
        name = f"{chunk['law_name']} {chunk['no']}"
        # 이미 넣었거나 답에 쓰지 않은 조항이면 건너뛰기
        if name in used or name not in names:
            continue
        # 넣었다고 적어 두기
        used.add(name)
        # 서버1이 받을 이름으로 바꿔 담기
        laws.append({
            "lawName": chunk["law_name"],        # 법 이름
            "articleNo": chunk["no"],            # 조항 번호
            "title": chunk["title"],             # 조항 제목
            "text": chunk["full_text"],          # 조항 전체 글
            "lawDate": chunk["law_date"],        # 시행일
            "score": round(chunk["score"], 2),   # 유사도 (소수 둘째 자리까지)
        })
    # 답 글과 근거 조항 목록을 같이 돌려주기
    return {"answer": answer, "laws": laws}


# 6) 이 파일을 실행하면 질문 두 개로 시험해 보기
if __name__ == "__main__":
    # 법 질문 하나, 엉뚱한 질문 하나
    for question in ["지급정지는 언제 해야 해?", "오늘 점심 메뉴 추천해 줘"]:
        # 질문 보기
        print("질문:", question)
        # 질문을 넣어 결과 받기
        result = rag_agent(question)
        # 답 보기
        print("답:", result["answer"])
        # 근거 조항을 하나씩 보기
        for law in result["laws"]:
            print("근거:", law["lawName"], law["articleNo"], law["lawDate"], law["score"])
