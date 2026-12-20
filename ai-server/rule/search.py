from rule.db import get_conn
from rule.embedding import get_embedding


# 1) 질문과 가까운 조각 3개 찾기
def search_chunks(question):
    # 질문을 숫자 384개로 바꾸고 글자로 만들기
    vector = str(get_embedding("query: " + question))
    # DB에 연결하기
    conn = get_conn()
    # SQL을 실행하는 도구 얻기
    cur = conn.cursor()
    # 질문과 가까운 순서로 3줄 찾기
    cur.execute(
        """SELECT article_no, title, content, 1 - (embedding <=> %s) AS score
           FROM rule_chunk
           ORDER BY embedding <=> %s
               LIMIT 3""",
        (vector, vector),
    )
    # 찾은 줄 모두 꺼내기
    rows = cur.fetchall()
    # 연결 닫기
    conn.close()
    # 찾은 줄 돌려주기
    return rows


# 2) 이 파일을 실행하면 찾은 결과 보기
if __name__ == "__main__":
    # 찾은 줄을 하나씩 보기
    for row in search_chunks("지급정지는 언제 해야 해?"):
        # 조항 번호, 제목, 유사도 보기
        print(row[0], row[1], round(row[3], 2))