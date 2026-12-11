# 서버3 ( ai-server ) 시황 패키지 : 이슈 묶기 , AI 피드백 , AI 도우미
# 패키지 : 폴더 하나를 파이썬 모듈 묶음으로 쓰는 것 ==>> from market.controller import router 처럼 부를 수 있다
#   controller.py        : POST /market/jobs/issues , /market/jobs/feedback , /market/assistant 주소 ( 서버1 만 부른다 )
#   issue_service.py     : 이슈 묶기 ( 글 고르기 , HDBSCAN 묶기 , 점수 , Gemini 요약 )
#   feedback_service.py  : AI 피드백 ( 채점한 예측마다 피드백 글과 근거 이슈 평가 )
#   assistant_service.py : AI 도우미 ( 랭그래프 에이전트와 도구 4개 )
#   server1_client.py    : 서버1 시황 내부 API 부르기
#   config.py            : market/.env 읽기
