# 서버1 연결 서비스 ( 서버3 은 인터넷이 없어서 서버1 에 Redis 로 묻는다 , 12-14 HTTP 에서 Redis 로 옮김 )
# 하는 일
#   1. messages( )    : 이번 회차에 묶을 텔레그램 글 받기
#   2. embed( )       : 글을 숫자 목록 ( 벡터 ) 으로 바꾸기 , 서버1 이 Gemini 를 대신 부른다
#   3. ask_json( )    : 질문을 보내고 JSON 으로 답 받기 , 서버1 이 Gemini 를 대신 부른다
#   4. feedback_targets( ) : AI 피드백을 기다리는 예측 받기
#   5. chat( )        : 도구 대화 ( AI 도우미 에이전트 ) , 서버1 이 Gemini 를 대신 부른다
#   6. issues( ) , indicators( ) , predictions( ) : AI 도우미 도구가 읽는 자료 ( 이슈 , 시장 값 , 그 직원의 최근 예측 )
# 결과 ( 묶은 이슈 , 피드백 ) 는 여기서 보내지 않는다 ==>> 작업 큐 결과 칸에 쓰면 서버1 이 읽어 저장한다 ( job_worker.py )
#
# 묻는 방법 ( 원장 큐 와 같은 모양 , 서버1 MarketRequestWorker 가 답한다 )
#   1. 요청 줄 ai:market:requests 왼쪽에 { id , type , body , deadline } 을 넣는다 ( LPUSH )
#   2. 서버1 일꾼이 오른쪽에서 꺼내 ( 먼저 온 요청부터 ) 답 자리 ai:market:reply:요청번호 에 { status , body } 를 넣는다
#   3. 답 자리를 BLPOP 으로 기다린다 ( 자료는 30초 , Gemini 는 150초 ) , 그 안에 답이 없으면 내 요청을 줄에서 빼고 ( LREM ) 오류
#   status : 200 성공 , 400 보낸 값이 틀림 , 429 Gemini 무료 한도 초과 , 500 서버1 오류 , 502 Gemini 오류 , 503 서버1 에 Gemini 키가 없음
# *** Gemini 무료 등급은 보낸 내용을 구글이 서비스 개선에 쓸 수 있다 ==>> 공개된 시장 자료와 직원이 쓴 예측 · 질문만 보내고 , 사번 · 이름은 보내지 않는다 ***

# Redis 라이브러리 ( 서버3 담당자 job_worker.py 와 같음 )
from redis import Redis
# Redis 주소 나누기 ( 주소 모양 확인 )
from urllib.parse import urlsplit
# 요청 번호 만들기
import uuid
# 문자로 온 JSON 을 파이썬 딕셔너리로 바꿀 때
import json
# 무료 한도 때문에 잠깐 기다릴 때 , 마감 시각 계산
import time
# ai-server/.env 에서 읽어 둔 설정 ( market 폴더 안 config.py )
from market import config


