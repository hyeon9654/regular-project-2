# 서버1 연결 서비스 ( 서버3 은 인터넷이 없어서 서버1 시황 내부 API 만 부른다 )
# 하는 일
#   1. messages( )    : 이번 회차에 묶을 텔레그램 글 받기
#   2. embed( )       : 글을 숫자 목록 ( 벡터 ) 으로 바꾸기 , 서버1 이 Gemini 를 대신 부른다
#   3. ask_json( )    : 질문을 보내고 JSON 으로 답 받기 , 서버1 이 Gemini 를 대신 부른다
#   4. send_issues( ) : 묶은 결과 보내기 ==>> 서버1 이 run , issue , citation 표에 한 번에 저장한다
#   5. feedback_targets( ) , send_feedback( ) : AI 피드백을 기다리는 예측 받기 , 피드백 결과 보내기
#   6. chat( )        : 도구 대화 ( AI 도우미 에이전트 ) , 서버1 이 Gemini 를 대신 부른다
#   7. issues( ) , indicators( ) , predictions( ) : AI 도우미 도구가 읽는 자료 ( 이슈 , 시장 값 , 그 직원의 최근 예측 )
# 요청마다 머리글 ( headers ) X-Market-Token 에 토큰을 담는다 ( 없거나 틀리면 서버1 이 401 로 막는다 )
# *** Gemini 무료 등급은 보낸 내용을 구글이 서비스 개선에 쓸 수 있다 ==>> 공개된 시장 자료와 직원이 쓴 예측 · 질문만 보내고 , 사번 · 이름은 보내지 않는다 ***

# 외부 API 통신 라이브러리
import httpx
# 문자로 온 JSON 을 파이썬 딕셔너리로 바꿀 때
import json
# 무료 한도 때문에 잠깐 기다릴 때
import time
# market/.env 에서 읽어 둔 설정 ( market 폴더 안 config.py )
from market import config


