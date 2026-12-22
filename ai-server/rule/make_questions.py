import json
import time
from rule.db import get_conn
from pydantic import BaseModel, Field
from rule.agent import LLM

# 만든 질문을 저장할 파일 (손으로 쓴 eval_questions.json과 따로)
OUT_FILE = "rule/eval_questions_auto.json"
# 한 조각에서 만들 질문 개수
PER_CHUNK = 6
# 주제 하나에서 만들 엉뚱한 질문 개수
PER_TOPIC = 20

# 엉뚱한 질문의 주제 10개 (보이스피싱 법에 답이 없는 은행 일만)
OTHER_TOPICS = [
    "예금과 적금의 이자, 만기, 중도해지",   # 예금
    "주택담보대출과 신용대출의 한도와 금리",  # 대출
    "신용카드와 체크카드 사용",             # 카드
    "환전과 해외 송금 수수료",              # 외환
    "모바일 앱 사용법과 인증서 갱신",        # 앱
    "ATM과 창구 이용 시간, 수수료",         # 지점
    "자동이체와 공과금 납부",               # 자동이체
    "퇴직연금, 펀드, 보험 상품",            # 투자·연금
    "세금, 연말정산, 증명서 발급",          # 세금·서류
    "은행 직원의 휴가, 교육, 출장비, 발령",  # 회사 안 일
]

# Gemini에게 줄 지시문 (조각 글은 뒤에 붙임)
LAW_PROMPT = """너는 은행 직원이다. 아래 법 조문을 읽고, 직원이 업무 중에 동료에게 물어볼 만한 질문 6개를 만들어라.
규칙:
1. 이 조문만 읽으면 답할 수 있는 질문만 만든다.
2. 조문에 나온 낱말(제목 낱말 포함)을 그대로 쓰지 말고, 법을 잘 모르는 직원이 묻듯 쉬운 말로 바꿔 쓴다. 6개 중 1개만 조문 낱말을 써도 된다.
   예) "이의제기" → "억울하다고 하면", "지급정지" → "계좌를 막는 것", "명의인" → "계좌 주인"
3. 조항 번호(제4조 등)와 법 이름은 쓰지 않는다.
4. 6개가 서로 다른 것을 묻게 한다: 누가 / 언제·기한 / 어떻게·절차 / 무엇을 / 안 되는 경우 / 그 다음에 생기는 일 중에서 하나씩 고른다.
5. 질문 하나는 한 문장, 40자 안쪽으로 쓴다.
6. 질문만 따로 읽어도 무슨 일을 묻는지 알 수 있게 쓴다. "이런", "그", "이 법", "해당", "그 다음" 같은 가리키는 말을 쓰지 말고, 무엇을 가리키는지 직접 쓴다.
   예) "그 다음에 생기는 일은?" → "보이스피싱 계좌를 막은 뒤에는 은행이 뭘 해야 해?\""""

# 엉뚱한 질문을 만들 때 Gemini에게 줄 지시문 (주제는 뒤에 붙임)
OTHER_PROMPT = """너는 은행 직원이다. 아래 주제로, 직원이 업무 중에 동료에게 물어볼 만한 질문 20개를 만들어라.
규칙:
1. 보이스피싱, 사기, 계좌를 막는 일, 피해 환급, 본인 확인, 통장 개설 거절에 대한 질문은 만들지 않는다.
   대출 신청이나 예금·적금 해지 때 신분증, 대리인, 본인인지 확인하는 방법을 묻는 질문도 만들지 않는다.
   예) "적금 해지할 때 신분증 말고 다른 것도 돼?" → 만들지 않는다
2. 20개가 서로 다른 것을 묻게 한다.
3. 질문 하나는 한 문장, 40자 안쪽으로 쓴다.
4. 말투를 섞는다. 예) "적금 깨면 이자는 어떻게 돼?", "환전 수수료 할인 조건", "휴가 신청은 어디서 해?"
5. 질문만 따로 읽어도 무슨 일을 묻는지 알 수 있게 쓴다. "이런", "그", "해당" 같은 가리키는 말은 쓰지 않는다."""

# Gemini가 돌려줄 모양: 질문 글 목록 하나
class Questions(BaseModel):
    # 만든 질문들 (설명은 Gemini도 읽음)
    questions: list[str] = Field(description="만든 질문 목록")


# 위 모양으로만 답하게 만든 Gemini (langchain 제공: with_structured_output은 답을 정한 모양의 값으로 바꿔 줌)
LLM_Q = LLM.with_structured_output(Questions)

# 1) DB에서 조각을 모두 꺼내기
def read_chunks():
    # DB에 연결하기
    conn = get_conn()
    # SQL을 실행하는 도구 얻기
    cur = conn.cursor()
    # 조항 번호, 제목, 조각 글을 넣은 순서대로 꺼내기
    cur.execute("SELECT article_no, title, content FROM rule_chunk ORDER BY chunk_id")
    # 한 줄씩 딕셔너리로 바꿔 목록 만들기
    chunks = [{"no": row[0], "title": row[1], "content": row[2]} for row in cur.fetchall()]
    # 연결 닫기
    conn.close()
    # 조각 목록 돌려주기
    return chunks

