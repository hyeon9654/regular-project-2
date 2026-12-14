# 글 ==>> 벡터 ( 이슈 묶기에서 비슷한 글을 찾으려고 , 글 하나당 숫자 768개 )
# 12-14 부터 서버3 안에서 직접 바꾼다 ( 코랩에서 ko-sroberta 를 ONNX 파일로 만들어 둠 )
#   전 : 서버3 ==>> Redis ==>> 서버1 ==>> Gemini 임베딩 ( 90개마다 1분 기다림 , 무료 한도 씀 )
#   지금 : 서버3 이 ONNX 파일로 바로 계산 ( 인터넷 , 키 필요 없음 , 글 200개에 약 40초 )
#   모델 폴더에 파일이 없으면 예전처럼 서버1 을 거쳐 Gemini 임베딩을 쓴다
#
# ONNX : 학습한 모델을 파일 하나로 저장하는 형식 ( torch 없이 onnxruntime 만으로 실행 )
#   ko_sroberta.onnx : 토큰 번호를 넣으면 길이 1 인 벡터가 나온다 ( 평균 풀링까지 파일 안에 들어 있음 )
#   tokenizer.json   : 글을 토큰 번호로 자르는 규칙
#
# 라이브러리 설치
# pip install onnxruntime tokenizers

import json
from pathlib import Path
# 수치 계산 ( 벡터 )
import numpy as np
from market.config import MARKET_EMBEDDING_DIR
# 모델 파일이 없을 때 서버1 을 거쳐 Gemini 임베딩
from market.server1_client import server1_client


class Embedder :
    # 생성자
    def __init__( self ) :
        self.model_dir = Path( MARKET_EMBEDDING_DIR )
        self.max_length = 128        # ko-sroberta 는 128토큰으로 학습됨 ( 256 , 512 로 늘리면 오히려 나빠짐 , 12-14 비교 )
        self.batch_size = 16         # 한 번에 계산할 글 수
        self.session = None          # ONNX 실행기 ( 처음 쓸 때 한 번만 읽는다 )
        self.tokenizer = None

    # 모델 파일이 다 있는지
    def ready( self ) :
        return ( self.model_dir / "ko_sroberta.onnx" ).exists() and ( self.model_dir / "tokenizer.json" ).exists()

    # 모델 읽기 ( 440MB 라 처음 한 번만 읽고 계속 쓴다 )
    def load( self ) :
        if self.session is not None :
            return
        # import 를 여기서 하는 이유 : 모델 파일이 없는 컴퓨터는 이 라이브러리 없이도 Gemini 로 돌 수 있게
        import onnxruntime as ort
        from tokenizers import Tokenizer

        # 1. 글 ==>> 토큰 번호 ( 128토큰 넘으면 자르고 , 짧은 글은 [PAD] 로 길이를 맞춘다 )
        self.tokenizer = Tokenizer.from_file( str( self.model_dir / "tokenizer.json" ) )
        pad_token = "[PAD]"
        config_file = self.model_dir / "tokenizer_config.json"
        if config_file.exists() :
            pad_token = json.loads( config_file.read_text( encoding = "utf-8" ) ).get( "pad_token" , pad_token )
        self.tokenizer.enable_truncation( max_length = self.max_length )
        self.tokenizer.enable_padding( pad_id = self.tokenizer.token_to_id( pad_token ) , pad_token = pad_token )

        # 2. ONNX 실행기 ( CPU )
        self.session = ort.InferenceSession( str( self.model_dir / "ko_sroberta.onnx" ) , providers = [ "CPUExecutionProvider" ] )

    # 글 목록 ==>> 벡터 목록 ( 글 수 x 768 )
    def embed( self , text_list ) :
        if len( text_list ) == 0 :
            return np.zeros( ( 0 , 768 ) , dtype = np.float32 )
        if not self.ready() :
            print( f"[시황] 임베딩 모델 파일이 없어 서버1 Gemini 임베딩을 씁니다 ( {self.model_dir} )" )
            return np.array( server1_client.embed( text_list ) )

        self.load()
        vector_list = [ ]
        for start in range( 0 , len( text_list ) , self.batch_size ) :
            # encode_batch : 글 여러 개를 한 번에 토큰 번호로
            encodings = self.tokenizer.encode_batch( text_list[ start : start + self.batch_size ] )
            ids  = np.array( [ e.ids for e in encodings ] , dtype = np.int64 )
            # attention_mask : 진짜 토큰 1 , 길이 맞추려고 채운 칸 0
            mask = np.array( [ e.attention_mask for e in encodings ] , dtype = np.int64 )
            # session.run( None , 입력 ) : 결과 목록 , [0] = sentence_embedding
            vector_list.append( self.session.run( None , { "input_ids" : ids , "attention_mask" : mask } )[0] )
        # np.concatenate : 묶음별 결과를 위아래로 이어 붙이기
        return np.concatenate( vector_list )


embedder = Embedder()
