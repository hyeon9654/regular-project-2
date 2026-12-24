import os
from dotenv import load_dotenv
from psycopg import Connection
from psycopg.rows import dict_row
from langgraph.checkpoint.postgres import PostgresSaver

from rule.agent import workFlow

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

# 2) 대화를 DB1에 저장하고 꺼내는 도구 만들기 (수업 6-2)
memory = PostgresSaver(pg_conn)                # 랭그래프 제공: 대화 상태를 PostgreSQL에 저장하는 클래스
memory.setup()                                 # 대화 표 4개 만들기 (이미 있으면 넘어감)

# 3) 대화를 기억하는 그래프 만들기 (agent.py의 그래프와 칸은 같고, 저장만 더함)
chat_agent_graph = workFlow.compile(checkpointer=memory)    # checkpointer: 한 칸이 끝날 때마다 상태를 memory에 저장

# 이 파일을 실행하면 표가 준비됐는지 보기
if __name__ == "__main__":
    print("대화 표 준비 끝")