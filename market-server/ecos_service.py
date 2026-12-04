# ECOS ( 한국은행 경제통계 ) 수집 서비스
# 하는 일 : 코스피 · 코스닥 종가 , 코스피 외국인 순매수 , 원/달러 환율 , 국고채 3년 값을 받아 온다
# 받은 값은 시황 DB 의 indicator ( 시장 값 ) 표 한 줄 모양으로 만든다
#   { "code" : 항목 , "trade_date" : 거래일 , "value" : 값 , "source" : "ECOS" }

# ECOS API 주소 모양
# https://ecos.bok.or.kr/api/StatisticSearch/인증키/json/kr/시작번호/끝번호/통계표코드/주기/시작일/끝일/항목코드
# *** 인증키가 주소 안에 들어간다 ==>> 주소를 print 하지 않는다 ***

# 외부 API 통신 라이브러리 ( 공부할 때 쓴 것과 같음 )
import httpx
# 날짜 , 시간
import datetime as dt
# .env 에서 읽어 둔 설정
import config
# 시험 모드일 때 결과를 파일로 저장 ( dry_run.py )
from dry_run import save_json


class EcosService :
    # 생성자
    def __init__( self ) :
        self.base_url = "https://ecos.bok.or.kr/api/StatisticSearch"
        self.api_key = config.ECOS_API_KEY
        # 받아 올 항목 목록
        # 통계표코드 802Y001 : 주식시장(일) , 731Y001 : 주요국 통화의 대원화환율 , 817Y002 : 시장금리(일별)
        # 항목코드는 ECOS 의 StatisticItemList API 로 확인한 값
        self.items = [
            { "code" : "KOSPI"    , "stat_code" : "802Y001" , "item_code" : "0001000" } ,    # KOSPI지수
            { "code" : "KOSDAQ"   , "stat_code" : "802Y001" , "item_code" : "0089000" } ,    # KOSDAQ지수
            { "code" : "FRGN_NET" , "stat_code" : "802Y001" , "item_code" : "0030000" } ,    # 외국인 순매수(유가증권시장) , 억원
            { "code" : "USDKRW"   , "stat_code" : "731Y001" , "item_code" : "0000001" } ,    # 원/미국달러(매매기준율)
            { "code" : "KTB3Y"    , "stat_code" : "817Y002" , "item_code" : "010200000" } ,  # 국고채(3년) , 연%
        ]

    # 항목 하나의 기간 값 받아 오기
    def fetch( self , item , start_date , end_date ) :
        url  = f"{self.base_url}/{self.api_key}/json/kr/1/100/"
        url += f"{item['stat_code']}/D/{start_date}/{end_date}/{item['item_code']}"

        # timeout = 20 : 20초 안에 답이 없으면 포기
        response = httpx.get( url , timeout = 20 )
        response_json = response.json()

        # 자료가 있으면 'StatisticSearch' 안에 'row' 목록이 있다
        # 자료가 없으면 { "RESULT" : { "CODE" : "INFO-200" , "MESSAGE" : "해당하는 데이터가 없습니다." } }
        if "StatisticSearch" not in response_json :
            result = response_json.get( "RESULT" , { } )
            # INFO-200 : 그 기간에 자료가 없음 ( 주말 , 휴장일 ) ==>> 빈 목록
            if result.get( "CODE" ) == "INFO-200" :
                return [ ]
            # 그 밖의 코드 : 인증키 오류 등 ==>> 오류를 일으켜서 실패로 처리
            raise Exception( f"ECOS 오류 {result.get('CODE')} {result.get('MESSAGE')}" )

        row_list = [ ]
        for row in response_json['StatisticSearch']['row'] :
            time = row['TIME']   # 예) "20261130"
            row_list.append( {
                "code"       : item['code'] ,
                "trade_date" : f"{time[0:4]}-{time[4:6]}-{time[6:8]}" ,   # "2026-11-30"
                "value"      : float( row['DATA_VALUE'] ) ,
                "source"     : "ECOS"
            } )
        return row_list

    # 전체 항목 받아 오기 + 작업 기록 ( run ) 만들기
    def collect( self , days = 7 ) :
        # 작업 시작 시각
        start_time = dt.datetime.now()
        # 오늘부터 days 일 전까지 ( 주말 , 휴장일이 끼어 있어서 넉넉하게 )
        # dt.timedelta( days = 7 ) : 7일 만큼의 시간 , 날짜에서 빼면 7일 전
        # .strftime( "%Y%m%d" ) : 날짜를 "20261201" 모양 글자로 바꾸기
        end_date   = start_time.strftime( "%Y%m%d" )
        start_date = ( start_time - dt.timedelta( days = days ) ).strftime( "%Y%m%d" )

        indicator_list = [ ]
        status = "성공"
        try :
            for item in self.items :
                indicator_list += self.fetch( item , start_date , end_date )
            if len( indicator_list ) == 0 :
                status = "자료 없음"
        # httpx.HTTPError : 연결 실패 , 시간 초과 같은 통신 오류
        except httpx.HTTPError as e :
            # 통신 오류 내용에는 주소 ( 인증키 포함 ) 가 들어갈 수 있어서 종류만 출력
            print( "ECOS 연결 실패 :" , type( e ).__name__ )
            status = "실패"
        # 그 밖의 오류 ( 위에서 raise 한 ECOS 오류 등 )
        except Exception as e :
            print( "ECOS 수집 실패 :" , e )
            status = "실패"

        # run ( 작업 회차 ) 표 한 줄 모양
        run = {
            "job"           : "ECOS" ,
            "scheduled_for" : start_time.strftime( "%Y-%m-%d %H:%M:00" ) ,
            "status"        : status ,
            "created_at"    : dt.datetime.now().strftime( "%Y-%m-%d %H:%M:%S" )
        }
        return { "run" : run , "indicator_list" : indicator_list }


#----------------------------------------------------------------
# 클래스 밖
# 서비스 객체 생성
ecos_service = EcosService()

# 이 파일을 직접 실행했을 때만 시험 수집 ( 다른 파일에서 import 할 때는 실행 안 됨 )
# 실행 : market-server 폴더에서  python ecos_service.py
if __name__ == "__main__" :
    result = ecos_service.collect( )
    print( result['run'] )
    for indicator in result['indicator_list'] :
        print( indicator )

    if config.DRY_RUN :
        file_name = save_json( "ecos" , result )
        print( "시험 모드 : 서버1에 보내지 않고 파일로 저장 ==>>" , file_name )
