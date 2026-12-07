# 이슈 묶기 서비스 ( 매일 07:05 , 07:00 텔레그램 수집 다음 )
# 하는 일
#   1. 모은 텔레그램 글을 Gemini 임베딩으로 숫자 벡터로 바꾼다
#   2. 비슷한 글끼리 HDBSCAN 으로 묶는다 ( 묶음 하나 = 이슈 하나 )
#   3. 이슈마다 점수를 매겨 상위 20개를 고른다
#   4. Gemini 에게 한 번만 물어서 20개 이슈의 제목 , 요약 , 업종 , 종목 태그를 받는다
#      ( Gemini 가 실패하면 제목은 대표 글 첫 줄 , 요약과 태그는 비워 둔다 )
# 결과는 시황 DB 의 issue ( 이슈 ) 표와 citation ( 이슈-원문 연결 ) 표 모양

# 수치 계산 ( 벡터 )
import numpy as np
# 밀도 기반 군집 ( 공부할 때 쓴 것과 같음 )
from sklearn.cluster import HDBSCAN
# 날짜 , 시간
import datetime as dt
# 로그 계산 ( 조회수 점수 )
import math
# 글에서 주소 ( http... ) 지우기
import re
# 파일 이름 패턴으로 찾기 , 파일 읽기
import glob
import json
# .env 에서 읽어 둔 설정
import config
# 시험 모드일 때 결과를 파일로 저장 ( dry_run.py )
from dry_run import save_json
# Gemini 임베딩 , 질문
from gemini_service import gemini_service
# 코스피 업종 24개 목록 ( krx_service.py 에 있는 것을 그대로 쓴다 )
from krx_service import krx_service


