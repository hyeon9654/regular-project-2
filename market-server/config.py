# 설정 파일 : .env 에 적은 값을 읽어서 다른 파일에 나눠 주는 역할
# 키 값은 코드에 직접 적지 않는다 ( git 에 올라가면 누구나 볼 수 있으므로 )
#   공부할 때 : service_key = "키값"  ==>> 코드에 직접 적음
#   지금      : .env 파일에 적고 , 코드는 이름으로만 꺼내 씀

# 라이브러리 설치
# pip install python-dotenv
import os
from dotenv import load_dotenv

# load_dotenv( ) : 이 파일 근처의 .env 파일을 찾아서 읽어 둔다
load_dotenv( )

# os.getenv( "이름" , 기본값 ) : 읽어 둔 값 꺼내기 , 없으면 기본값
# 텔레그램
TELEGRAM_API_ID        = os.getenv( "TELEGRAM_API_ID" , "" )
TELEGRAM_API_HASH      = os.getenv( "TELEGRAM_API_HASH" , "" )
TELEGRAM_SESSION       = os.getenv( "TELEGRAM_SESSION" , "data/telegram" )
TELEGRAM_TEST_CHANNELS = os.getenv( "TELEGRAM_TEST_CHANNELS" , "" )

# ECOS , KRX
ECOS_API_KEY = os.getenv( "ECOS_API_KEY" , "" )
KRX_API_KEY  = os.getenv( "KRX_API_KEY" , "" )

# LLM ( Gemini )
LLM_PROVIDER = os.getenv( "LLM_PROVIDER" , "gemini" )
LLM_MODEL    = os.getenv( "LLM_MODEL" , "gemini-3.5-flash-lite" )
LLM_API_KEY  = os.getenv( "LLM_API_KEY" , "" )
# 임베딩 ( 글 ==>> 숫자 벡터 ) 모델 , 이슈 묶기에 씀 , 키는 LLM_API_KEY 를 같이 쓴다
EMBEDDING_MODEL = os.getenv( "EMBEDDING_MODEL" , "gemini-embedding-2" )

# 서버1 연결
SERVER1_API_URL       = os.getenv( "SERVER1_API_URL" , "http://127.0.0.1:8080" )
SERVER1_API_TOKEN     = os.getenv( "SERVER1_API_TOKEN" , "" )
SERVER4_INBOUND_TOKEN = os.getenv( "SERVER4_INBOUND_TOKEN" , "" )

# 실행
# .env 에는 글자 "true" 로 적혀 있으므로 파이썬의 True / False 로 바꿔 둔다
DRY_RUN  = os.getenv( "DRY_RUN" , "true" ).lower() == "true"
TIMEZONE = os.getenv( "TIMEZONE" , "Asia/Seoul" )