class Server1Client :
    # 생성자
    def __init__( self ) :
        self.base_url = config.SERVER1_API_URL + "/internal/market"
        self.headers = { "X-Market-Token" : config.SERVER1_API_TOKEN }

    # 1. 묶을 글 받기
    # scheduled_for : 회차 시각 ( 예 : 2026-12-09 07:05 ) , 글의 범위 ( 아침 회차는 앞 거래일 7시부터 , 오후 회차는 그날 7시부터 ) 는 서버1 이 정한다
    # 받는 것 : [ { messageId , channelId , sourceKey , body , postedAt } , ... ]
    def messages( self , scheduled_for ) :
        # params = { 이름 : 값 } : 주소 뒤에 ?scheduledFor=2026-12-09T07:05:00 으로 붙는다
        # isoformat( ) : 날짜시간 ==>> "2026-12-09T07:05:00" 모양 글자
        response = httpx.get( self.base_url + "/messages" , headers = self.headers ,
                              params = { "scheduledFor" : scheduled_for.isoformat() } , timeout = 30 )
        # raise_for_status( ) : 200 번대가 아니면 ( 401 , 500 ... ) 오류를 일으킨다
        response.raise_for_status()
        return response.json()

    # Gemini 를 부르는 주소에 POST 보내기 ( 임베딩 , 질문이 같이 쓴다 )
    # 429 : Gemini 무료 한도에 걸림 , 502 : Gemini 쪽 오류 ( 바쁨 503 같은 잠깐 오류가 많다 )
    # ==>> 1분 기다렸다가 다시 , 최대 3번까지 ( 503 은 서버1 에 키가 없다는 뜻이라 다시 보내지 않는다 )
    def post_gemini( self , path , body ) :
        for attempt in range( 3 ) :
            # httpx.post( 주소 , json = 보낼딕셔너리 ) : POST 로 JSON 본문을 보낸다
            # timeout = 150 : 서버1 이 Gemini 답을 기다리는 시간 ( 120초 ) 보다 길게
            response = httpx.post( self.base_url + path , headers = self.headers , json = body , timeout = 150 )
            if response.status_code not in ( 429 , 502 ) :
                return response
            # 마지막 번에는 기다리지 않고 그 응답을 돌려준다
            if attempt < 2 :
                print( f"Gemini 응답 {response.status_code} ( 한도 초과나 잠깐 오류 ) , 1분 뒤 다시 시도 ..." )
                # time.sleep( 초 ) : 그 시간만큼 멈춤
                time.sleep( 61 )
        return response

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

            response = self.post_gemini( "/ai/embeddings" , { "texts" : part } )
            # 429 : 3번 다 한도 초과 , 503 : 서버1 에 Gemini 키가 없음 , 502 : 3번 다 Gemini 오류
            if response.status_code == 429 :
                raise Exception( "Gemini 임베딩 무료 한도 초과 ( 429 ) , 잠시 뒤 다시 실행" )
            if response.status_code != 200 :
                raise Exception( f"임베딩 응답 오류 {response.status_code}" )

            # 서버1 은 보낸 순서대로 [ [ 숫자 768개 ] , ... ] 를 돌려준다
            # extend( 목록 ) : 목록 안의 것을 하나씩 뒤에 붙인다
            vector_list.extend( response.json() )
        return vector_list

    # 3. 질문 ( prompt ) 을 보내고 JSON 답을 딕셔너리로 받기
    # schema : 답의 모양 ( 어떤 이름에 어떤 타입이 들어갈지 ) , 정해 주면 JSON 이 잘 깨지지 않는다
    def ask_json( self , prompt , schema ) :
        # 그래도 JSON 모양이 깨져서 오면 다시 묻기 , 최대 3번까지
        for attempt in range( 3 ) :
            response = self.post_gemini( "/ai/answers" , { "prompt" : prompt , "schema" : schema } )
            if response.status_code != 200 :
                raise Exception( f"질문 응답 오류 {response.status_code}" )

            # 서버1 은 Gemini 답 글자를 그대로 { "text" : "..." } 에 담아 준다 ( 글자 안이 JSON )
            text = response.json()['text']
            try :
                # json.loads( 문자 ) : JSON 문자 ==>> 파이썬 딕셔너리
                return json.loads( text )
            except json.JSONDecodeError :
                print( "Gemini 답의 JSON 이 깨짐 , 다시 물어봄 ..." )
                time.sleep( 5 )

        raise Exception( "Gemini 답의 JSON 이 3번 다 깨짐" )

    # 4. 묶은 결과 보내기
    # status : 성공 / 자료 없음 / 실패 , issue_list : 성공일 때만 [ { ranking , title , ... , messageIds } , ... ]
    # 서버1 이 저장하면 true , 모양이 틀려서 저장하지 않으면 false
    def send_issues( self , scheduled_for , status , issue_list ) :
        body = {
            "scheduledFor" : scheduled_for.isoformat() ,
            "status"       : status ,
            "issues"       : issue_list
        }
        response = httpx.post( self.base_url + "/issues" , headers = self.headers , json = body , timeout = 30 )
        response.raise_for_status()
        return response.json() is True

    # 5-1. AI 피드백을 기다리는 예측 ( 채점은 끝났고 피드백이 없는 예측 , 대상일이 이른 것부터 )
    # 받는 것 : [ { predictionId , targetDate , kospiDir , kospiLo , kospiHi , ... , reason , basis , scores , totalScore ,
    #              kospiChange , kosdaqChange , dayIssues , sectors } , ... ]
    def feedback_targets( self ) :
        response = httpx.get( self.base_url + "/feedback" , headers = self.headers , timeout = 30 )
        response.raise_for_status()
        return response.json()

    # 5-2. 피드백 결과 보내기 ( status : 성공 / 자료 없음 / 실패 , 성공일 때만 예측마다 { predictionId , feedback , basis } )
    def send_feedback( self , scheduled_for , status , prediction_list ) :
        body = {
            "scheduledFor" : scheduled_for.isoformat() ,
            "status"       : status ,
            "predictions"  : prediction_list
        }
        response = httpx.post( self.base_url + "/feedback" , headers = self.headers , json = body , timeout = 30 )
        response.raise_for_status()
        return response.json() is True

    # 6. 도구 대화 : 지금까지 대화 ( Gemini 모양 ) + 도구 설명 ==>> 모델의 답 한 칸 { role , parts }
    # 직원이 화면에서 기다리므로 1분씩 기다렸다 다시 하지 않고 , 한도 초과 ( 429 ) 나 오류면 바로 알린다
    def chat( self , system , contents , tools ) :
        body = { "system" : system , "contents" : contents , "tools" : tools }
        response = httpx.post( self.base_url + "/ai/chat" , headers = self.headers , json = body , timeout = 150 )
        if response.status_code == 429 :
            raise Exception( "Gemini 무료 한도 초과 ( 429 )" )
        response.raise_for_status()
        return response.json()['content']

    # 7-1. 이슈 Top 20 ( run_id 가 None 이면 가장 최근에 성공한 회차 )
    def issues( self , run_id = None ) :
        params = { } if run_id is None else { "runId" : run_id }
        response = httpx.get( self.base_url + "/issues" , headers = self.headers , params = params , timeout = 30 )
        response.raise_for_status()
        return response.json()

    # 7-2. 시장 값 ( ECOS 항목마다 최근 2개 , KRX 업종은 가장 최근 하루치 )
    def indicators( self ) :
        response = httpx.get( self.base_url + "/indicators" , headers = self.headers , timeout = 30 )
        response.raise_for_status()
        return response.json()

    # 7-3. 그 직원의 최근 예측 5개 ( user_id : 서버1 이 AI 도우미 부탁에 넣어 보낸 시황 사용자 번호 )
    def predictions( self , user_id ) :
        response = httpx.get( self.base_url + "/predictions" , headers = self.headers , params = { "userId" : user_id } , timeout = 30 )
        response.raise_for_status()
        return response.json()


#----------------------------------------------------------------
# 클래스 밖
# 서비스 객체 생성
server1_client = Server1Client()