class IssueService :
    # 생성자
    def __init__( self ) :
        self.top_n = 20                    # 화면에 보여 줄 이슈 수 ( Top 20 )
        self.extra = 10                    # 시장과 무관한 이슈를 빼고도 20개를 채우려고 Gemini 에 10개 더 보낸다
        self.min_cluster_size = 2          # HDBSCAN : 글 몇 개부터 한 묶음으로 볼지
        self.min_samples = 1               # HDBSCAN : 묶음을 판단할 때 보는 이웃 수
        # 1500자가 넘는 글은 "모닝브리핑" 처럼 여러 주제를 모은 글이라 하나의 이슈가 아니다
        # ==>> 이슈 묶기에서만 빼고 , 원문 ( message ) 표에는 그대로 저장한다
        self.max_length = 1500
        self.sectors = krx_service.sectors

    # 1. 글 고르기 : 주소 ( http... ) 만 있거나 너무 짧은 글 , 너무 긴 브리핑 글은 빼기
    def clean( self , message_list ) :
        clean_list = [ ]
        for message in message_list :
            # re.sub( 패턴 , 바꿀글자 , 글 ) : http 로 시작하는 주소를 지운다
            text = re.sub( r"http\S+" , "" , message['body'] ).strip()
            if len( text ) < 20 or len( text ) > self.max_length :
                continue
            message['text'] = text
            clean_list.append( message )
        return clean_list

    # 2. 비슷한 글끼리 묶기
    def group( self , message_list ) :
        # 글 ==>> 벡터 ( 글 하나당 숫자 768개 )
        vectors = gemini_service.embed( [ m['text'] for m in message_list ] )
        X = np.array( vectors )
        # 벡터 길이를 1로 맞추기 ( 길이가 아니라 방향 = 내용 으로만 비교하려고 )
        # np.linalg.norm( X , axis = 1 , keepdims = True ) : 줄마다 벡터 길이
        X = X / np.linalg.norm( X , axis = 1 , keepdims = True )

        # HDBSCAN : 밀도 기반 군집 , 어디에도 안 묶인 글은 -1
        # copy = True : 원래 X 는 그대로 두고 복사해서 계산 ( 경고 메시지도 안 나옴 )
        model = HDBSCAN( min_cluster_size = self.min_cluster_size , min_samples = self.min_samples , copy = True )
        labels = model.fit_predict( X )

        # 군집 번호별로 글 모으기 ( -1 은 글 하나짜리 이슈로 따로 )
        groups = { }
        for i in range( len( message_list ) ) :
            label = int( labels[i] )
            key = f"c{label}" if label != -1 else f"n{i}"
            if key not in groups :
                groups[key] = [ ]
            groups[key].append( message_list[i] )
        return list( groups.values() )

    # 3. 이슈 점수 ( 채널 수 , 조회수 , 최근성 )
    def score( self , messages ) :
        now = dt.datetime.now()
        total = 0
        for m in messages :
            # dt.datetime.strptime( 글자 , 모양 ) : "2026-12-01 07:30:00" ==>> 날짜시간
            posted = dt.datetime.strptime( m['posted_at'] , "%Y-%m-%d %H:%M:%S" )
            hours_ago = ( now - posted ).total_seconds() / 3600
            recency = 0.5 ** ( hours_ago / 12 )      # 12시간이 지날 때마다 절반
            # 조회수는 차이가 너무 커서 log10 으로 줄여서 더한다 ( 조회 1000 ==>> 3 ) , 웹 페이지 글에는 전달수가 없다
            reach = 1 + math.log10( 1 + m['views'] ) / 2
            total += reach * recency
        # 여러 채널이 같은 이야기를 할수록 더 큰 이슈 ( 채널 1곳 x1 , 2곳 x1.5 , 3곳 x2 ... )
        # 채널 가중치는 나중에 서버1 의 channel 표에서 받아 곱한다 ( 지금은 모두 1 )
        channel_count = len( set( m['channel'] for m in messages ) )
        return total * ( 1 + 0.5 * ( channel_count - 1 ) )

    # 4. Gemini 에게 제목 , 요약 , 태그 , 시장 관련 여부 받기 ( 후보 30개를 한 번에 )
    def summarize( self , issue_list ) :
        prompt  = "너는 증권사 시황 담당자를 돕는 편집자야. 아래는 텔레그램 시황 채널 글을 비슷한 것끼리 묶은 이슈 목록이야.\n"
        prompt += "이슈마다 아래 5가지를 만들어서 JSON 으로만 답해. 글에 있는 사실만 쓰고 추측하지 마.\n"
        prompt += "- title : 핵심을 담은 한국어 제목 , 40자 이내\n"
        prompt += "- summary : 2~3문장 한국어 요약\n"
        prompt += f"- sectors : 관련 업종 0~3개 , 반드시 이 목록에서만 고르기 : {', '.join( self.sectors )}\n"
        prompt += "- stocks : 글에 이름이 나온 회사 이름 0~3개 ( 국내 , 해외 상관없음 , 이슈의 중심 회사부터 ) , 회사 이름이 없으면 빈 목록\n"
        prompt += "           회사 이름은 한국어 표기로 ( 예 : CoreWeave ==>> 코어위브 , Meta ==>> 메타 , NVIDIA ==>> 엔비디아 )\n"
        prompt += "- market : 주가 , 업종 , 수급 , 경제지표 , 기업 실적이나 사업과 관련 있으면 true ,\n"
        prompt += "           인사 이동 , 행사 , 홍보 , 채널 공지 , 투표 부탁처럼 시장과 확실히 무관하면 false , 애매하면 true\n"
        prompt += '답 모양 : {"issues": [{"no": 1, "title": "...", "summary": "...", "sectors": ["..."], "stocks": ["..."], "market": true}]}\n\n'
        for issue in issue_list :
            prompt += f"[이슈 {issue['no']}]\n"
            # 이슈마다 조회수가 많은 글 3개 , 글마다 앞 300자만
            for m in issue['messages'][0:3] :
                prompt += "- " + m['text'][0:300].replace( "\n" , " " ) + "\n"
            prompt += "\n"

        # 답의 모양 정해 주기 ( OBJECT = 딕셔너리 , ARRAY = 리스트 , STRING = 글자 , INTEGER = 정수 , BOOLEAN = true / false )
        text_list = { "type" : "ARRAY" , "items" : { "type" : "STRING" } }
        issue_schema = {
            "type" : "OBJECT" ,
            "required" : [ "no" , "title" , "summary" , "sectors" , "stocks" , "market" ] ,
            "properties" : {
                "no"      : { "type" : "INTEGER" } ,
                "title"   : { "type" : "STRING" } ,
                "summary" : { "type" : "STRING" } ,
                "sectors" : text_list ,
                "stocks"  : text_list ,
                "market"  : { "type" : "BOOLEAN" }
            }
        }
        schema = { "type" : "OBJECT" , "required" : [ "issues" ] , "properties" : { "issues" : { "type" : "ARRAY" , "items" : issue_schema } } }

        answer = gemini_service.ask_json( prompt , schema )
        # { 이슈번호 : 답 } 으로 바꿔 두기
        answer_map = { }
        for a in answer.get( "issues" , [ ] ) :
            answer_map[ a.get( "no" ) ] = a
        return answer_map

    # 전체 실행 + 작업 기록 ( run ) 만들기
    def collect( self , message_list ) :
        start_time = dt.datetime.now()
        issue_list = [ ]
        status = "성공"
        try :
            message_list = self.clean( message_list )
            if len( message_list ) == 0 :
                status = "자료 없음"
            else :
                groups = self.group( message_list )

                # 묶음마다 점수 , 대표 글 ( 조회수 많은 순 ) 정리
                for messages in groups :
                    # sorted( 목록 , key = 기준 , reverse = True ) : 조회수 많은 순으로 정렬
                    messages = sorted( messages , key = lambda m : m['views'] , reverse = True )
                    issue_list.append( { "messages" : messages , "raw_score" : self.score( messages ) } )

                # 점수 높은 순으로 후보 30개 ( 20개 + 여유 10개 ) , 후보 번호 no 는 Gemini 질문용
                issue_list = sorted( issue_list , key = lambda x : x['raw_score'] , reverse = True )[ 0 : self.top_n + self.extra ]
                for i , issue in enumerate( issue_list ) :
                    issue['no'] = i + 1

                # Gemini 로 제목 , 요약 , 태그 , 시장 관련 여부 ( 실패해도 이슈는 남긴다 )
                try :
                    answer_map = self.summarize( issue_list )
                except Exception as e :
                    print( "AI 요약 실패 , 제목만 대표 글 첫 줄로 :" , e )
                    answer_map = { }

                # 시장과 확실히 무관 ( market 이 false ) 한 이슈 빼기 , 그다음 위에서부터 20개
                # ( Gemini 가 실패해서 답이 없으면 아무것도 빼지 않는다 )
                keep_list = [ ]
                for issue in issue_list :
                    answer = answer_map.get( issue['no'] , { } )
                    if answer.get( "market" ) is False :
                        print( "시장과 무관해서 뺌 :" , answer.get( "title" ) )
                        continue
                    keep_list.append( issue )
                issue_list = keep_list[ 0 : self.top_n ]

                # 남은 이슈로 순위와 점수 다시 매기기 ( 1등을 100점으로 맞춘 정수 점수 )
                top_score = issue_list[0]['raw_score']
                for i , issue in enumerate( issue_list ) :
                    issue['ranking'] = i + 1
                    issue['score'] = round( issue['raw_score'] / top_score * 100 )

                for issue in issue_list :
                    answer = answer_map.get( issue['no'] , { } )
                    first_line = issue['messages'][0]['text'].split( "\n" )[0]
                    # 업종은 24개 목록에 있는 것만 남기기
                    sectors = [ s for s in answer.get( "sectors" , [ ] ) if s in self.sectors ]
                    # 종목은 3개까지만 ( Gemini 가 더 많이 줄 때가 있다 )
                    stocks = answer.get( "stocks" , [ ] )[0:3]
                    issue['title'] = ( answer.get( "title" ) or first_line )[0:200]
                    issue['summary'] = answer.get( "summary" )
                    issue['sectors'] = ",".join( sectors ) if sectors else None
                    issue['stocks'] = ",".join( stocks )[0:200] if stocks else None
        except Exception as e :
            print( "이슈 묶기 실패 :" , e )
            status = "실패"

        # issue 표 모양으로 정리 ( 글 목록 대신 citation 표에 들어갈 원문 키만 )
        result_list = [ ]
        for issue in issue_list :
            if "title" not in issue :
                continue
            result_list.append( {
                "ranking"       : issue['ranking'] ,
                "title"         : issue['title'] ,
                "summary"       : issue['summary'] ,
                "sectors"       : issue['sectors'] ,
                "stocks"        : issue['stocks'] ,
                "score"         : issue['score'] ,
                "channel_count" : len( set( m['channel'] for m in issue['messages'] ) ) ,
                "message_count" : len( issue['messages'] ) ,
                "source_keys"   : [ m['source_key'] for m in issue['messages'] ]
            } )

        run = {
            "job"           : "이슈 묶기" ,
            "scheduled_for" : start_time.strftime( "%Y-%m-%d %H:%M:00" ) ,
            "status"        : status ,
            "created_at"    : dt.datetime.now().strftime( "%Y-%m-%d %H:%M:%S" )
        }
        return { "run" : run , "issue_list" : result_list }


