# 텔레그램 수집 서비스
# 하는 일 : 공개 채널에 올라온 글을 모아 온다 ( 하루 세 번 : 07:00 , 11:50 , 16:00 )
# 받은 글은 시황 DB 의 message ( 원문 ) 표 한 줄 모양으로 만든다
#   { "channel" : 채널주소 , "source_key" : "채널/글번호" , "body" : 본문 , "posted_at" : 게시 시각 }

# 라이브러리 설치
# pip install telethon
# Telethon : 텔레그램 계정으로 로그인해서 채널 글을 읽는 라이브러리 ( 비동기 )
#   - 처음 실행할 때 터미널에서 휴대폰 번호 , 텔레그램 앱으로 온 로그인 코드를 직접 입력
#   - 로그인하면 data/telegram.session 파일이 생기고 , 다음부터는 묻지 않음
#   *** .session 파일 = 텔레그램 계정에 로그인된 상태 그 자체 ==>> git , 채팅에 절대 올리지 않음 ***

# 비동기 라이브러리 ( 공부할 때 playwright 에서 쓴 것과 같음 )
import asyncio
# 텔레그램 클라이언트
from telethon import TelegramClient
# 날짜 , 시간
import datetime as dt
import os
# .env 에서 읽어 둔 설정
import config
# 시험 모드일 때 결과를 파일로 저장 ( dry_run.py )
from dry_run import save_json

# 한국 시간 ( UTC + 9시간 )
# 텔레그램은 글 시각을 세계 표준시 ( UTC ) 로 주기 때문에 한국 시간으로 바꿔서 저장한다
KST = dt.timezone( dt.timedelta( hours = 9 ) )


class TelegramService :
    # 생성자
    def __init__( self ) :
        self.api_id = config.TELEGRAM_API_ID
        self.api_hash = config.TELEGRAM_API_HASH
        # 세션 파일 위치 ( data/telegram ==>> data/telegram.session )
        self.session = config.TELEGRAM_SESSION
        # 시험용 채널 목록 : "abc_news,xyz_market" ==>> [ "abc_news" , "xyz_market" ]
        # 나중에는 서버1 의 channel ( 텔레그램 채널 ) 표에서 수집 여부가 켜진 채널을 받아 온다
        self.channels = [ c.strip() for c in config.TELEGRAM_TEST_CHANNELS.split( "," ) if c.strip() != "" ]

    # 글 모으기 + 작업 기록 ( run ) 만들기
    # async def : 비동기 함수 ( 텔레그램 서버와 주고받는 동안 기다리는 함수 )
    # hours : 지금부터 몇 시간 전 글까지 , limit : 채널마다 최대 몇 개
    async def collect( self , hours = 24 , limit = 100 ) :
        # 작업 시작 시각
        start_time = dt.datetime.now()
        # 이 시각보다 오래된 글은 모으지 않음 ( 텔레그램 글 시각과 비교하려고 UTC 로 만든다 )
        since = dt.datetime.now( dt.timezone.utc ) - dt.timedelta( hours = hours )

        message_list = [ ]
        status = "성공"
        try :
            # 세션 파일을 둘 data 폴더 만들기
            os.makedirs( "data" , exist_ok = True )
            # TelegramClient( 세션파일 , api_id , api_hash ) : 텔레그램 접속 객체
            client = TelegramClient( self.session , int( self.api_id ) , self.api_hash )

            # async with : 블록 안에서는 로그인된 상태 , 블록이 끝나면 접속을 닫아 줌
            # ( 세션 파일이 없으면 여기서 휴대폰 번호와 로그인 코드를 물어봄 )
            async with client :
                if len( self.channels ) == 0 :
                    print( "시험 채널이 없음 : .env 의 TELEGRAM_TEST_CHANNELS 를 채워 주세요" )

                for channel in self.channels :
                    # 채널 하나가 잘못되어도 ( 주소 오타 등 ) 나머지 채널은 계속 모으기
                    try :
                        # async for : 비동기로 글을 하나씩 받아 오는 반복문 ( 최신 글부터 )
                        async for message in client.iter_messages( channel , limit = limit ) :
                            # 기준 시각보다 오래된 글이 나오면 이 채널은 끝
                            if message.date < since :
                                break
                            # 본문은 글자만 저장
                            # message.text     : 굵은 글씨가 **글자** , 링크가 [글자](주소) 처럼 기호로 섞여 나옴
                            # message.raw_text : 꾸밈 기호 없이 글자만
                            # 사진만 있고 글이 없으면 건너뛰기
                            if not message.raw_text :
                                continue

                            message_list.append( {
                                "channel"    : channel ,
                                "source_key" : f"{channel}/{message.id}" ,   # 같은 글이 두 번 들어오지 않게 하는 키
                                "body"       : message.raw_text ,
                                "posted_at"  : message.date.astimezone( KST ).strftime( "%Y-%m-%d %H:%M:%S" ) ,
                                # 아래 두 개는 DB 에 넣지 않고 , 이슈 점수 계산에만 쓴다
                                "views"      : message.views or 0 ,      # 조회수 ( 없으면 0 )
                                "forwards"   : message.forwards or 0     # 전달수 ( 없으면 0 )
                            } )
                    except Exception as e :
                        print( "채널 건너뜀 :" , channel , e )

            if len( message_list ) == 0 :
                status = "자료 없음"
        except Exception as e :
            print( "텔레그램 수집 실패 :" , e )
            status = "실패"

        # run ( 작업 회차 ) 표 한 줄 모양
        run = {
            "job"           : "텔레그램" ,
            "scheduled_for" : start_time.strftime( "%Y-%m-%d %H:%M:00" ) ,
            "status"        : status ,
            "created_at"    : dt.datetime.now().strftime( "%Y-%m-%d %H:%M:%S" )
        }
        return { "run" : run , "message_list" : message_list }


#----------------------------------------------------------------
# 클래스 밖
# 서비스 객체 생성
telegram_service = TelegramService()

# 이 파일을 직접 실행했을 때만 시험 수집
# 실행 : market-server 폴더에서  python telegram_service.py
if __name__ == "__main__" :
    # *** asyncio.run( 비동기함수() ) : 비동기 함수를 실행하고 끝날 때까지 기다림 ***
    result = asyncio.run( telegram_service.collect( ) )
    print( result['run'] )
    for message in result['message_list'] :
        # 본문이 길어서 앞 40자만 보여 주기 , 줄바꿈은 빈칸으로
        print( message['posted_at'] , message['source_key'] , message['body'][0:40].replace( "\n" , " " ) )
    print( "글" , len( result['message_list'] ) , "개" )

    if config.DRY_RUN :
        file_name = save_json( "telegram" , result )
        print( "시험 모드 : 서버1에 보내지 않고 파일로 저장 ==>>" , file_name )
