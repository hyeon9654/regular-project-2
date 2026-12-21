from rule.db import get_conn
from rule.embedding import get_embedding

# 유사도가 이보다 낮으면 관련 없는 조각으로 보기
MIN_SCORE = 0.35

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
        """SELECT law_name, article_no, title, full_text, law_date, 1 - (embedding <=> %s) AS score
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
    # 쓸 조각을 담을 빈 목록
    chunks = []
    # 찾은 줄을 하나씩 보기
    for row in rows:
        # 유사도가 기준 이상이면 이름을 붙여 담기
        if row[5] >= MIN_SCORE:                   # 유사도는 이제 5번 칸
             chunks.append({
               "law_name": row[0],               # 법 이름
                "no": row[1],                     # 조항 번호
                "title": row[2],                  # 조항 제목
                "full_text": row[3],              # 조항 전체 글
                "law_date": str(row[4]),          # 시행일 (날짜를 글자로 바꿈, JSON에 넣으려고)
                "score": row[5],                  # 유사도
             })
    # 조각 목록 돌려주기
    return chunks


# 2) 이 파일을 실행하면 찾은 결과 보기
if __name__ == "__main__":
    # 질문을 하나씩 보기
    for question in ["지급정지는 언제 해야 해?", "오늘 점심 메뉴 추천해 줘"]:
        print(question)
        # 찾은 조각을 하나씩 보기
        for chunk in search_chunks(question):
            # 조항 번호, 제목, 유사도 보기
            print(chunk["no"], chunk["title"], chunk["law_date"], round(chunk["score"], 2))   # 시행일도 같이 보기