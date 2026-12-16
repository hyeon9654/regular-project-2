# AI 피드백 출처 붙이기 ( 12-15 , FeedbackService ) 시험
# Gemini , Redis , 서버1 , ONNX 모델 없이 돈다 ( 서버1 답 , Gemini 답 , 임베딩을 시험 값으로 바꿔 넣는다 )
# 실행 : ai-server 폴더에서 python -m unittest test_feedback_sources -v

import unittest
import datetime as dt
from unittest import mock

import numpy as np

from market.feedback_service import feedback_service


# 시험용 예측 하나 ( 12-10 대상 , 근거 이슈 4 ( 전기전자 , IT 서비스 ) , 5 ( 제약 ) )
def make_prediction() :
    return {
        "predictionId" : 3 , "targetDate" : "2026-12-10" ,
        "kospiDir" : "하락" , "kospiLo" : -1.5 , "kospiHi" : -0.2 , "kosdaqDir" : "하락" , "kosdaqLo" : -2.0 , "kosdaqHi" : -0.5 ,
        "reason" : "미 금리 반등으로 전기전자가 약할 것으로 봄" ,
        "kospiChange" : -0.64 , "kosdaqChange" : -1.06 , "totalScore" : 96.8 ,
        "scores" : [ { "item" : "코스피 방향" , "result" : "적중" , "points" : 30.00 } , { "item" : "코스피 범위" , "result" : "적중" , "points" : 18.80 } ] ,
        "basis" : [
            { "position" : 1 , "issueId" : 4 , "title" : "미 국채금리 반등" , "summary" : "성장주 부담" , "sectors" : "전기전자,IT 서비스" ,
              "messages" : [ { "messageId" : 100 , "channelId" : 1 , "sourceKey" : "a/1" , "body" : "미 10년물 금리 4.4% 재돌파, 성장주와 전기전자 부담" , "postedAt" : "2026-12-10T06:12:00" } ] } ,
            { "position" : 2 , "issueId" : 5 , "title" : "제약사 기술수출 공시 예고" , "summary" : "" , "sectors" : "제약" , "messages" : [ ] }
        ] ,
        "sectors" : [ { "code" : "업종:제약" , "value" : 0.40 } , { "code" : "업종:전기전자" , "value" : -1.10 } ] ,
        "dayIssues" : [ { "issueId" : 30 , "ranking" : 1 , "title" : "금리 반등에 반도체 약세" , "summary" : "" } ]
    }


# 후속 글 하나 ( issue_service.clean 을 거친 모양 : text 칸이 있다 )
def make_follow( message_id , channel , text ) :
    return { "messageId" : message_id , "channelId" : 2 , "sourceKey" : f"{channel}/{message_id}" , "body" : text , "text" : text ,
             "postedAt" : "2026-12-10T15:40:00" }


class NumberTest( unittest.TestCase ) :

    # 1. 숫자 찾기 : 쉼표 천 단위 , 부호 , 날짜 · 시각 · 순위 · 개수는 뺀다
    def test_numbers( self ) :
        found = feedback_service.numbers( "코스피 −0.64% , 외국인 4,346억 원 , 12월 10일 15:40 3위 이슈 , 후속 글 2개 , 2026-12-10" )
        self.assertEqual( found , [ ( 0.64 , 2 ) , ( 4346.0 , 0 ) ] )

    # 2. 허용 : 반올림해서 같으면 허용 , 10 이하 정수는 개수로 허용 , 출처에 없는 숫자는 안 됨
    def test_allowed( self ) :
        self.assertTrue( feedback_service.allowed( 1.7 , 1 , [ -1.71 ] ) )
        self.assertTrue( feedback_service.allowed( 1.71 , 2 , [ -1.71 ] ) )
        self.assertTrue( feedback_service.allowed( 3 , 0 , [ ] ) )
        self.assertFalse( feedback_service.allowed( 4.5 , 1 , [ -1.10 , 0.40 ] ) )
        self.assertFalse( feedback_service.allowed( 25 , 0 , [ 30.0 ] ) )


