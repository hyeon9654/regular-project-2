# 이슈 묶기 서비스 ( 거래일 06:05 ~ 18:05 10분마다 , 서버1 이 작업 큐에 부탁하면 서버3 job_worker.py 가 실행 )
# 하는 일
#   1. 서버1 에서 이번 회차에 묶을 텔레그램 글을 받는다 ( 앞 거래일 같은 시각부터 회차 시각까지 하루치 , 범위는 서버1 이 정함 )
#   2. 머리말 , 출처 , 면책 문구 , 꾸밈 기호를 지운 글을 임베딩으로 숫자 벡터로 바꾼다
#      ( 서버3 안의 ko-sroberta ONNX 로 , 모델 파일이 없으면 서버1 이 Gemini 를 대신 부름 )
#   3. 비슷한 글끼리 HDBSCAN 으로 묶는다 ( 묶음 하나 = 이슈 하나 )
#   4. 이슈마다 점수를 매겨 후보 30개를 고른다 ( 글 수 , 최근성 , 채널 수 , 조회수는 넣지 않음 )
#   5. 앞 회차 후보와 글이 절반 이상 겹치는 후보는 그 답 ( 제목 , 요약 , 태그 , 시장 관련 여부 , 같은 소식 ) 을 물려받는다 ( 12-22 )
#      나머지 새 후보만 Gemini 에게 한 번에 물어서 답을 받는다 ( 새 후보가 없으면 Gemini 를 부르지 않는다 )
#      ( 질문이 실패하면 제목은 대표 글 첫 줄 , 요약과 태그는 비워 두고 , 합치지 않는다 , 다음 회차에 다시 묻는다 )
#   6. 같은 소식으로 표시된 이슈를 앞 이슈에 합치고 점수를 다시 매긴다
#   7. 시장과 무관한 이슈를 빼고 20개를 작업 큐 결과 칸에 쓴다 ==>> 서버1 이 읽어 run , issue , citation 표에 저장

# 수치 계산 ( 벡터 )
import numpy as np
# 밀도 기반 군집 ( 공부할 때 쓴 것과 같음 )
from sklearn.cluster import HDBSCAN
# 날짜 , 시간
import datetime as dt
# 글에서 주소 ( http... ) 지우기
import re
# 서버1 에 Redis 로 묻기 ( 글 받기 , 질문 )
from market.server1_client import server1_client
# 머리말 , 꼬리말 , 꾸밈 기호 지우기
from market.text_cleaner import text_cleaner
# 글 ==>> 벡터 ( 서버3 안의 ONNX 모델 )
from market.embedder import embedder


