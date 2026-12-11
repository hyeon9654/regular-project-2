# 서버4 ( 시황 , market-server ) 주소
#   GET  /health      : 켜져 있는지 확인
#   POST /jobs/issues : 서버1 이 이슈 묶기를 부탁한다 ( 거래일 07:05 · 11:55 · 16:05 예약 , T6 다시 실행 )
#                       바로 true 를 돌려주고 묶기는 뒤에서 한다 ( 글 250개면 3분쯤 걸려서 )
# 실행 : market-server 폴더에서
#   .\.venv\Scripts\python.exe -m uvicorn main:app --host 127.0.0.1 --port 8001

# 서버 만들기 , 머리글 읽기 , 뒤에서 실행 , 오류 응답
from fastapi import FastAPI , Header , BackgroundTasks , HTTPException
# 받는 본문 모양 정하기
from pydantic import BaseModel
# 날짜 , 시간
import datetime as dt
# 토큰 비교 ( compare_digest : 앞 글자가 같아도 틀려도 비교 시간이 같아서 , 시간을 재서 토큰을 알아내는 공격을 막는다 )
import secrets
# 자물쇠 ( 묶는 중에 또 부탁이 오면 거절 )
import threading
# .env 에서 읽어 둔 설정
import config
# 이슈 묶기
from issue_service import issue_service

app = FastAPI( title = "Fink! market-server" )

# 묶는 중인지 표시하는 자물쇠 ( 한 번에 한 회차만 )
issue_lock = threading.Lock()


# 서버1 이 보내는 본문 모양 : { "scheduledFor" : "2026-12-09T07:05:00" }
class IssueJob( BaseModel ) :
    scheduledFor : dt.datetime


@app.get( "/health" )
def health( ) :
    """서버4가 요청에 응답하는지 확인한다."""
    return { "status" : "ok" }


# x_market_token : 머리글 X-Market-Token ( 파이썬 이름은 - 대신 _ , 대소문자는 가리지 않는다 )
@app.post( "/jobs/issues" )
def start_issues( job : IssueJob , background_tasks : BackgroundTasks , x_market_token : str = Header( default = "" ) ) :
    # 1. 토큰 확인 , 설정에 토큰이 없으면 늘 막는다
    if config.SERVER4_INBOUND_TOKEN == "" or not secrets.compare_digest( x_market_token.encode() , config.SERVER4_INBOUND_TOKEN.encode() ) :
        raise HTTPException( status_code = 401 )

    # 2. 이미 묶는 중이면 false
    #    acquire( blocking = False ) : 자물쇠가 잠겨 있으면 기다리지 않고 바로 False
    if not issue_lock.acquire( blocking = False ) :
        return False

    # 3. 뒤에서 묶기 ( add_task : 응답을 먼저 보내고 나서 실행된다 )
    background_tasks.add_task( run_issues , job.scheduledFor )
    return True


# 뒤에서 하는 일 : 묶기가 끝나면 ( 실패해도 ) 자물쇠를 푼다
def run_issues( scheduled_for ) :
    try :
        issue_service.collect( scheduled_for )
    finally :
        issue_lock.release()
