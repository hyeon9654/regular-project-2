import os
import psycopg2
from dotenv import load_dotenv

# .env 파일에 적은 값 읽어 두기
load_dotenv(".env")


# 1) DB에 연결하기
def get_conn():
    # .env의 값을 이름으로 꺼내서 연결하기
    return psycopg2.connect(
        host=os.getenv("RULE_DB_HOST"),            # DB 주소
        port=os.getenv("RULE_DB_PORT"),            # 포트
        dbname=os.getenv("RULE_DB_NAME"),          # DB 이름
        user=os.getenv("RULE_DB_USER"),            # 계정
        password=os.getenv("RULE_DB_PASSWORD"),    # 비밀번호
    )


# 2) 이 파일을 실행하면 연결되는지 보기
if __name__ == "__main__":
    # 연결하기
    conn = get_conn()
    # SQL을 실행하는 도구 얻기
    cur = conn.cursor()
    # 조각이 몇 개인지 묻기
    cur.execute("SELECT count(*) FROM rule_chunk")
    # 결과 한 줄에서 첫 번째 값 보기
    print(cur.fetchone()[0])
    # 연결 닫기
    conn.close()