import os
from dotenv import load_dotenv
from langchain_google_genai import ChatGoogleGenerativeAI
from langchain_core.tools import tool
from rule.search import search_chunks
from langchain_core.messages import SystemMessage


# 1) 규정 찾기 도구 (Gemini가 필요할 때 부름)
@tool
def search_rule(question: str):          # 질문 글 하나를 받음 (타입 str을 꼭 적기: LLM이 무엇을 넣을지 이걸 보고 앎)
    """은행 업무 규정과 법령(통신사기피해환급법: 지급정지, 피해구제, 채권소멸, 사기이용계좌 등)을 찾을 때 사용합니다."""
    # 질문과 가까운 조각 찾기
    chunks = search_chunks(question)
    # 찾은 조각이 없으면 없다고 알려 주기
    if not chunks:
        return "관련 조항을 찾지 못했습니다."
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
    return text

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