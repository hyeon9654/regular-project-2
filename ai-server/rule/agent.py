import os
from dotenv import load_dotenv
from langchain_google_genai import ChatGoogleGenerativeAI
from langchain_core.tools import tool
from rule.search import search_chunks
from langchain_core.messages import SystemMessage
from langgraph.graph import StateGraph, MessagesState, START
from langgraph.prebuilt import ToolNode, tools_condition
from langchain_core.messages import SystemMessage, HumanMessage, ToolMessage



# 1) 규정 찾기 도구 (Gemini가 필요할 때 부름)
@tool(response_format="content_and_artifact") # 돌려준 두 값 중 첫째는 Gemini에게, 둘째는 ToolMessage.artifact에 담아 우리만 씀
def search_rule(question: str):          # 질문 글 하나를 받음 (타입 str을 꼭 적기: LLM이 무엇을 넣을지 이걸 보고 앎)
    """은행 업무 규정과 법령(통신사기피해환급법: 지급정지, 피해구제, 채권소멸, 사기이용계좌 등)을 찾을 때 사용합니다."""
    # 질문과 가까운 조각 찾기
    chunks = search_chunks(question)
    # 찾은 조각이 없으면 없다고 알려 주기
    if not chunks:
        return "관련 조항을 찾지 못했습니다.",[]
        # 넣은 조항 이름을 담을 빈 모음 (같은 조항을 두 번 넣지 않으려고)
    used = set()
    # 돌려줄 글을 담을 빈 문자열
    text = ""
    # 찾은 조각을 하나씩 보기
    for chunk in chunks:
        # 법 이름과 조항 번호를 합쳐 이름 만들기 (예: "통신사기피해환급법 제4조")
        name = f"{chunk['law_name']} {chunk['no']}"
        # 이미 넣은 조항이면 건너뛰기
        if name in used:
            continue
        # 넣었다고 적어 두기
        used.add(name)
        # [이름(제목)] 다음 줄에 조항 전체 글을 이어 붙이기
        text += f"[{name}({chunk['title']})]\n{chunk['full_text']}\n\n"
    # 이어 붙인 글 돌려주기
    return text, chunks

# .env 파일에 적은 값 읽어 두기
load_dotenv(".env")

# 2) Gemini 모델 설정
LLM = ChatGoogleGenerativeAI(                      # 파이썬에서 Gemini를 부르는 도구
    model="gemini-3.5-flash-lite",                 # 쓸 모델
    google_api_key=os.getenv("GEMINI_API_KEY"),    # .env에 넣은 키 꺼내기
    temperature=0.0,                               # 0 이면 매번 가장 확실한 말만 고름 (지어내기 줄임)
)
# Gemini가 쓸 수 있는 도구 목록 (나중에 CR 도구를 여기에 더함)
tools = [search_rule]
# Gemini에게 "이런 도구들이 있어"라고 알려 둔 모델 만들기
LLM_WITH_TOOLS = LLM.bind_tools(tools)

# 3) agent 칸: 규칙과 지금까지의 대화를 Gemini에 보내고 다음 행동을 받기
def agent_node(state):                        # state = 그래프가 넘겨주는 지금 상태 (대화 목록이 들어 있음)
    # Gemini가 지킬 규칙 만들기
    sys_msg = SystemMessage(content="""너는 은행 직원을 돕는 업무 규정 도우미다.
1. 답하기 전에 search_rule 도구로 관련 조항을 찾는다.
2. 도구가 찾아 준 조항에 있는 내용만으로 답한다. 추측하거나 지어내지 않는다.
3. 조항에 답이 없거나 도구가 '관련 조항을 찾지 못했습니다'라고 하면, '관련 조항을 찾지 못했습니다'라고 답한다.
4. 답 끝에 근거로 쓴 법 이름과 조항 번호를 적는다. (예: 출처 : 통신사기피해환급법 제4조)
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