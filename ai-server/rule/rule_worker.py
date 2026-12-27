import logging
import os
from dotenv import load_dotenv
from job_worker import JobQueue, poll, redis_connection
from rule.chat import rag_pointer, history_pointer, delete_pointer

# 이 파일의 로그를 남길 도구
LOG = logging.getLogger(__name__)


# 1) 일감 하나 처리: 서버1이 보낸 {question, kind}를 받아 {answer, laws} 돌려주기
def ask_rule(payload):
    try:
        # 사건 값을 하나로 묶기 (이름은 agent.py의 AskState 칸과 같아야 함)
        case = {
            "case_facts": payload.get("caseFacts"),      # 비교 숫자
            "case_reason": payload.get("caseReason"),    # 고객 소명
            "case_trades": payload.get("caseTrades"),    # 거래 목록
            "my_cases": payload.get("myCases"),          # 급한 내 사건 목록
        }
        # 대화방에 이어서 묻고, 답을 그 방에 저장하기 (room: 서버1이 만든 대화방 번호)
        return rag_pointer(payload["question"], payload.get("kind") or "AUTO", case, payload["room"])
    except Exception as error:
        # 질문 글이 로그에 섞이지 않게 오류 종류 이름만 남기기
        LOG.warning("규정 도우미 실패: %s", type(error).__name__)
        # 답 없음으로 돌려주기 (다시 하지 않음 → 서버1이 바로 502)
        return {"answer": None, "laws": []}

    # 일감에 적힌 할 일(work)에 맞는 함수 부르기
def do_job(payload):
    # 할 일 꺼내기 (질문 일감에는 없으니 None)
    work = payload.get("work")
    # 불러오기면 대화방의 대화 돌려주기
    if work == "READ":
        return history_pointer(payload["room"])
    # 지우기면 대화방을 지우고 빈 목록 돌려주기
    if work == "DELETE":
        return delete_pointer(payload["room"])
    # 나머지는 질문이니 답하기
    return ask_rule(payload)


# 2) 이 파일을 실행하면 일꾼 켜기
if __name__ == "__main__":
    # .env 값 읽기 (Redis 주소)
    load_dotenv(".env")
    # INFO 이상 로그를 화면에 보이기
    logging.basicConfig(level=logging.INFO)
    # Redis에 연결 (localhost가 아니면 rediss:// 만 받음)
    redis = redis_connection(os.environ["AI_JOBS_REDIS_URL"])
    # 'rule' 줄을 계속 보며 일감마다 ask_rule 실행 (Gemini 무료 한도 때문에 하나씩)
    poll(JobQueue(redis, "rule"), do_job)