# 조각 하나에 보낼 글 만들기 (지시문 + 쓰지 말 낱말 + 조문)
def law_prompt(chunk):
    return (LAW_PROMPT
            + "\n\n이 조항의 제목은 \"" + chunk["title"] + "\"이다. 제목에 나온 낱말은 6개 중 1개에만 쓴다."
            + "\n\n조문:\n" + chunk["content"])


# 2) 조각 하나로 법 질문 만들기
def make_law(chunk):
    # 조각 하나로 만든 글을 Gemini에게 보내기
    result = LLM_Q.invoke(law_prompt(chunk))
    # 질문마다 정답(그 조각의 조항 번호)을 붙여 돌려주기
    return [{"question": q, "answer": chunk["no"]} for q in result.questions]


# 3) 모든 조각으로 법 질문 만들기 (4개씩 동시에)
def make_all_law(chunks):
    print("질문 만드는 중… (4개씩 동시에, 몇 분 걸림)")
    # 조각마다 보낼 글을 한꺼번에 보내기 ( langchain 제공: batch는 여러 개를 동시에 보내고 답을 같은 순서로 돌려줌)
    results = LLM_Q.batch([law_prompt(c) for c in chunks],
                          config={"max_concurrency": 4},   # 동시에 4개까지
                          return_exceptions=True)          # 실패해도 멈추지 말고 그 자리에 오류를 담기
    # 만든 질문과 실패한 조각 번호를 모을 목록
    items = []
    failed = []
    # 조각과 답을 짝지어 하나씩 보기
    for i, (chunk, result) in enumerate(zip(chunks, results)):
        # 실패한 조각이면 잠깐 쉬었다가 한 번 더 해 보기
        if isinstance(result, Exception):
            time.sleep(5)
            try:
                items += make_law(chunk)[:PER_CHUNK]
            except Exception as error:
                # 또 실패하면 번호와 오류 종류만 남기기
                failed.append(i)
                print(f"{i}번 {chunk['no']} 실패: {type(error).__name__}")
            continue
        # 성공한 조각은 질문마다 정답(조항 번호)을 붙여 모으기 (많이 오면 앞의 6개만)
        items += [{"question": q, "answer": chunk["no"]} for q in result.questions[:PER_CHUNK]]
    # 실패한 조각 보여 주기
    print("실패한 조각:", failed)
    # 만든 질문 돌려주기
    return items

# 4) 주제 하나로 엉뚱한 질문 만들기
def make_other(topic):
    # 지시문 뒤에 주제를 붙여 Gemini에게 보내기
    result = LLM_Q.invoke(OTHER_PROMPT + "\n\n주제: " + topic)
    # 법에 답이 없으니 정답은 None으로 붙여 돌려주기 (많이 오면 앞의 20개만)
    return [{"question": q, "answer": None} for q in result.questions[:PER_TOPIC]]

# 5) 주제 10개로 엉뚱한 질문 모두 만들기
def make_all_other():
    # 만든 질문을 모을 목록
    items = []
    # 이미 나온 질문 글을 적어 둘 곳 (set은 같은 값을 한 번만 담음)
    seen = set()
    # 주제를 하나씩 보기
    for topic in OTHER_TOPICS:
        try:
            # 이 주제로 질문 만들기
            made = make_other(topic)
        except Exception as error:
            # 실패하면 주제와 오류 종류를 보여 주고 다음 주제로
            print(f"{topic} 실패: {type(error).__name__}")
            continue
        # 만든 질문을 하나씩 보기
        for item in made:
            # 이미 나온 질문이면 건너뛰기
            if item["question"] in seen:
                continue
            # 처음 나온 질문이면 적어 두고 모으기
            seen.add(item["question"])
            items.append(item)
        # 이 주제에서 몇 개 만들었는지 보기
        print(f"{topic}: {len(made)}개")
    # 모은 질문 돌려주기
    return items

# 저장해 둔 질문 파일 읽기
def read_saved():
    # 파일을 열고, 다 읽으면 저절로 닫기
    with open(OUT_FILE, encoding="utf-8") as file:
        # JSON 글을 파이썬 목록으로 바꿔 돌려주기
        return json.load(file)

# 6) 질문을 파일에 저장하기
def save(items):
    # 파일을 쓰기("w") 모드로 열기
    with open(OUT_FILE, "w", encoding="utf-8") as file:
        # 한글을 그대로, 한 칸 들여쓰기로 저장
        json.dump(items, file, ensure_ascii=False, indent=1)
    # 몇 개 저장했는지 보기
    print(f"{OUT_FILE}에 {len(items)}개 저장")

# 이 파일을 실행하면 엉뚱한 질문만 새로 만들어 붙이기 (법 질문을 다시 만들 때만 make_all_law를 따로 부름)
if __name__ == "__main__":
    # 저장된 것 중 정답이 있는 법 질문만 남기기
    laws = [item for item in read_saved() if item["answer"] is not None]
    # 엉뚱한 질문 만들기
    others = make_all_other()
    # 하나라도 만들었을 때만 법 질문 뒤에 붙여 저장하기
    if others:
        save(laws + others)