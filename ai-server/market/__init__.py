# 시황 ( 이슈 묶기 ) 패키지 : 12-10 서버4 ( market-server ) 를 서버3 ( ai-server ) 에 합치면서 옮겨 왔다
# 패키지 : 폴더 하나를 파이썬 모듈 묶음으로 쓰는 것 ==>> from market.controller import router 처럼 부를 수 있다
#   controller.py     : POST /market/jobs/issues 주소 ( 서버1 이 이슈 묶기를 부탁 , 서버4 main.py 를 옮김 )
#   issue_service.py  : 이슈 묶기 ( 글 고르기 , HDBSCAN 묶기 , 점수 , Gemini 요약 )
#   server1_client.py : 서버1 시황 내부 API 부르기
#   config.py         : market/.env 읽기
