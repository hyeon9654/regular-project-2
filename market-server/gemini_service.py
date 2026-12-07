# Gemini ( 구글 AI ) 연결 서비스
# 하는 일 2가지
#   1. embed( )    : 글을 숫자 목록 ( 벡터 ) 으로 바꾸기 ==>> 비슷한 글은 비슷한 숫자가 나와서 묶을 수 있다
#   2. ask_json( ) : 질문을 보내고 JSON 으로 답 받기 ==>> 이슈 제목 , 요약 , 태그
# *** 무료 등급은 보낸 내용을 구글이 서비스 개선에 쓸 수 있다 ==>> 공개된 시장 자료만 보낸다 ***

# Gemini API 주소 모양
# https://generativelanguage.googleapis.com/v1beta/models/모델이름:batchEmbedContents   ( 임베딩 )
# https://generativelanguage.googleapis.com/v1beta/models/모델이름:generateContent      ( 글 만들기 )
# 인증키는 KRX 처럼 요청 머리글 ( headers ) 의 x-goog-api-key 에 담아 보낸다

# 외부 API 통신 라이브러리
import httpx
# 문자로 온 JSON 을 파이썬 딕셔너리로 바꿀 때
import json
# 무료 한도 때문에 잠깐 기다릴 때
import time
# .env 에서 읽어 둔 설정
import config


class GeminiService :
    # 생성자
    def __init__( self ) :
        self.base_url = "https://generativelanguage.googleapis.com/v1beta/models"
        self.api_key = config.LLM_API_KEY
        self.model = config.LLM_MODEL                 # 글 만들기 모델 ( gemini-3.5-flash-lite )
        self.embed_model = config.EMBEDDING_MODEL     # 임베딩 모델 ( gemini-embedding-2 )
        self.headers = { "x-goog-api-key" : self.api_key , "Content-Type" : "application/json" }

    # 글 목록 ==>> 벡터 목록 ( 글 하나당 숫자 768개 )
    # *** 무료 등급 한도 : 임베딩은 1분에 글 100개까지 ( 넘으면 429 오류 ) ***
    # ==>> 90개씩 나눠 보내고 , 묶음 사이에 1분씩 기다린다
    def embed( self , text_list ) :
        vector_list = [ ]
        # range( 시작 , 끝 , 간격 ) : 0 , 90 , 180 , ...
        for start in range( 0 , len( text_list ) , 90 ) :
            if start > 0 :
                print( "Gemini 무료 한도 ( 1분에 100개 ) 때문에 1분 기다림 ..." )
                # time.sleep( 초 ) : 그 시간만큼 멈춤
                time.sleep( 61 )
            part = text_list[ start : start + 90 ]

            # 보낼 본문 ( body ) : 글마다 { 모델 , 내용 , 용도 , 숫자 개수 }
            # taskType = "CLUSTERING" : 묶기 ( 군집 ) 용도로 벡터를 만들어 달라는 뜻
            requests_list = [ ]
            for text in part :
                requests_list.append( {
                    "model"                : f"models/{self.embed_model}" ,
                    "content"              : { "parts" : [ { "text" : text[0:2000] } ] } ,   # 너무 긴 글은 앞 2000자만
                    "taskType"             : "CLUSTERING" ,
                    "outputDimensionality" : 768
                } )

            url = f"{self.base_url}/{self.embed_model}:batchEmbedContents"
            # 한도에 걸리면 ( 429 ) 1분 기다렸다가 다시 , 최대 3번까지
            for attempt in range( 3 ) :
                # httpx.post( 주소 , json = 보낼딕셔너리 ) : POST 로 JSON 본문을 보낸다
                response = httpx.post( url , headers = self.headers , json = { "requests" : requests_list } , timeout = 60 )
                if response.status_code != 429 :
                    break
                print( "Gemini 무료 한도에 걸림 , 1분 뒤 다시 시도 ..." )
                time.sleep( 61 )

            # 429 : 3번 다 한도 초과 , 그 밖의 번호 : 키 오류 등
            if response.status_code == 429 :
                raise Exception( "Gemini 임베딩 무료 한도 초과 ( 429 ) , 잠시 뒤 다시 실행" )
            if response.status_code != 200 :
                raise Exception( f"Gemini 임베딩 응답 오류 {response.status_code}" )

            for embedding in response.json()['embeddings'] :
                vector_list.append( embedding['values'] )
        return vector_list

    # 질문 ( prompt ) 을 보내고 JSON 답을 딕셔너리로 받기
    # schema : 답의 모양 ( 어떤 이름에 어떤 타입이 들어갈지 ) , 정해 주면 JSON 이 깨지지 않는다
    def ask_json( self , prompt , schema ) :
        url = f"{self.base_url}/{self.model}:generateContent"
        body = {
            "contents" : [ { "parts" : [ { "text" : prompt } ] } ] ,
            # responseMimeType = JSON 으로만 답하기 , temperature = 낮을수록 매번 비슷하게 답함
            "generationConfig" : { "responseMimeType" : "application/json" , "responseSchema" : schema , "temperature" : 0.2 }
        }

        # 그래도 JSON 모양이 깨져서 오면 다시 묻기 , 최대 3번까지
        for attempt in range( 3 ) :
            response = httpx.post( url , headers = self.headers , json = body , timeout = 120 )
            if response.status_code != 200 :
                raise Exception( f"Gemini 응답 오류 {response.status_code}" )

            # 답은 candidates[0] > content > parts[0] > text 안에 "문자로 된 JSON" 으로 들어 있다
            text = response.json()['candidates'][0]['content']['parts'][0]['text']
            try :
                # json.loads( 문자 ) : JSON 문자 ==>> 파이썬 딕셔너리
                return json.loads( text )
            except json.JSONDecodeError :
                print( "Gemini 답의 JSON 이 깨짐 , 다시 물어봄 ..." )
                time.sleep( 5 )

        raise Exception( "Gemini 답의 JSON 이 3번 다 깨짐" )


#----------------------------------------------------------------
# 클래스 밖
# 서비스 객체 생성
gemini_service = GeminiService()