class SourceTest( unittest.TestCase ) :

    # 3. 출처 목록 : 지수 2 , 채점 1 , 업종 ( KRX 값이 있는 업종만 ) , 후속글 , 그날이슈 순서로 번호
    def test_build_sources( self ) :
        p = make_prediction()
        follows = { 4 : [ ( make_follow( 812 , "eqmirae" , "미 금리 반등에 전기전자 약세 마감" ) , 0.781 ) ] }
        sources = feedback_service.build_sources( p , follows )
        self.assertEqual( [ s['kind'] for s in sources ] , [ "지수" , "지수" , "채점" , "업종" , "후속글" , "업종" , "그날이슈" ] )
        self.assertEqual( [ s['no'] for s in sources ] , [ 1 , 2 , 3 , 4 , 5 , 6 , 7 ] )
        self.assertEqual( sources[3]['code'] , "업종:전기전자" )
        self.assertIn( "코스피 대비 -0.46%p" , sources[3]['text'] )
        self.assertEqual( sources[4]['messageId'] , 812 )
        self.assertEqual( sources[4]['channel'] , "eqmirae" )
        self.assertEqual( sources[6]['issueId'] , 30 )
        # 질문에 근거 이슈마다 후속 글 후보 번호가 들어간다
        prompt = feedback_service.prompt( p , sources )
        self.assertIn( "후속 글 후보 번호 : [5]" , prompt )
        self.assertIn( "5 . 근거 1 후속 글 후보 ( eqmirae 12-10 15:40" , prompt )

    # 4. 후속 글 찾기 : 기준 이상만 , 유사도 높은 순서 , 근거 이슈의 글 자신은 뺀다
    def test_find_follows( self ) :
        p = make_prediction()
        follow_list = [ make_follow( 100 , "a" , "근거 글 자신" ) , make_follow( 812 , "eqmirae" , "비슷한 글" ) ,
                        make_follow( 813 , "b" , "다른 글" ) , make_follow( 814 , "c" , "조금 비슷한 글" ) ]
        follow_vectors = feedback_service.normalize( [ [ 1 , 0 ] , [ 0.9 , 0.1 ] , [ 0 , 1 ] , [ 0.7 , 0.7 ] ] )
        with mock.patch( "market.feedback_service.embedder.embed" , return_value = np.array( [ [ 1.0 , 0.0 ] ] ) ) :
            picked = feedback_service.find_follows( p['basis'][0] , follow_list , follow_vectors )
        self.assertEqual( [ m['messageId'] for m , s in picked ] , [ 812 , 814 ] )
        self.assertGreater( picked[0][1] , picked[1][1] )
        # 근거 이슈에 글이 없으면 찾지 않는다
        self.assertEqual( feedback_service.find_follows( p['basis'][1] , follow_list , follow_vectors ) , [ ] )


class InspectTest( unittest.TestCase ) :

    def setUp( self ) :
        self.p = make_prediction()
        follows = { 4 : [ ( make_follow( 812 , "eqmirae" , "미 금리 반등에 전기전자 약세 마감" ) , 0.781 ) ] }
        self.sources = feedback_service.build_sources( self.p , follows )

    # 5. 문장 검사 : 맞는 문장만 남기고 , 없는 출처 번호 , 출처에 없는 숫자 , 출처 없는 문장은 문제로
    def test_sentences( self ) :
        answer = { "sentences" : [
            { "text" : "코스피는 -0.64% 내려 방향을 맞혔음." , "sources" : [ 1 , 3 ] } ,
            { "text" : "전기전자는 -1.1%로 코스피보다 약했음." , "sources" : [ 4 ] } ,
            { "text" : "범위 -1.5 ~ -0.2% 안에 들었음." , "sources" : [ 1 ] } ,
            { "text" : "외국인이 3,200억 원을 팔았음." , "sources" : [ 1 ] } ,
            { "text" : "반도체가 약했음." , "sources" : [ 99 ] } ,
            { "text" : "근거 없는 문장." , "sources" : [ ] } ] , "evaluations" : [ ] }
        result = feedback_service.inspect( self.p , self.sources , answer )
        self.assertEqual( [ text for text , refs in result['kept'] ] ,
                          [ "코스피는 -0.64% 내려 방향을 맞혔음." , "전기전자는 -1.1%로 코스피보다 약했음." , "범위 -1.5 ~ -0.2% 안에 들었음." ] )
        self.assertEqual( result['sentences'] , 6 )
        self.assertEqual( result['bad_numbers'] , 1 )
        self.assertEqual( result['bad_sources'] , 2 )

    # 6. 근거 이슈 판정 : 후속 글이 아닌 번호는 버리고 , 원인 언급은 고른 글 안의 출처가 있어야 , 이유가 걸리면 코드가 만든 이유
    def test_evaluations( self ) :
        answer = { "sentences" : [ ] , "evaluations" : [
            { "issueId" : 4 , "matches" : [ 5 , 7 ] , "cause" : "있음" , "causeSources" : [ 5 ] , "reason" : "금리 반등이 전기전자 약세 이유로 언급됨" , "reasonSources" : [ 5 ] } ,
            { "issueId" : 5 , "matches" : [ 5 ] , "cause" : "있음" , "causeSources" : [ 5 ] , "reason" : "제약 2.5% 상승" , "reasonSources" : [ 6 ] } ] }
        result = feedback_service.inspect( self.p , self.sources , answer )
        first , second = result['basis']
        self.assertEqual( ( first['fact'] , first['impact'] ) , ( "후속 글 있음" , "원인 언급" ) )
        self.assertEqual( first['matches'] , [ 5 ] )
        self.assertEqual( first['reason'] , "금리 반등이 전기전자 약세 이유로 언급됨 [5]" )
        # 이슈 5 의 후속 글 후보는 없다 ==>> 후속 글 없음 , 확인 못 함 , 이유의 2.5 는 출처에 없어 코드가 만든 이유
        self.assertEqual( ( second['fact'] , second['impact'] ) , ( "후속 글 없음" , "확인 못 함" ) )
        self.assertEqual( second['reason'] , "후속 글 없음. 제약 +0.40% ( 코스피 대비 +1.04%p ) [6]" )

    # 7. 원인 출처가 고른 글 밖이면 확인 못 함 , cause 없음이면 언급 없음
    def test_cause( self ) :
        def impact( cause , cause_sources ) :
            answer = { "sentences" : [ ] , "evaluations" : [ { "issueId" : 4 , "matches" : [ 5 ] , "cause" : cause ,
                                                              "causeSources" : cause_sources , "reason" : "" , "reasonSources" : [ ] } ] }
            return feedback_service.inspect( self.p , self.sources , answer )['basis'][0]['impact']
        self.assertEqual( impact( "있음" , [ 4 ] ) , "확인 못 함" )
        self.assertEqual( impact( "있음" , [ ] ) , "확인 못 함" )
        self.assertEqual( impact( "없음" , [ ] ) , "언급 없음" )


