# 이슈 묶기의 앞 회차 답 물려받기 ( IssueService.reuse , remember , summarize ) 시험 ( 12-22 10분마다 묶기 )
# Gemini , Redis , 서버1 , 임베딩 없이 돈다 ( 글 묶기와 서버1 질문을 시험 값으로 바꿔 끼운다 )
# 실행 : ai-server 폴더에서 python -m unittest test_issue_reuse -v

import unittest
import datetime as dt
from unittest import mock

import market.issue_service as issue_module
from market.issue_service import IssueService

WHEN = dt.datetime( 2026 , 12 , 22 , 8 , 5 )


# 시험용 후보 ( no : 후보 번호 , ids : 묶은 글 번호들 )
def make_issue( no , ids ) :
    return { "no" : no , "messages" : [ { "messageId" : i , "channelId" : 1 , "posted" : WHEN } for i in ids ] }


# 시험용 Gemini 답
def make_answer( no , title , same = 0 ) :
    return { "no" : no , "title" : title , "summary" : title + " 요약" , "sectors" : [ ] , "stocks" : [ ] , "market" : True , "same" : same }


class ReuseTest( unittest.TestCase ) :

    def setUp( self ) :
        self.service = IssueService()

    # 1. 글이 절반 이상 겹치는 앞 회차 후보가 있으면 그 답을 물려받고 , 없으면 새 후보
    def test_reuse_by_overlap( self ) :
        self.service.memo = [ { "ids" : { 1 , 2 , 3 } , "answer" : make_answer( 7 , "국채금리 반등" ) , "same_ids" : None } ]
        issue_list = [ make_issue( 1 , [ 2 , 3 , 4 ] ) , make_issue( 2 , [ 9 ] ) , make_issue( 3 , [ 3 , 10 , 11 , 12 ] ) ]
        answer_map , new_list = self.service.reuse( issue_list )

        # 1번 : 3개 중 2개 겹침 ( 0.67 ) ==>> 물려받음 , 번호는 이번 회차 번호로
        self.assertEqual( answer_map[1]['title'] , "국채금리 반등" )
        self.assertEqual( answer_map[1]['no'] , 1 )
        # 2번 : 안 겹침 , 3번 : 작은 쪽 3개 중 1개 ( 0.33 ) ==>> 새 후보
        self.assertEqual( [ issue['no'] for issue in new_list ] , [ 2 , 3 ] )
        # 기억 속 답은 바뀌지 않는다
        self.assertEqual( self.service.memo[0]['answer']['no'] , 7 )

    # 2. 같은 소식이라고 했던 앞 이슈가 이번 회차에서 앞 번호면 그 번호 , 뒤 번호면 0
    def test_reuse_same( self ) :
        self.service.memo = [
            { "ids" : { 1 , 2 } , "answer" : make_answer( 1 , "삼성전자 실적" ) , "same_ids" : None } ,
            { "ids" : { 5 , 6 } , "answer" : make_answer( 2 , "삼성전자 영업이익" , same = 1 ) , "same_ids" : { 1 , 2 } } ]

        answer_map , new_list = self.service.reuse( [ make_issue( 1 , [ 1 , 2 , 3 ] ) , make_issue( 2 , [ 5 , 6 , 7 ] ) ] )
        self.assertEqual( answer_map[2]['same'] , 1 )
        self.assertEqual( new_list , [ ] )

        # 순서가 바뀌어 같은 소식인 이슈가 뒤 번호면 합치지 않는다 ( same 은 앞 번호만 )
        answer_map , new_list = self.service.reuse( [ make_issue( 1 , [ 5 , 6 , 7 ] ) , make_issue( 2 , [ 1 , 2 , 3 ] ) ] )
        self.assertEqual( answer_map[1]['same'] , 0 )

    # 3. 답이 있는 후보만 기억하고 , 같은 소식은 글 번호로 기억한다 , 예전 회차를 다시 실행하면 기억을 바꾸지 않는다
    def test_remember( self ) :
        issue_list = [ make_issue( 1 , [ 1 , 2 ] ) , make_issue( 2 , [ 5 , 6 ] ) , make_issue( 3 , [ 8 ] ) ]
        answer_map = { 1 : make_answer( 1 , "가" ) , 2 : make_answer( 2 , "나" , same = 1 ) }
        self.service.remember( issue_list , answer_map , WHEN )
        self.assertEqual( len( self.service.memo ) , 2 )
        self.assertEqual( self.service.memo[1]['same_ids'] , { 1 , 2 } )

        self.service.remember( [ make_issue( 1 , [ 30 ] ) ] , { 1 : make_answer( 1 , "옛 회차" ) } , WHEN - dt.timedelta( minutes = 10 ) )
        self.assertEqual( [ x['answer']['title'] for x in self.service.memo ] , [ "가" , "나" ] )

    # 4. 질문에는 이미 정리한 이슈의 제목만 , 새 후보의 글을 넣고 , 답은 물어본 새 후보 번호만 쓴다
    def test_summarize_new_only( self ) :
        box = { }
        def fake_ask( prompt , schema ) :
            box['prompt'] = prompt
            return { "issues" : [ make_answer( 1 , "다시 답한 옛 이슈" ) , make_answer( 2 , "새 이슈 제목" , same = 1 ) ] }
        known = make_issue( 1 , [ 1 ] )
        new = make_issue( 2 , [ 2 ] )
        new['messages'][0]['text'] = "새로 올라온 글 본문입니다 반도체 수출 증가"
        with mock.patch.object( issue_module.server1_client , "ask_json" , side_effect = fake_ask ) :
            result = self.service.summarize( [ new ] , [ known ] , { 1 : make_answer( 1 , "이미 정리한 제목" ) } )

        self.assertIn( "[이슈 1] 이미 정리한 제목" , box['prompt'] )
        self.assertIn( "새로 올라온 글 본문입니다" , box['prompt'] )
        self.assertEqual( list( result.keys() ) , [ 2 ] )
        self.assertEqual( result[2]['same'] , 1 )


