import os
from dotenv import load_dotenv
from langchain_google_genai import ChatGoogleGenerativeAI
from langchain_core.tools import tool
from rule.search import search_chunks
from langchain_core.messages import SystemMessage
from langgraph.graph import StateGraph, MessagesState, START
from langgraph.prebuilt import ToolNode, tools_condition
from langchain_core.messages import SystemMessage, HumanMessage, ToolMessage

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
    """은행 일반 업무 가이드북을 찾을 때 사용합니다. 예금과 적금, 대출, 카드, 환전과 해외 송금, 통장 분실, 비밀번호, 모바일 앱, 자동이체, 상속, 증명서, 연금, 그리고 직원의 휴가, 교육, 출장비, 발령을 물으면 씁니다."""
    # 가이드북에서 질문과 가까운 조항 찾기 (True = 가이드북)
    chunks = search_chunks(question, True)
    # 찾은 조항이 없으면 없다고 알려 주기
    if not chunks:
        return "관련 조항을 찾지 못했습니다.", []
    # 이어 붙인 글과 조항 목록 돌려주기
    return make_text(chunks), chunks

# .env 파일에 적은 값 읽어 두기
load_dotenv(".env")

# 2) Gemini 모델 설정
LLM = ChatGoogleGenerativeAI(                      # 파이썬에서 Gemini를 부르는 도구
    model="gemini-3.5-flash-lite",                 # 쓸 모델
    google_api_key=os.getenv("GEMINI_API_KEY"),    # .env에 넣은 키 꺼내기
    temperature=0.0,                               # 0 이면 매번 가장 확실한 말만 고름 (지어내기 줄임)
)
# Gemini가 쓸 수 있는 도구 목록 (나중에 CR 도구를 여기에 더함)
tools = [search_rule, search_guide]
# Gemini에게 "이런 도구들이 있어"라고 알려 둔 모델 만들기
LLM_WITH_TOOLS = LLM.bind_tools(tools)

# 3) agent 칸: 규칙과 지금까지의 대화를 Gemini에 보내고 다음 행동을 받기
def agent_node(state):                        # state = 그래프가 넘겨주는 지금 상태 (대화 목록이 들어 있음)
    # Gemini가 지킬 규칙 만들기
    sys_msg = SystemMessage(content="""너는 은행 직원을 돕는 업무 규정 도우미다.
1. 답하기 전에 질문이 법률인지 업무인지 먼저 정하고, 맞는 도구로 찾는다.
    - 보이스피싱, 사기 계좌, 지급정지, 피해 환급, 본인 확인 의무, 처벌은 search_rule
    - 예금, 대출, 카드, 환전, 분실, 앱, 휴가, 출장 같은 은행 업무는 search_guide
    - 한 질문에 사기와 은행 업무가 같이 있으면 search_rule과 search_guide를 둘 다 쓴다. 답도 두 가지를 모두 하고, 한쪽 답이 조항에 없으면 그쪽은 조항을 찾지 못했다고 적는다.
2. 도구가 찾아 준 조항에 있는 내용만으로 답한다. 추측하거나 지어내지 않는다. 질문과 상관없는 조항은 무시한다.  법률 용어는 조항에 적힌 글자 그대로 옮긴다.
3. 은행 일과 상관없는 질문이거나, 오늘 환율이나 지금 금리처럼 물어본 값이 조항에 없으면 '관련 조항을 찾지 못했습니다'라고만 답한다. 이때는 비슷한 내용이나 출처를 적지 않는다.
4. 답 끝에 근거로 쓴 문서 이름과 조항 번호를 적는다. 쓰지 않은 조항은 적지 않는다. (예: 출처 : 통신사기피해환급법 제4조)
5. 굵게(**), 제목(#) 같은 마크다운 기호를 쓰지 않고 일반 글로 쓴다. 목록은 1. 2. 처럼 번호만 붙인다.
""")   # "이건 지침이다"라고 표시한 메시지
    # 규칙을 맨 앞에 두고 지금까지 쌓인 대화를 붙여 Gemini에게 보내기
    response = LLM_WITH_TOOLS.invoke([sys_msg] + state["messages"])
    # Gemini의 대답을 대화 목록에 더하라고 돌려주기
    return {"messages": [response]}

# 4) 그래프 조립: 칸(노드)을 만들고 화살표(엣지)로 잇기
workFlow = StateGraph(MessagesState)                        # 대화 목록(messages)을 상태로 들고 다니는 그래프
workFlow.add_node("agent", agent_node)                      # 'agent' 칸 = Gemini에게 묻는 일 (조각 2)
workFlow.add_node("tools", ToolNode(tools))                 # ToolNode: 도구 요청을 보고 그 도구를 실행해 결과를 대화에 붙이는 칸
workFlow.add_edge(START, "agent")                           # 시작하면 먼저 'agent'로
workFlow.add_conditional_edges("agent", tools_condition)    # tools_condition: 도구 요청이 있으면 'tools'로, 없으면 끝으로
workFlow.add_edge("tools", "agent")                         # 도구를 실행한 뒤에는 다시 'agent'로
# 조립한 그래프를 실행할 수 있는 모양으로 만들기
agent_graph = workFlow.compile()

# 5) 질문을 넣어 그래프를 돌리고 답 글만 꺼내기
def rag_agent(question):
    # 질문을 대화 목록에 넣고 그래프 시작 (agent ↔ tools는 최대 10번까지만)
    result = agent_graph.invoke({"messages": [HumanMessage(question)]},
                                config={"recursion_limit": 10})
    # 대화 목록의 마지막 메시지 = Gemini의 최종 답
    answer = result["messages"][-1].content
    # 답이 목록 모양이면 첫 칸의 글만 꺼내기
    if isinstance(answer, list):
        answer = answer[0]["text"]
    # 굵게 표시(**)를 지우기 (지침 5번을 Gemini가 어길 때를 대비, 직원 웹은 글을 그대로 보여 줌)
    answer = answer.replace("**", "")
    # 근거 조항 목록 (서버1에 보낼 laws)
    laws = []
    # 넣은 조항 이름 (같은 조항을 한 번만 넣으려고)
    used = set()
    # 대화 목록을 처음부터 하나씩 보기
    for message in result["messages"]:
        # 도구 결과가 아니면 건너뛰기
        if not isinstance(message, ToolMessage):
            continue
        # 도구가 붙여 둔 조각 목록을 하나씩 보기 (도구가 오류로 끝나 없으면 빈 목록)
        for chunk in message.artifact or []:
            # 법 이름과 조항 번호로 이름 만들기
            name = f"{chunk['law_name']} {chunk['no']}"
            # 이미 넣은 조항이면 건너뛰기
            if name in used:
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