class FeedbackTest( unittest.TestCase ) :

    # Gemini 답 ( 처음 답은 숫자를 지어냄 , 다시 물은 답은 맞음 )
    BAD = { "sentences" : [ { "text" : "코스피는 -0.64% 내렸음." , "sources" : [ 1 ] } , { "text" : "전기전자는 -4.5% 급락했음." , "sources" : [ 4 ] } ,
                            { "text" : "반도체 약세." , "sources" : [ 42 ] } ] ,
            "evaluations" : [ { "issueId" : 4 , "matches" : [ 5 ] , "cause" : "있음" , "causeSources" : [ 5 ] , "reason" : "금리 반등이 이유로 언급됨" , "reasonSources" : [ 5 ] } ] }
    GOOD = { "sentences" : [ { "text" : "코스피는 -0.64% 내렸음." , "sources" : [ 1 ] } , { "text" : "전기전자는 -1.10%로 약했음." , "sources" : [ 4 ] } ,
                             { "text" : "총점은 96.8점." , "sources" : [ 3 ] } ] ,
             "evaluations" : [ { "issueId" : 4 , "matches" : [ 5 ] , "cause" : "있음" , "causeSources" : [ 5 ] , "reason" : "금리 반등이 이유로 언급됨" , "reasonSources" : [ 5 ] } ] }

    def follows( self ) :
        return { 4 : [ ( make_follow( 812 , "eqmirae" , "미 금리 반등에 전기전자 약세 마감" ) , 0.781 ) ] , 5 : [ ] }

    # 8. 처음 답이 틀리면 한 번 다시 묻고 , 검사 기록은 처음 답의 걸린 수 , 피드백 글에는 출처 번호
    def test_retry( self ) :
        with mock.patch( "market.feedback_service.server1_client.ask_json" , side_effect = [ self.BAD , self.GOOD ] ) as ask :
            result = feedback_service.feedback_one( make_prediction() , self.follows() )
        self.assertEqual( ask.call_count , 2 )
        self.assertIn( "[앞 답의 문제]" , ask.call_args_list[1].args[0] )
        self.assertEqual( result['feedback'] , "코스피는 -0.64% 내렸음. [1] 전기전자는 -1.10%로 약했음. [4] 총점은 96.8점. [3]" )
        self.assertEqual( result['quality'] , { "sentences" : 3 , "dropped" : 0 , "retries" : 1 , "badSources" : 1 , "badNumbers" : 1 } )
        self.assertEqual( result['basis'][0]['impact'] , "원인 언급" )
        follow = [ f for f in result['footnotes'] if f['kind'] == "후속글" ][0]
        self.assertTrue( follow['confirmed'] )
        self.assertEqual( follow['similarity'] , 0.781 )
        self.assertFalse( [ f for f in result['footnotes'] if f['kind'] == "지수" ][0]['confirmed'] )

    # 9. 두 번 다 남는 문장이 2개 미만이면 만들지 못한 것으로 ( 판정과 출처는 그대로 남긴다 )
    def test_fallback( self ) :
        bad = { "sentences" : [ { "text" : "전기전자 -4.5%." , "sources" : [ 4 ] } ] , "evaluations" : [ ] }
        with mock.patch( "market.feedback_service.server1_client.ask_json" , side_effect = [ bad , bad ] ) :
            result = feedback_service.feedback_one( make_prediction() , self.follows() )
        self.assertEqual( result['feedback'] , feedback_service.fallback )
        self.assertEqual( result['quality']['dropped'] , 1 )
        self.assertEqual( [ b['fact'] for b in result['basis'] ] , [ "후속 글 없음" , "후속 글 없음" ] )

    # 10. 전체 실행 : 서버1 예측 , 후속 글 후보 , ONNX 임베딩 , Gemini 를 바꿔 넣고 결과 모양 확인 ( 같은 날 글은 한 번만 받는다 )
    def test_build_result( self ) :
        p = make_prediction()
        follow_messages = [ { "messageId" : 812 , "channelId" : 2 , "sourceKey" : "eqmirae/812" ,
                              "body" : "미 금리 반등에 전기전자 약세 마감 , 반도체 중심 매도" , "postedAt" : "2026-12-10T15:40:00" } ]

        # 임베딩 : 근거 글과 후속 글을 같은 방향으로 ( 유사도 1 )
        def embed( texts ) :
            return np.array( [ [ 1.0 , 0.0 ] for t in texts ] )

        with mock.patch( "market.feedback_service.server1_client.feedback_targets" , return_value = [ p , dict( p , predictionId = 4 ) ] ) , \
             mock.patch( "market.feedback_service.server1_client.feedback_messages" , return_value = follow_messages ) as messages , \
             mock.patch( "market.feedback_service.server1_client.ask_json" , return_value = self.GOOD ) , \
             mock.patch( "market.feedback_service.embedder.embed" , side_effect = embed ) :
            result = feedback_service.build_result( dt.datetime( 2026 , 12 , 11 , 8 , 40 ) , retry_errors = True )

        self.assertEqual( result['status'] , "성공" )
        self.assertEqual( messages.call_count , 1 )
        self.assertEqual( [ x['predictionId'] for x in result['predictions'] ] , [ 3 , 4 ] )
        first = result['predictions'][0]
        self.assertEqual( set( first.keys() ) , { "predictionId" , "feedback" , "basis" , "footnotes" , "quality" } )
        self.assertEqual( [ f['no'] for f in first['footnotes'] ] , list( range( 1 , len( first['footnotes'] ) + 1 ) ) )

    # 11. 예측 하나가 Gemini 오류로 실패하면 그 예측만 빼고 성공 , 모두 실패하면 오류 ( 작업 큐가 다시 한다 )
    def test_skip_failed_prediction( self ) :
        p = make_prediction()
        p['basis'] = [ dict( b , messages = [ ] ) for b in p['basis'] ]
        with mock.patch( "market.feedback_service.server1_client.feedback_targets" , return_value = [ p , dict( p , predictionId = 4 ) ] ) , \
             mock.patch( "market.feedback_service.server1_client.feedback_messages" , return_value = [ ] ) , \
             mock.patch( "market.feedback_service.server1_client.ask_json" , side_effect = [ Exception( "질문 응답 오류 502" ) , self.GOOD , self.GOOD ] ) :
            result = feedback_service.build_result( dt.datetime( 2026 , 12 , 11 , 8 , 40 ) , retry_errors = True )
        self.assertEqual( result['status'] , "성공" )
        self.assertEqual( [ x['predictionId'] for x in result['predictions'] ] , [ 4 ] )

        with mock.patch( "market.feedback_service.server1_client.feedback_targets" , return_value = [ p ] ) , \
             mock.patch( "market.feedback_service.server1_client.feedback_messages" , return_value = [ ] ) , \
             mock.patch( "market.feedback_service.server1_client.ask_json" , side_effect = Exception( "질문 응답 오류 502" ) ) :
            with self.assertRaises( Exception ) :
                feedback_service.build_result( dt.datetime( 2026 , 12 , 11 , 8 , 40 ) , retry_errors = True )


if __name__ == "__main__" :
    unittest.main()
