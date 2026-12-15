# 서버3 ( ai-server ) 시황 패키지 : 이슈 묶기 , AI 피드백 , AI 도우미
# 패키지 : 폴더 하나를 파이썬 모듈 묶음으로 쓰는 것 ==>> from market.issue_service import issue_service 처럼 부를 수 있다
# 서버1 과는 Redis 로만 주고받는다 ( 12-14 , HTTP 주소 없음 )
#   서버1 이 작업 큐에 부탁 ==>> 서버3 job_worker.py 가 꺼내 아래 서비스를 부르고 결과를 결과 칸에 쓴다
#   ( 이슈 묶기 market , AI 피드백 market-feedback , AI 도우미 market-assistant )
#   issue_service.py     : 이슈 묶기 ( 글 고르기 , HDBSCAN 묶기 , 점수 , Gemini 요약 )
#   feedback_service.py  : AI 피드백 ( 채점한 예측마다 피드백 글과 근거 이슈 평가 )
#   assistant_service.py : AI 도우미 ( 랭그래프 에이전트와 도구 4개 )
#   server1_client.py    : 서버1 에 Redis 로 묻기 ( 글 , 임베딩 , Gemini 질문 , 도구 자료 )
#   config.py            : ai-server/.env 읽기 ( AI_JOBS_REDIS_URL )
