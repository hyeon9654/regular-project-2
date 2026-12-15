# 이슈 묶기 임베딩 ( Embedder ) 시험
# Gemini , Redis , 서버1 없이 돈다 ( 모델 파일이 없으면 ONNX 시험 3 , 4 는 건너뛴다 )
# 실행 : ai-server 폴더에서 python -m unittest test_embedder -v

import unittest
# 진짜 함수 대신 가짜를 잠깐 끼워 넣기 ( 서버1 , 임베딩을 부르지 않고 시험하려고 )
from unittest import mock
import datetime as dt
from pathlib import Path

import numpy as np

from market.embedder import Embedder , embedder
from market.issue_service import issue_service


class EmbedderTest( unittest.TestCase ) :

    # 1. 모델 폴더에 파일이 없으면 서버1 Gemini 임베딩으로 넘긴다
    def test_fallback_without_model( self ) :
        empty = Embedder()
        empty.model_dir = Path( "없는_폴더" )
        with mock.patch( "market.embedder.server1_client.embed" , return_value = [ [ 1.0 , 0.0 ] , [ 0.0 , 1.0 ] ] ) as gemini :
            vectors = empty.embed( [ "글 하나" , "글 둘" ] )
        gemini.assert_called_once_with( [ "글 하나" , "글 둘" ] )
        self.assertEqual( vectors.shape , ( 2 , 2 ) )

    # 2. 글이 없으면 아무것도 부르지 않고 빈 결과
    def test_empty_list( self ) :
        with mock.patch( "market.embedder.server1_client.embed" ) as gemini :
            self.assertEqual( embedder.embed( [ ] ).shape , ( 0 , 768 ) )
        gemini.assert_not_called()

    # 3. ONNX : 글마다 길이 1 인 768차원 벡터 , 같은 소식끼리가 다른 소식보다 가깝다
    @unittest.skipUnless( embedder.ready() , "모델 파일 없음 ( ai-server/market/model )" )
    def test_onnx_vectors( self ) :
        texts = [ "12월 1~10일 수출 377억달러 역대 최대, 반도체 181억달러" ,
                  "12월 초순 수출 역대 최대 기록, 반도체 수출이 3.4배로 늘어" ,
                  "트럼프, 소셜미디어에 미 연준이 시장을 죽이고 있다고 비판" ]
        with mock.patch( "market.embedder.server1_client.embed" ) as gemini :
            X = embedder.embed( texts )
        gemini.assert_not_called()
        self.assertEqual( X.shape , ( 3 , 768 ) )
        np.testing.assert_allclose( np.linalg.norm( X , axis = 1 ) , 1.0 , atol = 1e-4 )
        self.assertGreater( X[0] @ X[1] , X[0] @ X[2] )

    # 4. ONNX : 다른 글과 함께 넣어도 ( 빈칸 채우기 ) 혼자 넣은 것과 같은 벡터
    @unittest.skipUnless( embedder.ready() , "모델 파일 없음 ( ai-server/market/model )" )
    def test_onnx_padding( self ) :
        short = "코스피 하락"
        alone = embedder.embed( [ short ] )[0]
        together = embedder.embed( [ "원/달러 환율이 1,400원을 넘어서며 외국인 매도가 이어졌다" , short ] )[1]
        self.assertGreater( float( alone @ together ) , 0.9999 )

    # 5. 이슈 묶기 group 은 서버1 이 아니라 embedder 로 벡터를 만든다
    def test_group_uses_embedder( self ) :
        posted = dt.datetime( 2026 , 12 , 11 , 9 , 0 )
        message_list = [ { "messageId" : i , "channelId" : 1 , "text" : f"글 {i}" , "posted" : posted } for i in range( 4 ) ]
        vectors = np.array( [ [ 1.0 , 0.0 ] , [ 0.99 , 0.01 ] , [ 0.0 , 1.0 ] , [ 0.01 , 0.99 ] ] )
        with mock.patch( "market.issue_service.embedder.embed" , return_value = vectors ) as embed , \
             mock.patch( "market.embedder.server1_client.embed" ) as gemini :
            groups = issue_service.group( message_list )
        embed.assert_called_once()
        gemini.assert_not_called()
        self.assertEqual( sorted( sorted( m["messageId"] for m in g ) for g in groups ) , [ [ 0 , 1 ] , [ 2 , 3 ] ] )


if __name__ == "__main__" :
    unittest.main()
