import os
from dotenv import load_dotenv
from psycopg import Connection
from psycopg.rows import dict_row
from langgraph.checkpoint.postgres import PostgresSaver
from langchain_core.messages import AIMessage, HumanMessage

from rule.agent import workFlow, rag_agent

# .env 파일에 적은 값 읽어 두기
load_dotenv(".env")

# 1) 대화를 저장할 DB1에 연결하기 (수업 6-1)
pg_conn = Connection.connect(
    host=os.getenv("RULE_DB_HOST"),            # DB 주소
    port=os.getenv("RULE_DB_PORT"),            # 포트
    dbname=os.getenv("RULE_DB_NAME"),          # DB 이름
    user=os.getenv("RULE_DB_USER"),            # 계정
    password=os.getenv("RULE_DB_PASSWORD"),    # 비밀번호
    autocommit=True,                           # SQL을 실행할 때마다 바로 저장
    row_factory=dict_row,                      # 찾은 줄을 딕셔너리로 받기
)

# 2) 대화를 DB1에 저장하고 꺼내는 도구 만들기
memory = PostgresSaver(pg_conn)                # 랭그래프 제공: 대화 상태를 PostgreSQL에 저장하는 클래스
memory.setup()                                 # 대화 표 4개 만들기 (이미 있으면 넘어감)

# 3) 대화를 기억하는 그래프 만들기 (agent.py의 그래프와 칸은 같고, 저장만 더함)
chat_agent_graph = workFlow.compile(checkpointer=memory)    # checkpointer: 한 칸이 끝날 때마다 상태를 memory에 저장

# 4) 대화방에 이어서 묻고, 화면에 보일 답 그대로 저장하기 (수업 6-3)
def rag_pointer(question, kind, case, thread_id):
    # 기억하는 그래프와 대화방 번호를 넣어 묻기
    result = rag_agent(question, kind, case, chat_agent_graph, thread_id)
    # 어느 대화방인지 적기
    config = {"configurable": {"thread_id": thread_id}}
    # 화면에 보일 답을 메시지로 만들기 (근거 조항도 같이 넣어 둠)
    answer = AIMessage(result["answer"], additional_kwargs={"laws": result["laws"]})
    # 자동이면 그래프가 이미 질문과 답을 저장했음
    if kind == "AUTO":
        # 저장된 마지막 답의 번호를 똑같이 써서, 새로 더하지 않고 바꿔 넣기
        answer.id = chat_agent_graph.get_state(config).values["messages"][-1].id
        messages = [answer]
    # 법률이나 은행 업무면 저장된 것이 없으니 질문과 답을 모두 넣기
    else:
        messages = [HumanMessage(question), answer]
    # 대화방에 저장하기 (as_node: agent 칸이 답한 것으로 치기)
    chat_agent_graph.update_state(config, {"messages": messages}, as_node="agent")
    # 답과 근거 조항 돌려주기
    return result

# 5) 대화방의 대화 모두 불러오기
def history_pointer(thread_id):
    # 대화방 상태 꺼내기
    state = chat_agent_graph.get_state({"configurable": {"thread_id": thread_id}})
    # 화면에 보낼 대화를 담을 빈 목록
    talks = []
    # 메시지를 하나씩 보기 (대화가 없으면 빈 목록)
    for message in state.values.get("messages", []):
        # 직원 질문이면 담기
        if message.type == "human":
            talks.append({"role": "user", "text": message.content, "laws": []})
        # 툴을 부르는 말이 아닌 진짜 답이면 근거 조항과 같이 담기
        elif message.type == "ai" and not message.tool_calls:
            talks.append({"role": "assistant", "text": message.content, "laws": message.additional_kwargs.get("laws", [])})
    # 대화 목록 돌려주기
    return {"talks": talks}

# 6) 대화방의 대화 모두 지우기
def delete_pointer(thread_id):
    # DB1에서 이 대화방의 기록만 지우기
    memory.delete_thread(thread_id)
    # 빈 대화 목록 돌려주기
    return {"talks": []}

# 이 파일을 실행하면 표가 준비됐는지 보기
if __name__ == "__main__":
    print("대화 표 준비 끝")