from rule.db import get_conn
from rule.embedding import get_embedding
from rule.ingest import split_doc


# 1) 법령 하나를 표에 저장하기
def save_doc(file_name):
    # 법령을 조각 목록으로 만들기
    chunks = split_doc(file_name)
    # DB에 연결하기
    conn = get_conn()
    # SQL을 실행하는 도구 얻기
    cur = conn.cursor()
    # 전에 넣은 같은 법의 조각 지우기
    cur.execute("DELETE FROM rule_chunk WHERE law_name = %s", (chunks[0]["law_name"],))
    # 조각을 하나씩 보기
    for chunk in chunks:
        # 조각 글을 숫자 384개로 바꾸기
        vector = get_embedding("passage: " + chunk["content"])
        # 표에 한 줄 넣기
        cur.execute(
            """INSERT INTO rule_chunk
               (law_name, article_no, title, part_no, content, full_text, law_date, embedding)
               VALUES (%s, %s, %s, %s, %s, %s, %s, %s)""",
            (chunk["law_name"], chunk["no"], chunk["title"], chunk["part_no"],
             chunk["content"], chunk["full_text"], chunk["law_date"], str(vector)),
        )
    # 여기까지 한 일을 확정하기
    conn.commit()
    # 연결 닫기
    conn.close()
    # 넣은 개수 돌려주기
    return len(chunks)


# 2) 이 파일을 실행하면 법령 넣기
if __name__ == "__main__":
    # 넣은 개수 보기
    print(save_doc("refund_law.txt"))