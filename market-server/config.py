# 설정 파일 : .env 에 적은 값을 읽어서 다른 파일에 나눠 주는 역할
# 키 값은 코드에 직접 적지 않는다 ( git 에 올라가면 누구나 볼 수 있으므로 )
#   공부할 때 : service_key = "키값"  ==>> 코드에 직접 적음
#   지금      : .env 파일에 적고 , 코드는 이름으로만 꺼내 씀
# 서버4 는 인터넷 , DB 계정 , 바깥 키가 없다 ==>> 서버1 연결 설정만 있다
#   ( 텔레그램 , ECOS , KRX 수집과 Gemini 키는 서버1 스프링 설정으로 옮겼다 )

# 라이브러리 설치
# pip install python-dotenv
import os
from dotenv import load_dotenv

# load_dotenv( ) : 이 파일 근처의 .env 파일을 찾아서 읽어 둔다
# ( 컴퓨터 환경 변수에 같은 이름이 이미 있으면 .env 값으로 덮지 않는다 )
load_dotenv( )

# os.getenv( "이름" , 기본값 ) : 읽어 둔 값 꺼내기 , 없으면 기본값
# 서버1 시황 내부 API 주소
SERVER1_API_URL       = os.getenv( "SERVER1_API_URL" , "http://127.0.0.1:8080" )
# 서버4 ==>> 서버1 : 서버4 가 서버1 을 부를 때 붙이는 토큰 ( 서버1 market.internal.token 과 같은 값 )
SERVER1_API_TOKEN     = os.getenv( "SERVER1_API_TOKEN" , "" )
# 서버1 ==>> 서버4 : 서버1 이 서버4 를 부를 때 서버4 가 확인하는 토큰 ( 서버1 market.server4.token 과 같은 값 )
SERVER4_INBOUND_TOKEN = os.getenv( "SERVER4_INBOUND_TOKEN" , "" )
