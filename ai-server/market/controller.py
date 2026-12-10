# 시황 ( 이슈 묶기 ) 주소 , 서버3 start.py 가 app.include_router( ) 로 붙인다
#   POST /market/jobs/issues : 서버1 이 이슈 묶기를 부탁한다 ( 거래일 07:05 · 11:55 · 16:05 예약 , T6 다시 실행 )
#                              바로 true 를 돌려주고 묶기는 뒤에서 한다 ( 글 250개면 3분쯤 걸려서 )
# 12-10 서버4 ( market-server ) main.py 를 옮김
#   켜져 있는지는 서버3 의 GET /health 로 본다 ( 서버4 에 있던 /health 는 서버3 것과 주소가 겹쳐서 뺐다 )

# 주소 묶음 만들기 , 머리글 읽기 , 뒤에서 실행 , 오류 응답
from fastapi import APIRouter , Header , BackgroundTasks , HTTPException
# 받는 본문 모양 정하기
from pydantic import BaseModel
# 날짜 , 시간
import datetime as dt
# 토큰 비교 ( compare_digest : 앞 글자가 같아도 틀려도 비교 시간이 같아서 , 시간을 재서 토큰을 알아내는 공격을 막는다 )
import secrets
# 자물쇠 ( 묶는 중에 또 부탁이 오면 거절 )
import threading
# market/.env 에서 읽어 둔 설정
from market import config
# 이슈 묶기
from market.issue_service import issue_service

# APIRouter : 주소 묶음 ( 서버4 때는 app = FastAPI( ) 로 서버를 직접 만들었고 , 지금은 서버3 이 만든 서버에 붙는다 )
# prefix = "/market" : 이 파일의 주소는 모두 /market 으로 시작한다 ( 서버3 이상거래 주소 /predict 와 섞이지 않게 )
router = APIRouter( prefix = "/market" )

# 묶는 중인지 표시하는 자물쇠 ( 한 번에 한 회차만 )
issue_lock = threading.Lock()


# 서버1 이 보내는 본문 모양 : { "scheduledFor" : "2026-12-09T07:05:00" }
class IssueJob( BaseModel ) :
    scheduledFor : dt.datetime


# x_market_token : 머리글 X-Market-Token ( 파이썬 이름은 - 대신 _ , 대소문자는 가리지 않는다 )
@router.post( "/jobs/issues" )
def start_issues( job : IssueJob , background_tasks : BackgroundTasks , x_market_token : str = Header( default = "" ) ) :
    # 1. 토큰 확인 , 설정에 토큰이 없으면 늘 막는다
    if config.MARKET_INBOUND_TOKEN == "" or not secrets.compare_digest( x_market_token.encode() , config.MARKET_INBOUND_TOKEN.encode() ) :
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