#----------------------------------------------------------------
# 클래스 밖
# 서비스 객체 생성
issue_service = IssueService()

# 이 파일을 직접 실행했을 때만 시험
# 실행 : market-server 폴더에서  python issue_service.py
# 시험 모드에서는 data 폴더의 가장 최근 텔레그램 결과 파일을 읽어서 묶는다
if __name__ == "__main__" :
    # glob.glob( "패턴" ) : 패턴에 맞는 파일 이름 목록 , sorted( )[-1] : 이름순 마지막 = 가장 최근
    file_name = sorted( glob.glob( "data/telegram_*.json" ) )[-1]
    with open( file_name , encoding = "utf-8" ) as file :
        # json.load( 파일 ) : JSON 파일 ==>> 파이썬 딕셔너리
        telegram = json.load( file )
    print( "읽은 파일 :" , file_name , "글" , len( telegram['message_list'] ) , "개" )

    result = issue_service.collect( telegram['message_list'] )
    print( result['run'] )
    for issue in result['issue_list'] :
        print( f"{issue['ranking']:>2}. [{issue['score']}점] {issue['title']}" )
        print( f"     채널 {issue['channel_count']}곳 · 글 {issue['message_count']}건 · 업종 {issue['sectors']} · 종목 {issue['stocks']}" )
        if issue['summary'] :
            print( "    " , issue['summary'] )

    if config.DRY_RUN :
        file_name = save_json( "issue" , result )
        print( "시험 모드 : 서버1에 보내지 않고 파일로 저장 ==>>" , file_name )