class Server1Client :
    # 생성자
    def __init__( self ) :
        self.request_key = "ai:market:requests"    # 요청 줄 ( 서버1 MarketRequestWorker 와 같아야 한다 )
        self.reply_key = "ai:market:reply:"        # 답 자리 앞부분
        self.data_wait = 30                         # 자료 요청 답을 기다리는 시간 ( 초 )
        self.gemini_wait = 150                      # Gemini 요청 답을 기다리는 시간 ( 서버1 이 Gemini 답을 기다리는 120초 보다 길게 )
        self.redis = None                           # Redis 연결 ( 처음 물을 때 만든다 )

    # Redis 연결 ( 처음 한 번만 만든다 , 여러 스레드가 함께 써도 된다 )
    # 주소 규칙은 job_worker.py 와 같다 : 다른 컴퓨터면 rediss:// ( 암호화 ) , 내 컴퓨터면 redis:// 도 된다
    # socket_timeout = 200 : 답을 150초까지 기다리므로 연결이 그보다 먼저 끊기지 않게
    def connection( self ) :
        if self.redis is None :
            url = config.AI_JOBS_REDIS_URL
            endpoint = urlsplit( url )
            local = endpoint.scheme == "redis" and endpoint.hostname in { "localhost" , "127.0.0.1" , "::1" }
            if endpoint.hostname is None or not ( endpoint.scheme == "rediss" or local ) :
                raise Exception( "AI_JOBS_REDIS_URL 이 없거나 rediss:// 가 아님" )
            options = { }
            if endpoint.scheme == "rediss" :
                options = { "ssl_check_hostname" : True , "ssl_cert_reqs" : "required" }
            self.redis = Redis.from_url( url , decode_responses = True , socket_timeout = 200 , socket_connect_timeout = 3 , **options )
        return self.redis

    # 서버1 에 묻기 ==>> ( 상태 번호 , 답 내용 ) , 답 내용은 성공일 때만 있다
    # type : 할 일 ( messages , embeddings , answers , feedback-targets , chat , issues , indicators , predictions )
    # body : 보낼 내용 ( 딕셔너리 ) , wait : 답을 기다리는 시간 ( 초 )
    def request( self , type , body , wait ) :
        redis = self.connection()

        # 1. 요청 만들기 ( uuid4( ).hex : 겹치지 않는 번호 , deadline : 이 시각 ( 밀리초 ) 이 지나면 서버1 이 버린다 )
        request_id = uuid.uuid4().hex
        envelope = json.dumps( {
            "id"       : request_id ,
            "type"     : type ,
            "body"     : json.dumps( body ) ,
            "deadline" : int( ( time.time() + wait ) * 1000 )
        } )

        # 2. 요청 줄에 넣고 답 기다리기 ( blpop( 키 , timeout = 초 ) : 그 시간 안에 오면 ( 키 , 값 ) , 안 오면 None )
        redis.lpush( self.request_key , envelope )
        popped = redis.blpop( self.reply_key + request_id , timeout = wait )

        # 3. 답이 없으면 아직 줄에 남은 내 요청을 빼고 오류 ( lrem( 키 , 0 , 값 ) : 같은 값을 모두 뺀다 )
        if popped is None :
            redis.lrem( self.request_key , 0 , envelope )
            raise Exception( f"서버1 이 {wait}초 안에 답하지 않음 ( {type} )" )

        # 4. 답 { status , body } , body 는 JSON 글자
        reply = json.loads( popped[1] )
        content = json.loads( reply['body'] ) if reply.get( 'body' ) else None
        return reply['status'] , content

    # 자료 묻기 ( 200 이 아니면 오류 )
    def data( self , type , body = None ) :
        status , content = self.request( type , body or { } , self.data_wait )
        if status != 200 :
            raise Exception( f"서버1 응답 오류 {status} ( {type} )" )
        return content

    # 1. 묶을 글 받기
    # scheduled_for : 회차 시각 ( 예 : 2026-12-09 07:05 ) , 글의 범위 ( 아침 회차는 앞 거래일 7시부터 , 오후 회차는 그날 7시부터 ) 는 서버1 이 정한다
    # 받는 것 : [ { messageId , channelId , sourceKey , body , postedAt } , ... ]
    def messages( self , scheduled_for ) :
        # isoformat( ) : 날짜시간 ==>> "2026-12-09T07:05:00" 모양 글자
        return self.data( "messages" , { "scheduledFor" : scheduled_for.isoformat() } )

    # Gemini 부탁 ( 임베딩 , 질문이 같이 쓴다 )
    # 429 : Gemini 무료 한도에 걸림 , 502 : Gemini 쪽 오류 ( 바쁨 503 같은 잠깐 오류가 많다 )
    # ==>> 1분 기다렸다가 다시 , 최대 3번까지 ( 503 은 서버1 에 키가 없다는 뜻이라 다시 보내지 않는다 )
    def gemini( self , type , body ) :
        for attempt in range( 3 ) :
            status , content = self.request( type , body , self.gemini_wait )
            if status not in ( 429 , 502 ) :
                return status , content
            # 마지막 번에는 기다리지 않고 그 답을 돌려준다
            if attempt < 2 :
                print( f"Gemini 응답 {status} ( 한도 초과나 잠깐 오류 ) , 1분 뒤 다시 시도 ..." )
                # time.sleep( 초 ) : 그 시간만큼 멈춤
                time.sleep( 61 )
        return status , content

    # 2. 글 목록 ==>> 벡터 목록 ( 글 하나당 숫자 768개 )
    # *** 무료 등급 한도 : 임베딩은 1분에 글 100개까지 ( 넘으면 서버1 이 429 로 알려 준다 ) ***
    # ==>> 90개씩 나눠 보내고 , 묶음 사이에 1분씩 기다린다
    def embed( self , text_list ) :
        vector_list = [ ]
        # range( 시작 , 끝 , 간격 ) : 0 , 90 , 180 , ...
        for start in range( 0 , len( text_list ) , 90 ) :
            if start > 0 :
                print( "Gemini 무료 한도 ( 1분에 100개 ) 때문에 1분 기다림 ..." )
                time.sleep( 61 )
            # 너무 긴 글은 앞 2000자만
            part = [ text[0:2000] for text in text_list[ start : start + 90 ] ]

            status , content = self.gemini( "embeddings" , { "texts" : part } )
            # 429 : 3번 다 한도 초과 , 503 : 서버1 에 Gemini 키가 없음 , 502 : 3번 다 Gemini 오류
            if status == 429 :
                raise Exception( "Gemini 임베딩 무료 한도 초과 ( 429 ) , 잠시 뒤 다시 실행" )
            if status != 200 :
                raise Exception( f"임베딩 응답 오류 {status}" )

            # 서버1 은 보낸 순서대로 [ [ 숫자 768개 ] , ... ] 를 돌려준다
            # extend( 목록 ) : 목록 안의 것을 하나씩 뒤에 붙인다
            vector_list.extend( content )
        return vector_list

    # 3. 질문 ( prompt ) 을 보내고 JSON 답을 딕셔너리로 받기
    # schema : 답의 모양 ( 어떤 이름에 어떤 타입이 들어갈지 ) , 정해 주면 JSON 이 잘 깨지지 않는다
    def ask_json( self , prompt , schema ) :
        # 그래도 JSON 모양이 깨져서 오면 다시 묻기 , 최대 3번까지
        for attempt in range( 3 ) :
            status , content = self.gemini( "answers" , { "prompt" : prompt , "schema" : schema } )
            if status != 200 :
                raise Exception( f"질문 응답 오류 {status}" )

            # 서버1 은 Gemini 답 글자를 그대로 { "text" : "..." } 에 담아 준다 ( 글자 안이 JSON )
            text = content['text']
            try :
                # json.loads( 문자 ) : JSON 문자 ==>> 파이썬 딕셔너리
                return json.loads( text )
            except json.JSONDecodeError :
                print( "Gemini 답의 JSON 이 깨짐 , 다시 물어봄 ..." )
                time.sleep( 5 )

        raise Exception( "Gemini 답의 JSON 이 3번 다 깨짐" )

    # 4. AI 피드백을 기다리는 예측 ( 채점은 끝났고 피드백이 없는 예측 , 대상일이 이른 것부터 )
    # 받는 것 : [ { predictionId , targetDate , kospiDir , kospiLo , kospiHi , ... , reason , basis , scores , totalScore ,
    #              kospiChange , kosdaqChange , dayIssues , sectors } , ... ]
    def feedback_targets( self ) :
        return self.data( "feedback-targets" )

    # 4-1. 후속 글 후보 ( 12-15 ) : 대상일 9시부터 다음 거래일 7시 앞까지 올라온 글 ( 범위는 서버1 이 거래일로 정한다 )
    # target_date : "2026-12-10" 모양 글자 ( 서버1 이 준 예측의 targetDate 그대로 )
    # 받는 것 : [ { messageId , channelId , sourceKey , body , postedAt } , ... ]
    def feedback_messages( self , target_date ) :
        return self.data( "feedback-messages" , { "targetDate" : target_date } )

    # 5. 도구 대화 : 지금까지 대화 ( Gemini 모양 ) + 도구 설명 ==>> 모델의 답 한 칸 { role , parts }
    # 직원이 화면에서 기다리므로 1분씩 기다렸다 다시 하지 않고 , 한도 초과 ( 429 ) 나 오류면 바로 알린다
    def chat( self , system , contents , tools ) :
        status , content = self.request( "chat" , { "system" : system , "contents" : contents , "tools" : tools } , self.gemini_wait )
        if status == 429 :
            raise Exception( "Gemini 무료 한도 초과 ( 429 )" )
        if status != 200 :
            raise Exception( f"도구 대화 응답 오류 {status}" )
        return content['content']

    # 6-1. 이슈 Top 20 ( run_id 가 None 이면 가장 최근에 성공한 회차 )
    def issues( self , run_id = None ) :
        return self.data( "issues" , { } if run_id is None else { "runId" : run_id } )

    # 6-2. 시장 값 ( ECOS 항목마다 최근 2개 , KRX 업종은 가장 최근 하루치 )
    def indicators( self ) :
        return self.data( "indicators" )

    # 6-3. 그 직원의 최근 예측 5개 ( user_id : 서버1 이 AI 도우미 부탁에 넣어 보낸 시황 사용자 번호 )
    def predictions( self , user_id ) :
        return self.data( "predictions" , { "userId" : user_id } )


#----------------------------------------------------------------
# 클래스 밖
# 서비스 객체 생성
server1_client = Server1Client()
