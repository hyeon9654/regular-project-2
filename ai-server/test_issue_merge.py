# 이슈 묶기의 같은 소식 합치기 ( IssueService.merge ) 시험
# Gemini , Redis , 서버1 없이 돈다 ( 이슈와 Gemini 답을 시험 값으로 만들어 넣는다 )
# 실행 : ai-server 폴더에서 python -m unittest test_issue_merge -v

import unittest
import datetime as dt

from market.issue_service import issue_service

# 회차 시각 ( 글을 모두 이 시각에 올린 것으로 만들면 글 하나가 딱 1점 )
WHEN = dt.datetime( 2026 , 12 , 11 , 16 , 5 )


# 시험용 이슈 하나 ( no : 후보 번호 , channels : 글마다 올린 채널 번호 )
def make_issue( no , channels ) :
    messages = [ ]
    for i , channel_id in enumerate( channels ) :
        messages.append( { "messageId" : no * 100 + i , "channelId" : channel_id , "posted" : WHEN } )
    return { "no" : no , "messages" : messages , "raw_score" : issue_service.score( messages , WHEN ) }


class MergeTest( unittest.TestCase ) :

    # 1. same 이 앞 번호면 그 이슈에 합치고 , 점수는 합친 글로 다시 ( 글 2개 , 채널 2곳 ==>> 2 x 1.5 = 3 )
    def test_merge_into_earlier( self ) :
        issue_list = [ make_issue( 1 , [ 1 ] ) , make_issue( 2 , [ 2 ] ) ]
        result = issue_service.merge( issue_list , { 2 : { "same" : 1 } } , WHEN )
        self.assertEqual( [ issue['no'] for issue in result ] , [ 1 ] )
        self.assertEqual( sorted( m['messageId'] for m in result[0]['messages'] ) , [ 100 , 200 ] )
        self.assertAlmostEqual( result[0]['raw_score'] , 3.0 )

    # 2. 이어서 합치기 : 3 ==>> 2 , 2 ==>> 1 이면 3 도 1 로 간다
    def test_merge_chain( self ) :
        issue_list = [ make_issue( 1 , [ 1 ] ) , make_issue( 2 , [ 1 ] ) , make_issue( 3 , [ 1 ] ) ]
        result = issue_service.merge( issue_list , { 2 : { "same" : 1 } , 3 : { "same" : 2 } } , WHEN )
        self.assertEqual( [ issue['no'] for issue in result ] , [ 1 ] )
        self.assertEqual( len( result[0]['messages'] ) , 3 )

    # 3. 잘못된 same 은 무시 ( 0 , 자기 번호 , 뒤 번호 , 후보에 없는 번호 , 글자 , True )
    def test_ignore_bad_same( self ) :
        for same in [ 0 , 2 , 3 , 9 , "1" , True , None ] :
            issue_list = [ make_issue( 1 , [ 1 ] ) , make_issue( 2 , [ 2 ] ) , make_issue( 3 , [ 3 ] ) ]
            result = issue_service.merge( issue_list , { 2 : { "same" : same } } , WHEN )
            self.assertEqual( [ issue['no'] for issue in result ] , [ 1 , 2 , 3 ] , f"same = {same!r}" )

    # 4. Gemini 가 실패해서 답이 없으면 그대로
    def test_no_answer( self ) :
        issue_list = [ make_issue( 1 , [ 1 , 1 ] ) , make_issue( 2 , [ 2 ] ) ]
        result = issue_service.merge( issue_list , { } , WHEN )
        self.assertEqual( [ issue['no'] for issue in result ] , [ 1 , 2 ] )
        self.assertAlmostEqual( result[0]['raw_score'] , 2.0 )

    # 5. 합친 점수로 다시 줄 세우기 ( 1번 3점 , 2번 1점 + 3번 2점 합치면 글 3개 채널 2곳 ==>> 4.5 점으로 1등 )
    def test_resort_after_merge( self ) :
        issue_list = [ make_issue( 1 , [ 1 , 1 , 1 ] ) , make_issue( 2 , [ 2 ] ) , make_issue( 3 , [ 3 , 3 ] ) ]
        result = issue_service.merge( issue_list , { 3 : { "same" : 2 } } , WHEN )
        self.assertEqual( [ issue['no'] for issue in result ] , [ 2 , 1 ] )
        self.assertAlmostEqual( result[0]['raw_score'] , 4.5 )


if __name__ == "__main__" :
    unittest.main()