class RoundTest( unittest.TestCase ) :

    # 5. 10분마다 세 회차 : 첫 회차는 후보 2개를 모두 묻고 , 새 글로 후보가 하나 늘면 그것만 묻고 , 그대로면 Gemini 를 부르지 않는다
    def test_three_rounds( self ) :
        service = IssueService()
        asked = [ ]

        # 글 : 본문 앞 글자가 묶음 이름 ( A , B , C ) , 20자가 넘어야 묶기에 들어간다
        def message( no , group ) :
            return { "messageId" : no , "channelId" : no % 3 + 1 , "sourceKey" : f"ch/{no}" , "body" : f"{group} 그룹 시황 글 번호 {no} 입니다 내용이 충분히 길다" , "postedAt" : "2026-12-22T07:30:00" }

        # 글 묶기 : 본문 첫 글자로 나눈다 ( 임베딩 대신 )
        def fake_group( message_list ) :
            groups = { }
            for m in message_list :
                groups.setdefault( m['text'][0] , [ ] ).append( m )
            return list( groups.values() )

        def fake_ask( prompt , schema ) :
            nos = [ int( line.split( "]" )[0].replace( "[이슈 " , "" ) ) for line in prompt.split( "[새 이슈]\n" )[-1].splitlines() if line.startswith( "[이슈 " ) ]
            asked.append( nos )
            return { "issues" : [ make_answer( no , f"제목 {no}" ) for no in nos ] }

        round1 = [ message( 1 , "A" ) , message( 2 , "A" ) , message( 3 , "A" ) , message( 4 , "B" ) , message( 5 , "B" ) ]
        round2 = round1 + [ message( 6 , "C" ) , message( 7 , "C" ) ]
        rounds = [ round1 , round2 , round2 ]

        with mock.patch.object( service , "group" , side_effect = fake_group ) , \
             mock.patch.object( issue_module.server1_client , "messages" , side_effect = rounds ) , \
             mock.patch.object( issue_module.server1_client , "ask_json" , side_effect = fake_ask ) :
            results = [ service.build_result( WHEN + dt.timedelta( minutes = 10 * i ) ) for i in range( 3 ) ]

        # 1회차 : A ( 글 3개 ) , B 를 모두 묻는다 , 2회차 : 새로 생긴 C 만 , 3회차 : 묻지 않는다
        self.assertEqual( len( asked ) , 2 )
        self.assertEqual( len( asked[0] ) , 2 )
        self.assertEqual( len( asked[1] ) , 1 )
        # 세 회차 모두 성공 , 3회차 제목은 앞 회차에서 물려받은 것
        self.assertEqual( [ r['status'] for r in results ] , [ "성공" ] * 3 )
        self.assertEqual( len( results[2]['issues'] ) , 3 )
        self.assertTrue( all( issue['title'].startswith( "제목 " ) for issue in results[2]['issues'] ) )


if __name__ == "__main__" :
    unittest.main()
