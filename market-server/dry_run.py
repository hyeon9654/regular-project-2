# 시험 모드 ( DRY_RUN ) 저장 파일
# 수집기마다 똑같이 쓰는 "결과를 data 폴더에 파일로 저장" 을 한 곳에 모아 둔 것
#   ecos_service.py , krx_service.py ...  ==>>  from dry_run import save_json

# 날짜 , 시간
import datetime as dt
# 결과를 파일로 저장할 때
import json
import os


# save_json( 작업이름 , 저장할결과 ) : data/작업이름_날짜_시간.json 으로 저장하고 파일 이름을 돌려줌
def save_json( job_name , result ) :
    # os.makedirs( 폴더 , exist_ok = True ) : 폴더가 없으면 만들고 , 있으면 그냥 넘어감
    os.makedirs( "data" , exist_ok = True )
    file_name = f"data/{job_name}_{dt.datetime.now().strftime( '%Y%m%d_%H%M%S' )}.json"
    # with open( ) as 변수 : 블록이 끝나면 파일을 자동으로 닫아 줌
    with open( file_name , "w" , encoding = "utf-8" ) as file :
        # json.dump( 저장할값 , 파일 , ensure_ascii = False ( 한글 그대로 ) , indent = 2 ( 보기 좋게 줄바꿈 ) )
        json.dump( result , file , ensure_ascii = False , indent = 2 )
    return file_name
