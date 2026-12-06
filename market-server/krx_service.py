# KRX ( 한국거래소 ) Open API 수집 서비스
# 하는 일 : 코스피 업종 24개의 하루 등락률(%) 을 받아 온다
# 받은 값은 시황 DB 의 indicator ( 시장 값 ) 표 한 줄 모양으로 만든다
#   { "code" : "업종:전기전자" , "trade_date" : 거래일 , "value" : 등락률 , "source" : "KRX" }
# *** 약관 : 직원 화면에만 쓰고 "한국거래소 통계정보" 로 출처 표시 , 회원 앱에는 보내지 않음 ***

# KRX API 주소 모양
# https://data-dbg.krx.co.kr/svc/apis/idx/kospi_dd_trd?basDd=거래일
# 인증키는 ECOS 와 달리 주소가 아니라 요청 머리글 ( headers ) 의 AUTH_KEY 에 담아 보낸다

# 외부 API 통신 라이브러리
import httpx
# 날짜 , 시간
import datetime as dt
# .env 에서 읽어 둔 설정
import config
# 시험 모드일 때 결과를 파일로 저장 ( dry_run.py )
from dry_run import save_json


class KrxService :
    # 생성자
    def __init__( self ) :
        self.base_url = "https://data-dbg.krx.co.kr/svc/apis/idx/kospi_dd_trd"
        self.api_key = config.KRX_API_KEY
        # 코스피 업종 24개 ( KOSPI 시리즈 54개 지수 중 업종 지수만 )
        # 예측 화면에서 강세 / 약세 업종으로 고르는 목록과 같다
        self.sectors = [
            "음식료·담배" , "섬유·의류" , "종이·목재" , "화학" , "제약" , "비금속" ,
            "금속" , "기계·장비" , "전기전자" , "의료·정밀기기" , "운송장비·부품" , "유통" ,
            "전기·가스" , "건설" , "운송·창고" , "통신" , "금융" , "증권" ,
            "보험" , "일반서비스" , "제조" , "오락·문화" , "IT 서비스" , "부동산"
        ]

    # 하루치 KOSPI 시리즈 지수 받아 오기
    def fetch( self , trade_date ) :
        url  = self.base_url
        url += f"?basDd={trade_date}"
        # headers = { 이름 : 값 } : 요청에 붙여 보내는 머리글 , 인증키를 여기에 담는다
        response = httpx.get( url , headers = { "AUTH_KEY" : self.api_key } , timeout = 20 )

        # response.status_code : 200 이면 정상 , 401 / 403 이면 키 오류나 이용 신청 안 된 API
        if response.status_code != 200 :
            raise Exception( f"KRX 응답 오류 {response.status_code}" )

        # 주말 , 휴장일 , 아직 안 나온 날은 { "OutBlock_1" : [ ] } 빈 목록
        return response.json()['OutBlock_1']

    # 업종 24개 받아 오기 + 작업 기록 ( run ) 만들기
    # trade_date = None : 값을 안 주면 None ( 비어 있음 ) 으로 시작
    def collect( self , trade_date = None ) :
        # 작업 시작 시각
        start_time = dt.datetime.now()

        # 거래일을 안 주면 어제 ( 어제가 토 , 일이면 그 앞 금요일 )
        # 휴장일 ( 공휴일 ) 은 나중에 서버1 의 holiday 표로 거른다
        if trade_date is None :
            # .date( ) : 날짜와 시간 중 날짜만
            day = start_time.date() - dt.timedelta( days = 1 )
            # .weekday( ) : 월 0 , 화 1 , 수 2 , 목 3 , 금 4 , 토 5 , 일 6
            while day.weekday() >= 5 :
                day = day - dt.timedelta( days = 1 )
            trade_date = day.strftime( "%Y%m%d" )

        indicator_list = [ ]
        status = "성공"
        try :
            rows = self.fetch( trade_date )
            for row in rows :
                # 54개 지수 중 업종 24개만 고르기
                if row['IDX_NM'] in self.sectors :
                    indicator_list.append( {
                        "code"       : f"업종:{row['IDX_NM']}" ,
                        "trade_date" : f"{trade_date[0:4]}-{trade_date[4:6]}-{trade_date[6:8]}" ,
                        "value"      : float( row['FLUC_RT'] ) ,   # 등락률 , 예) "8.56" ==>> 8.56
                        "source"     : "KRX"
                    } )

            if len( indicator_list ) == 0 :
                status = "자료 없음"
            # 24개보다 적으면 KRX 에서 업종 이름이 바뀌었을 수 있으니 알려 주기
            elif len( indicator_list ) < len( self.sectors ) :
                print( "확인 필요 : 업종" , len( indicator_list ) , "개만 받음" )
        # httpx.HTTPError : 연결 실패 , 시간 초과 같은 통신 오류
        except httpx.HTTPError as e :
            print( "KRX 연결 실패 :" , type( e ).__name__ )
            status = "실패"
        # 그 밖의 오류 ( 위에서 raise 한 응답 오류 등 )
        except Exception as e :
            print( "KRX 수집 실패 :" , e )
            status = "실패"

        # run ( 작업 회차 ) 표 한 줄 모양
        run = {
            "job"           : "KRX" ,
            "scheduled_for" : start_time.strftime( "%Y-%m-%d %H:%M:00" ) ,
            "status"        : status ,
            "created_at"    : dt.datetime.now().strftime( "%Y-%m-%d %H:%M:%S" )
        }
        return { "run" : run , "indicator_list" : indicator_list }


#----------------------------------------------------------------
# 클래스 밖
# 서비스 객체 생성
krx_service = KrxService()

# 이 파일을 직접 실행했을 때만 시험 수집
# 실행 : market-server 폴더에서  python krx_service.py
# 다른 날을 보고 싶으면 collect( "20261127" ) 처럼 거래일을 넣는다
if __name__ == "__main__" :
    result = krx_service.collect( )
    print( result['run'] )
    for indicator in result['indicator_list'] :
        print( indicator )
    print( "업종" , len( result['indicator_list'] ) , "개" )

    if config.DRY_RUN :
        file_name = save_json( "krx" , result )
        print( "시험 모드 : 서버1에 보내지 않고 파일로 저장 ==>>" , file_name )
