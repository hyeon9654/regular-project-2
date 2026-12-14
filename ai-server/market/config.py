# 시황 설정 파일 : ai-server/.env 에 적은 값을 읽어서 다른 파일에 나눠 주는 역할
# 키 값은 코드에 직접 적지 않는다 ( git 에 올라가면 누구나 볼 수 있으므로 )
#   공부할 때 : service_key = "키값"  ==>> 코드에 직접 적음
#   지금      : .env 파일에 적고 , 코드는 이름으로만 꺼내 씀
# 시황은 인터넷 , DB 계정 , 바깥 키가 없다 ==>> 서버1 과 주고받는 Redis 주소만 있다
#   ( 텔레그램 , ECOS , KRX 수집과 Gemini 키는 서버1 스프링 설정에 있다 )
#   12-14 서버1 ↔ 서버3 연결이 HTTP 에서 Redis 로 바뀌어 , 옛 설정 ( 서버1 주소 , 토큰 2개 , market/.env ) 은 쓰지 않는다

# 라이브러리 설치
# pip install python-dotenv
import os
# 파일 경로 다루기
from pathlib import Path
from dotenv import load_dotenv

# load_dotenv( 경로 ) : ai-server 폴더의 .env 를 읽어 둔다 ( 서버3 담당자 job_worker.py 와 같은 파일 )
#   Path( __file__ ).parent.parent : 이 파일 ( ai-server/market/config.py ) 의 두 단계 위 폴더 ( ai-server )
# ( 컴퓨터 환경 변수에 같은 이름이 이미 있으면 .env 값으로 덮지 않는다 )
load_dotenv( Path( __file__ ).parent.parent / ".env" )

# os.getenv( "이름" , 기본값 ) : 읽어 둔 값 꺼내기 , 없으면 기본값
# 서버1 과 주고받는 Redis 주소 ( 서버1 ai.jobs.redis.url 과 같은 Redis , 다른 컴퓨터면 rediss:// )
AI_JOBS_REDIS_URL = os.getenv( "AI_JOBS_REDIS_URL" , "" )

# 임베딩 모델 폴더 ( ko_sroberta.onnx , tokenizer.json , tokenizer_config.json 을 둔 곳 )
#   기본값 : ai-server/market/model ( 파일이 440MB 라 git 에는 올리지 않는다 )
#   폴더에 파일이 없으면 예전처럼 서버1 을 거쳐 Gemini 임베딩을 쓴다
MARKET_EMBEDDING_DIR = os.getenv( "MARKET_EMBEDDING_DIR" , str( Path( __file__ ).parent / "model" ) )
