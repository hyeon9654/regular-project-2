# 서버3 시황 작업 입구 ( market/controller.py , 12-16 ) 시험
# 서비스는 시험 값으로 바꿔 넣는다 ( Gemini , Redis , 서버1 , ONNX 모델 없이 돈다 )
# 실행 : ai-server 폴더에서 python -m unittest test_market_controller -v

import unittest
import datetime as dt
import io
import contextlib
from unittest import mock

from market import controller
import job_worker


class ControllerTest( unittest.TestCase ) :

    # 1. 이슈 묶기 : 회차 시각 글자를 날짜시간으로 바꿔 서비스에 넘기고 , 서비스 결과를 그대로 돌려준다
    def test_issues( self ) :
        result = { "scheduledFor" : "2026-12-16T16:05:00" , "status" : "성공" , "issues" : [ ] }
        with mock.patch.object( controller.issue_service , "build_result" , return_value = result ) as build :
            answer = controller.issues( { "runId" : 90 , "scheduledFor" : "2026-12-16T16:05:00" , "submittedAt" : "2026-12-16T16:05:00.123" } )
        build.assert_called_once_with( dt.datetime( 2026 , 12 , 16 , 16 , 5 ) , retry_errors = True )
        self.assertIs( answer , result )

    # 2. AI 피드백 : 이슈 묶기와 같은 모양
    def test_feedback( self ) :
        result = { "scheduledFor" : "2026-12-16T08:40:00" , "status" : "자료 없음" , "predictions" : [ ] }
        with mock.patch.object( controller.feedback_service , "build_result" , return_value = result ) as build :
            answer = controller.feedback( { "runId" : 91 , "scheduledFor" : "2026-12-16T08:40:00" , "submittedAt" : "2026-12-16T08:40:00" } )
        build.assert_called_once_with( dt.datetime( 2026 , 12 , 16 , 8 , 40 ) , retry_errors = True )
        self.assertIs( answer , result )

    # 3. 이슈 묶기 , AI 피드백 오류는 그대로 일으킨다 ( job_worker.py 가 3번까지 다시 한다 )
    def test_batch_error_raises( self ) :
        with mock.patch.object( controller.issue_service , "build_result" , side_effect = RuntimeError( "서버1 이 답하지 않음" ) ) :
            with self.assertRaises( RuntimeError ) :
                controller.issues( { "scheduledFor" : "2026-12-16T16:05:00" } )

    # 4. AI 도우미 : 사용자 번호와 대화를 서비스에 넘기고 답을 그대로 돌려준다
    def test_assistant( self ) :
        messages = [ { "who" : "me" , "text" : "오늘 반도체 이슈 알려줘" } ]
        reply = { "text" : "오늘은 ..." , "tools" : [ "이슈 찾기" ] }
        with mock.patch.object( controller.assistant_service , "answer" , return_value = reply ) as answer :
            result = controller.assistant( { "userId" : 1 , "messages" : messages } )
        answer.assert_called_once_with( 1 , messages )
        self.assertIs( result , reply )

    # 5. AI 도우미 오류 : 다시 하지 않고 답 없음 , 로그에는 오류 종류만 ( 질문 글은 남기지 않는다 )
    def test_assistant_error( self ) :
        messages = [ { "who" : "me" , "text" : "비밀 질문 글" } ]
        output = io.StringIO()
        with mock.patch.object( controller.assistant_service , "answer" , side_effect = ValueError( "비밀 질문 글" ) ) :
            # contextlib.redirect_stdout : print 로 찍히는 글을 화면 대신 output 에 모은다
            with contextlib.redirect_stdout( output ) :
                result = controller.assistant( { "userId" : 1 , "messages" : messages } )
        self.assertEqual( result , { "text" : None , "tools" : [ ] } )
        self.assertIn( "ValueError" , output.getvalue() )
        self.assertNotIn( "비밀 질문 글" , output.getvalue() )


class JobWorkerTest( unittest.TestCase ) :

    # 6. job_worker.py 의 세 함수는 payload 를 컨트롤러에 넘기기만 한다
    def test_hands_over_to_controller( self ) :
        payload = { "scheduledFor" : "2026-12-16T16:05:00" }
        for worker , name in [ ( job_worker.collect , "issues" ) , ( job_worker.feedback , "feedback" ) , ( job_worker.assistant , "assistant" ) ] :
            with self.subTest( name = name ) :
                with mock.patch.object( controller , name , return_value = { "ok" : name } ) as handler :
                    self.assertEqual( worker( payload ) , { "ok" : name } )
                handler.assert_called_once_with( payload )


if __name__ == "__main__" :
    unittest.main()
