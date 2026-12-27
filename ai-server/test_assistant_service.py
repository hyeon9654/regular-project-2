# 서버3 시황 AI 도우미 ( market/assistant_service.py ) 시험 , 12-24 오늘 날짜 안내
# 서버1 도구 대화 ( chat ) 는 시험 값으로 바꿔 넣는다 ( Gemini , Redis , 서버1 없이 돈다 )
# 실행 : ai-server 폴더에서 python -m unittest test_assistant_service -v

import unittest
import datetime as dt
from unittest import mock

from market.assistant_service import assistant_service
from market import assistant_service as assistant_module


class AssistantServiceTest( unittest.TestCase ) :

    # 1. 오늘 날짜 안내 : 한국 날짜와 요일을 넣는다
    def test_today_line( self ) :
        now = dt.datetime( 2026 , 12 , 24 , 2 , 50 , tzinfo = dt.timezone( dt.timedelta( hours = 9 ) ) )
        line = assistant_service.today_line( now )
        self.assertIn( "오늘은 2026년 12월 24일 ( 목 ) 이야." , line )
        self.assertIn( "대상일" , line )

    # 2. UTC 로 도는 서버에서도 한국 날짜 ( UTC 12-23 18:00 = 한국 12-24 03:00 )
    def test_today_line_korea_date( self ) :
        utc = dt.datetime( 2026 , 12 , 23 , 18 , 0 , tzinfo = dt.timezone.utc )
        korea = utc.astimezone( dt.timezone( dt.timedelta( hours = 9 ) ) )
        self.assertIn( "12월 24일 ( 목 )" , assistant_service.today_line( korea ) )

    # 3. 질문하면 Gemini 에 보내는 안내 글이 규칙 + 오늘 날짜 , 도구를 안 쓴 답은 도구 목록이 비어 있다
    def test_answer_sends_today( self ) :
        content = { "role" : "model" , "parts" : [ { "text" : "종목 추천은 해 드릴 수 없습니다." } ] }
        with mock.patch.object( assistant_module.server1_client , "chat" , return_value = content ) as chat :
            result = assistant_service.answer( 1 , [ { "who" : "me" , "text" : "삼성전자 지금 사도 돼?" } ] )
        system = chat.call_args.args[0]
        self.assertTrue( system.startswith( assistant_service.system ) )
        self.assertIn( "- 오늘은 " , system )
        self.assertEqual( result , { "text" : "종목 추천은 해 드릴 수 없습니다." , "tools" : [ ] } )


if __name__ == "__main__" :
    unittest.main()
