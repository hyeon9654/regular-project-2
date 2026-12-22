from rule.db import get_conn
from rule.embedding import get_embedding

# 유사도가 이보다 낮으면 관련 없는 조각으로 보기
MIN_SCORE = 0.30
# 돌려줄 조항의 최대 개수
MAX_RULES = 8
# 가이드북 이름 (guide_book.txt의 첫 줄과 똑같아야 함)
GUIDE_NAME = "신입 직원 가이드북 예시"

# 1) 질문과 가까운 조항을 8개까지 찾기 (guide가 True면 가이드북에서, False면 법령에서)
def search_chunks(question, guide=False):
    # 질문을 숫자 384개로 바꾸고 글자로 만들기
    vector = str(get_embedding("query: " + question))
    # DB에 연결하기
    conn = get_conn()
    # SQL을 실행하는 도구 얻기
    cur = conn.cursor()
    # 가이드북이나 법령 중 한쪽에서만, 질문과 가까운 순서로 50줄 찾기 (겹치는 조항은 아래에서 뺌)
    cur.execute(
        """SELECT law_name, article_no, title, full_text, law_date, 1 - (embedding <=> %s) AS score
           FROM rule_chunk
           WHERE (law_name = %s) = %s
           ORDER BY embedding <=> %s
           LIMIT 50""",
        (vector, GUIDE_NAME, guide, vector),
    )
    # 찾은 줄 모두 꺼내기
    rows = cur.fetchall()
    # 연결 닫기
    conn.close()
    # 찾은 줄 돌려주기
    # 쓸 조각을 담을 빈 목록
    chunks = []
    # 이미 담은 조항을 적어 둘 곳 (같은 조항을 두 번 안 담으려고)
    used = set()
    # 찾은 줄을 하나씩 보기 (점수가 높은 순서)
    for row in rows:
        # 점수가 기준보다 낮거나 8개를 다 채웠으면 그만 보기
        if row[5] < MIN_SCORE or len(chunks) == MAX_RULES:
            break
        # 이미 담은 조항이면 건너뛰기 (법 이름과 조항 번호로 구별)
        if (row[0], row[1]) in used:
            continue
        # 담았다고 적어 두기
        used.add((row[0], row[1]))
        # 이름을 붙여 담기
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