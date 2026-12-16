# 서버3 시황 작업 입구 ( 공부한 day110 Controller.py 자리 , 12-16 job_worker.py 에서 옮김 )
# 공부할 때 : 화면이 HTTP 주소로 부르면 @router.post( "/주소" ) 함수가 body 를 꺼내 서비스를 부른다
# 시황      : 서버1 이 Redis 작업 큐에 부탁하면 job_worker.py 가 작업 종류에 맞는 함수를 부른다 ( 주소 대신 작업 종류 이름 )
#   작업 종류 market            ==>> issues( payload )     이슈 묶기 ( 거래일 07:05 · 16:05 )               ==>> issue_service
#   작업 종류 market-feedback   ==>> feedback( payload )   AI 피드백 ( 거래일 08:40 , 늦은 채점은 30분마다 )  ==>> feedback_service
#   작업 종류 market-assistant  ==>> assistant( payload )  AI 도우미 ( 직원이 T4 에서 물을 때 )             ==>> assistant_service
# 컨트롤러는 받은 값을 꺼내 서비스에 넘기고 , 서비스가 돌려준 값을 그대로 돌려준다
#   돌려준 값은 job_worker.py 가 JSON 글자로 바꿔 작업 결과 칸에 쓰고 , 서버1 이 읽어 저장한다
#   오류가 나면 job_worker.py 가 3번까지 다시 하고 , 3번 다 실패하면 서버1 이 그 회차를 실패로 남긴다

# 날짜 , 시간
from datetime import datetime

# 서비스 객체 가져오기 ( 공부할 때 from Service import ( ... ) 와 같음 )
from market.issue_service import issue_service
from market.feedback_service import feedback_service
from market.assistant_service import assistant_service


# 1. 이슈 묶기
# payload : 서버1 이 부탁할 때 보낸 값 { runId , scheduledFor , submittedAt }
# 돌려주는 것 : { scheduledFor , status , issues : [ 이슈 20개 ] }  ==>> 서버1 이 run , issue , citation 에 저장
def issues( payload : dict ) :
    # "2026-12-16T16:05:00" 글자 ==>> 날짜시간 ( 이 회차 시각으로 묶을 글의 범위를 서버1 에 묻는다 )
    scheduled_for = datetime.fromisoformat( payload['scheduledFor'] )
    # retry_errors = True : 오류를 그대로 일으켜 job_worker.py 가 다시 하게 한다
    return issue_service.build_result( scheduled_for , retry_errors = True )


# 2. AI 피드백
# payload : { runId , scheduledFor , submittedAt } ( 이슈 묶기와 같은 모양 )
# 돌려주는 것 : { scheduledFor , status , predictions : [ 예측마다 피드백 , 판정 , 출처 , 품질 ] }  ==>> 서버1 이 저장
def feedback( payload : dict ) :
    scheduled_for = datetime.fromisoformat( payload['scheduledFor'] )
    return feedback_service.build_result( scheduled_for , retry_errors = True )


# 3. AI 도우미
# payload : { userId , messages : [ { who , text } , ... ] } ( 대화는 저장하지 않아서 화면이 지금까지 대화를 다 보낸다 )
# 돌려주는 것 : { text , tools }  ==>> 서버1 이 그대로 화면에 돌려준다
def assistant( payload : dict ) :
    # 직원이 화면에서 기다리므로 다시 하지 않고 한 번에 끝낸다
    # 오류면 답 없음 ( text 가 None ) 으로 돌려준다 ==>> 서버1 이 바로 502 로 알린다
    #   ( 오류를 그대로 일으키면 job_worker.py 가 3번까지 다시 해서 직원이 오래 기다린다 )
    try :
        return assistant_service.answer( payload['userId'] , payload['messages'] )
    except Exception as error :
        # 질문 글이 로그에 섞이지 않게 오류 종류 이름만 남긴다
        print( "AI 도우미 실패 :" , type( error ).__name__ )
        return { "text" : None , "tools" : [ ] }