class IssueService :
    # 생성자
    def __init__( self ) :
        self.top_n = 20                    # 화면에 보여 줄 이슈 수 ( Top 20 )
        self.extra = 10                    # 시장과 무관한 이슈를 빼고도 20개를 채우려고 Gemini 에 10개 더 보낸다
        self.min_cluster_size = 2          # HDBSCAN : 글 몇 개부터 한 묶음으로 볼지
        self.min_samples = 1               # HDBSCAN : 묶음을 판단할 때 보는 이웃 수
        self.same_rate = 0.5               # 앞 회차 후보와 같은 이슈로 보는 기준 : 겹친 글 수 / 작은 쪽 글 수 ( 서버1 의 순위 비교와 같다 )
        # 앞 회차 후보 기억 ( 12-22 10분마다 묶기 , 같은 이슈는 Gemini 에 다시 묻지 않으려고 )
        # memo : [ { "ids" : 글 번호 set , "answer" : Gemini 답 , "same_ids" : 같은 소식이라고 한 앞 이슈의 글 번호 set } ]
        # job_worker.py 가 켜져 있는 동안만 기억한다 ( 다시 켜면 첫 회차는 후보 30개를 모두 묻는다 )
        self.memo = [ ]
        self.memo_time = None
        # 1500자가 넘는 글은 "모닝브리핑" 처럼 여러 주제를 모은 글이라 하나의 이슈가 아니다
        # ==>> 이슈 묶기에서만 빼고 , 원문 ( message ) 표에는 그대로 남아 있다
        self.max_length = 1500
        # 코스피 업종 24개 ( 서버1 KrxService 가 등락률을 모으는 업종과 같은 이름 )
        self.sectors = [
            "음식료·담배" , "섬유·의류" , "종이·목재" , "화학" , "제약" , "비금속" ,
            "금속" , "기계·장비" , "전기전자" , "의료·정밀기기" , "운송장비·부품" , "유통" ,
            "전기·가스" , "건설" , "운송·창고" , "통신" , "금융" , "증권" ,
            "보험" , "일반서비스" , "제조" , "오락·문화" , "IT 서비스" , "부동산"
        ]

    # 1. 글 고르기 : 주소 ( http... ) 만 있거나 너무 짧은 글 , 너무 긴 브리핑 글은 빼고 , 머리말 , 꼬리말은 지우기
    # 서버1 에서 받은 글 : { messageId , channelId , sourceKey , body , postedAt }
    def clean( self , message_list ) :
        clean_list = [ ]
        for message in message_list :
            # re.sub( 패턴 , 바꿀글자 , 글 ) : http 로 시작하는 주소를 지운다
            text = re.sub( r"http\S+" , "" , message['body'] ).strip()
            if len( text ) < 20 or len( text ) > self.max_length :
                continue
            # 머리말 , 출처 , 면책 문구 , 꾸밈 기호 지우기 ( 지우고 20자도 안 남으면 원문 그대로 )
            stripped = text_cleaner.strip( text )
            message['text'] = stripped if len( stripped ) >= 20 else text
            # dt.datetime.fromisoformat( 글자 ) : "2026-12-08T07:14:37" ==>> 날짜시간
            message['posted'] = dt.datetime.fromisoformat( message['postedAt'] )
            clean_list.append( message )
        return clean_list

    # 2. 비슷한 글끼리 묶기
    def group( self , message_list ) :
        # 글이 1개면 묶을 것이 없다 ( HDBSCAN 은 글이 2개 이상일 때만 쓴다 )
        if len( message_list ) < 2 :
            return [ message_list ]

        # 글 ==>> 벡터 ( 글 하나당 숫자 768개 )
        vectors = embedder.embed( [ m['text'] for m in message_list ] )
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

    # 3. 이슈 점수 ( 글 수 , 최근성 , 채널 수 ) , 조회수는 넣지 않는다 ( 12-09 결정 )
    # 기준 시각은 회차 시각 ==>> 같은 회차를 다시 실행해도 같은 글이면 같은 점수
    def score( self , messages , scheduled_for ) :
        total = 0
        for m in messages :
            hours_ago = ( scheduled_for - m['posted'] ).total_seconds() / 3600
            # 글 하나에 1점 , 12시간이 지날 때마다 절반
            total += 0.5 ** ( hours_ago / 12 )
        # 여러 채널이 같은 이야기를 할수록 더 큰 이슈 ( 채널 1곳 x1 , 2곳 x1.5 , 3곳 x2 ... )
        channel_count = len( set( m['channelId'] for m in messages ) )
        return total * ( 1 + 0.5 * ( channel_count - 1 ) )

    # 4. Gemini 에게 제목 , 요약 , 태그 , 시장 관련 여부 , 같은 소식인 앞 이슈 받기 ( 새 후보를 한 번에 )
    # known_list : 앞 회차에서 답을 물려받은 후보 ( 제목만 보여 주고 same 을 고를 때 참고하게 한다 , 12-22 )
    def summarize( self , issue_list , known_list = None , answer_map = None ) :
        known_list = known_list or [ ]
        answer_map = answer_map or { }
        prompt  = "너는 증권사 시황 담당자를 돕는 편집자야. 아래는 텔레그램 시황 채널 글을 비슷한 것끼리 묶은 이슈 목록이야.\n"
        prompt += "[새 이슈] 마다 아래 6가지를 만들어서 JSON 으로만 답해. 글에 있는 사실만 쓰고 추측하지 마.\n"
        prompt += "- title : 핵심을 담은 한국어 제목 , 40자 이내\n"
        prompt += "- summary : 2~3문장 한국어 요약\n"
        prompt += f"- sectors : 관련 업종 0~3개 , 반드시 이 목록에서만 고르기 : {', '.join( self.sectors )}\n"
        prompt += "- stocks : 글에 이름이 나온 회사 이름 0~3개 ( 국내 , 해외 상관없음 , 이슈의 중심 회사부터 ) , 회사 이름이 없으면 빈 목록\n"
        prompt += "           회사 이름은 한국어 표기로 ( 예 : CoreWeave ==>> 코어위브 , Meta ==>> 메타 , NVIDIA ==>> 엔비디아 )\n"
        prompt += "- market : 주가 , 업종 , 수급 , 경제지표 , 기업 실적이나 사업과 관련 있으면 true ,\n"
        prompt += "           인사 이동 , 행사 , 홍보 , 채널 공지 , 투표 부탁처럼 시장과 확실히 무관하면 false , 애매하면 true\n"
        prompt += "- same : 앞 번호 이슈 ( [이미 정리한 이슈] 포함 ) 와 같은 사건 , 같은 발표를 다루면 그 이슈 번호 , 아니면 0\n"
        prompt += "         같은 숫자 , 같은 회사의 같은 일 , 같은 통계 발표일 때만 . 업종이나 주제만 비슷하면 0 . 반드시 자기보다 작은 번호\n"
        prompt += '답 모양 : {"issues": [{"no": 1, "title": "...", "summary": "...", "sectors": ["..."], "stocks": ["..."], "market": true, "same": 0}]}\n\n'
        # 이미 정리한 이슈 : 번호와 제목만 ( 답하지 않고 same 을 고를 때만 본다 )
        if len( known_list ) > 0 :
            prompt += "[이미 정리한 이슈] ( 답하지 말고 same 을 고를 때만 참고 )\n"
            for issue in known_list :
                prompt += f"[이슈 {issue['no']}] {answer_map[ issue['no'] ].get( 'title' , '' )}\n"
            prompt += "\n"
        prompt += "[새 이슈]\n"
        for issue in issue_list :
            prompt += f"[이슈 {issue['no']}]\n"
            # 이슈마다 최근 글 3개 , 글마다 앞 300자만
            for m in issue['messages'][0:3] :
                prompt += "- " + m['text'][0:300].replace( "\n" , " " ) + "\n"
            prompt += "\n"

        # 답의 모양 정해 주기 ( OBJECT = 딕셔너리 , ARRAY = 리스트 , STRING = 글자 , INTEGER = 정수 , BOOLEAN = true / false )
        text_list = { "type" : "ARRAY" , "items" : { "type" : "STRING" } }
        issue_schema = {
            "type" : "OBJECT" ,
            "required" : [ "no" , "title" , "summary" , "sectors" , "stocks" , "market" , "same" ] ,
            "properties" : {
                "no"      : { "type" : "INTEGER" } ,
                "title"   : { "type" : "STRING" } ,
                "summary" : { "type" : "STRING" } ,
                "sectors" : text_list ,
                "stocks"  : text_list ,
                "market"  : { "type" : "BOOLEAN" } ,
                "same"    : { "type" : "INTEGER" }          # 같은 소식인 앞 이슈 번호 , 없으면 0
            }
        }
        schema = { "type" : "OBJECT" , "required" : [ "issues" ] , "properties" : { "issues" : { "type" : "ARRAY" , "items" : issue_schema } } }

        answer = server1_client.ask_json( prompt , schema )
        # { 이슈번호 : 답 } 으로 바꿔 두기 ( 물어본 새 후보 번호만 , 이미 정리한 이슈에 답해도 쓰지 않는다 )
        asked = [ issue['no'] for issue in issue_list ]
        new_map = { }
        for a in answer.get( "issues" , [ ] ) :
            if a.get( "no" ) in asked :
                new_map[ a.get( "no" ) ] = a
        return new_map

    # 4-1. 앞 회차 답 물려받기 ( 12-22 ) : 후보마다 앞 회차 후보 중 글이 절반 이상 겹치는 것을 찾아 그 답을 쓴다
    # 돌려주는 것 : { 후보 번호 : 답 } , 물려받지 못한 새 후보 목록
    def reuse( self , issue_list ) :
        answer_map = { }
        new_list = [ ]
        for issue in issue_list :
            ids = { m['messageId'] for m in issue['messages'] }
            found = self.find_same( ids , [ x['ids'] for x in self.memo ] )
            if found is None :
                new_list.append( issue )
                continue
            # dict( 딕셔너리 ) : 복사본 ( 기억 속 답은 그대로 두고 번호와 same 만 이번 회차에 맞춘다 )
            answer = dict( self.memo[ found ]['answer'] )
            answer['no'] = issue['no']
            answer['same'] = 0
            same_ids = self.memo[ found ].get( 'same_ids' )
            if same_ids :
                # 같은 소식이라고 했던 앞 이슈가 이번 회차에서 몇 번인지 ( 자기보다 앞 번호일 때만 )
                target = self.find_same( same_ids , [ { m['messageId'] for m in x['messages'] } for x in issue_list ] )
                if target is not None and issue_list[ target ]['no'] < issue['no'] :
                    answer['same'] = issue_list[ target ]['no']
            answer_map[ issue['no'] ] = answer
        return answer_map , new_list

    # 글 번호 묶음 ids 와 가장 많이 겹치는 묶음의 자리 ( 겹친 글 수 / 작은 쪽 글 수 가 기준 이상일 때만 , 없으면 None )
    # 예 ) ids { 1 , 2 , 3 } , 묶음들 [ { 9 } , { 2 , 3 , 4 , 5 } ] ==>> 두 번째 묶음과 2개 겹침 / 3개 = 0.67 ==>> 1
    def find_same( self , ids , id_sets ) :
        best , found = 0 , None
        for i , other in enumerate( id_sets ) :
            if len( ids ) == 0 or len( other ) == 0 :
                continue
            rate = len( ids & other ) / min( len( ids ) , len( other ) )
            if rate >= self.same_rate and rate > best :
                best , found = rate , i
        return found

    # 4-2. 이번 회차 후보와 답을 기억하기 ( 12-22 ) : 다음 회차가 물려받는다
    # 답이 있는 후보만 ( Gemini 가 실패한 후보는 다음 회차에 다시 묻는다 ) , 합치기 전에 부른다 ( 합치면 글 목록이 바뀐다 )
    # 예전 회차를 다시 실행한 경우는 기억을 바꾸지 않는다 ( 지금 회차보다 앞 시각 )
    def remember( self , issue_list , answer_map , scheduled_for ) :
        if self.memo_time is not None and scheduled_for < self.memo_time :
            return
        no_ids = { issue['no'] : { m['messageId'] for m in issue['messages'] } for issue in issue_list }
        memo = [ ]
        for issue in issue_list :
            answer = answer_map.get( issue['no'] )
            if answer is None :
                continue
            same = answer.get( 'same' )
            same_ids = no_ids.get( same ) if isinstance( same , int ) and not isinstance( same , bool ) and same > 0 else None
            memo.append( { "ids" : no_ids[ issue['no'] ] , "answer" : answer , "same_ids" : same_ids } )
        self.memo = memo
        self.memo_time = scheduled_for

    # 5. 같은 소식 합치기 ( Gemini 가 same 에 앞 번호를 적은 이슈를 그 이슈에 합친다 )
    # 임베딩은 글 양식 ( 머리말 , 말투 ) 을 크게 봐서 같은 소식이 두 묶음으로 갈릴 때가 있다 ( 12-11 16:05 회차의 4위 · 5위 )
    # same 은 자기보다 작은 번호만 받는다 ==>> 늘 점수가 높은 쪽으로만 합쳐져서 서로를 가리키며 도는 일이 없다
    def merge( self , issue_list , answer_map , scheduled_for ) :
        # 후보 번호 ==>> 이슈
        issue_map = { issue['no'] : issue for issue in issue_list }
        keep_list = [ ]
        for issue in issue_list :
            # 1. 합칠 곳 찾기 ( 합칠 곳이 또 다른 이슈에 합쳐졌으면 맨 앞까지 따라간다 : 3 ==>> 2 ==>> 1 )
            target = issue['no']
            while True :
                same = answer_map.get( target , { } ).get( "same" )
                # 번호가 아니거나 , 0 이거나 , 자기보다 뒤 번호거나 , 후보에 없는 번호면 멈춘다
                # isinstance( 값 , int ) : 값이 정수인지 ( True , False 도 정수로 보여서 bool 은 따로 뺀다 )
                if not isinstance( same , int ) or isinstance( same , bool ) or same < 1 or same >= target or same not in issue_map :
                    break
                target = same

            # 2. 합칠 곳이 없으면 그대로 남기기
            if target == issue['no'] :
                keep_list.append( issue )
                continue

            # 3. 합칠 곳에 글 더하기 ( 최근 글부터 다시 줄 세우고 , 점수도 합친 글로 다시 )
            #    합칠 곳은 앞 번호라 이미 keep_list 에 들어 있다 ==>> main 을 고치면 keep_list 안의 같은 이슈가 바뀐다
            main = issue_map[ target ]
            print( "같은 소식이라 합침 :" , issue['no'] , "==>>" , target , answer_map.get( issue['no'] , { } ).get( "title" ) )
            main['messages'] = sorted( main['messages'] + issue['messages'] , key = lambda m : m['posted'] , reverse = True )
            main['raw_score'] = self.score( main['messages'] , scheduled_for )

        # 4. 합친 점수로 다시 줄 세우기
        return sorted( keep_list , key = lambda x : x['raw_score'] , reverse = True )

    # 전체 실행 : 글 받기 ==>> 묶기 ==>> 결과 만들기 ( 서버3 job_worker.py 가 부르고 , 결과를 작업 큐 결과 칸에 쓴다 )
    # scheduled_for : 회차 시각 ( 서버1 이 작업 큐에 넣은 값 , 예 : 2026-12-09 07:05 )
    # retry_errors : True 면 오류를 그대로 일으킨다 ==>> job_worker.py 가 3번까지 다시 하고 , 3번 다 실패하면 서버1 이 실패로 남긴다
    #                False 면 결과를 실패로 만들어 돌려준다
    def build_result( self , scheduled_for , retry_errors = False ) :
        issue_list = [ ]
        status = "성공"
        try :
            message_list = self.clean( server1_client.messages( scheduled_for ) )
            print( "이슈 묶기" , scheduled_for , ": 묶을 글" , len( message_list ) , "개" )
            if len( message_list ) == 0 :
                status = "자료 없음"
            else :
                groups = self.group( message_list )

                # 묶음마다 점수 , 대표 글 ( 최근 글 순 ) 정리
                for messages in groups :
                    # sorted( 목록 , key = 기준 , reverse = True ) : 올린 시각이 늦은 글부터
                    messages = sorted( messages , key = lambda m : m['posted'] , reverse = True )
                    issue_list.append( { "messages" : messages , "raw_score" : self.score( messages , scheduled_for ) } )

                # 점수 높은 순으로 후보 30개 ( 20개 + 여유 10개 ) , 후보 번호 no 는 Gemini 질문용
                issue_list = sorted( issue_list , key = lambda x : x['raw_score'] , reverse = True )[ 0 : self.top_n + self.extra ]
                for i , issue in enumerate( issue_list ) :
                    issue['no'] = i + 1

                # 앞 회차 답 물려받기 , 새 후보만 Gemini 로 제목 , 요약 , 태그 , 시장 관련 여부 ( 실패해도 이슈는 남긴다 )
                answer_map , new_list = self.reuse( issue_list )
                print( "앞 회차 답을 물려받은 후보" , len( answer_map ) , "개 , Gemini 에 물을 새 후보" , len( new_list ) , "개" )
                if len( new_list ) > 0 :
                    known_list = [ issue for issue in issue_list if issue['no'] in answer_map ]
                    try :
                        answer_map.update( self.summarize( new_list , known_list , answer_map ) )
                    except Exception as e :
                        print( "AI 요약 실패 , 새 후보 제목은 대표 글 첫 줄로 :" , e )
                self.remember( issue_list , answer_map , scheduled_for )

                # 같은 소식 합치기 ( Gemini 가 실패해서 답이 없으면 아무것도 합치지 않는다 )
                issue_list = self.merge( issue_list , answer_map , scheduled_for )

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

                if len( issue_list ) == 0 :
                    status = "자료 없음"
                else :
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
            if retry_errors :
                raise
            print( "이슈 묶기 실패 :" , e )
            status = "실패"

        # 결과 모양 ( issue 표 한 줄 + citation 표에 들어갈 원문 글 번호 ) , 성공일 때만 이슈가 있다
        result_list = [ ]
        if status == "성공" :
            for issue in issue_list :
                result_list.append( {
                    "ranking"    : issue['ranking'] ,
                    "title"      : issue['title'] ,
                    "summary"    : issue['summary'] ,
                    "sectors"    : issue['sectors'] ,
                    "stocks"     : issue['stocks'] ,
                    "score"      : issue['score'] ,
                    "messageIds" : [ m['messageId'] for m in issue['messages'] ]
                } )

        return { "scheduledFor" : scheduled_for.isoformat() , "status" : status , "issues" : result_list }


#----------------------------------------------------------------
# 클래스 밖
# 서비스 객체 생성
issue_service = IssueService()
