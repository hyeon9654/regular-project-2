# AI 피드백 서비스 ( 거래일 08:40 , 서버1 이 작업 큐에 부탁하면 서버3 job_worker.py 가 실행 )
# 12-15 출처 붙이기 ( 설계 C:\BANK\design\feedback-sources.md )
#   AI 판정을 믿게 만드는 대신 , 누르면 확인할 수 있는 출처와 숫자를 붙이고 출처로 확인되지 않는 문장은 저장하지 않는다
# 하는 일
#   1. 서버1 에서 AI 피드백을 기다리는 예측을 받는다 ( 채점은 끝났고 피드백이 없는 예측 )
#      예측마다 방향 · 범위 , 근거 글 , 근거 이슈 ( 업종 태그 , 묶은 글 ) , 채점 4줄 , 실제 등락률 , 그날 16:05 이슈 , 업종 등락률이 함께 온다
#   2. 코드가 출처 목록을 만든다 ( 번호 1 부터 )
#      지수 ( 코스피 , 코스닥 등락률 ) , 채점 ( 총점 ) , 근거 이슈마다 업종 등락률과 코스피 대비 차이 , 후속 글 후보 , 그날 이슈
#      후속 글 후보 : 대상일 9시 뒤에 올라온 글 중 근거 이슈의 글과 ONNX 유사도 0.65 이상 , 근거 이슈마다 5개까지
#   3. 예측마다 Gemini 에게 한 번 묻는다 ( 서버1 이 대신 부름 )
#      답 : 피드백 문장마다 출처 번호 , 근거 이슈마다 같은 일을 다룬 후속 글 번호 , 원인 언급 여부와 그 출처 , 이유
#   4. 코드가 검사한다 : 없는 출처 번호 , 단 출처에 없는 숫자 ==>> 한 번 다시 묻고 , 그래도 틀린 문장은 뺀다
#   5. 판정 말 ( 단정하지 않는다 )
#      fact   : 후속 글 있음 ( AI 가 같은 일이라고 고른 후속 글이 있으면 ) , 후속 글 없음
#      impact : 원인 언급 ( 고른 후속 글이 이 일을 움직임의 이유로 말함 , 출처 필수 ) , 언급 없음 , 확인 못 함
#   6. 모두 모아 작업 큐 결과 칸에 한 번에 쓴다 ==>> 서버1 이 읽어 run , prediction.feedback , evaluation , footnote , quality 표에 저장
#   예측이 없으면 자료 없음 , 중간에 오류가 나면 3번까지 다시 하고 그래도 안 되면 서버1 이 실패로 남긴다 ( 서버1 이 30분마다 다시 부탁한다 )

# re : 정규 표현식 ( 글에서 숫자 찾기 )
import re
import numpy as np

# 서버1 에 Redis 로 묻기 ( 기다리는 예측 받기 , 후속 글 후보 받기 , 질문 )
from market.server1_client import server1_client
# 글 ==>> 벡터 ( 서버3 안의 ONNX 모델 , 이슈 묶기와 같은 모델 )
from market.embedder import embedder
# 글 고르기 , 머리말 지우기 ( 이슈 묶기와 같은 규칙 )
from market.issue_service import issue_service


class FeedbackService :
    # 생성자
    def __init__( self ) :
        self.facts = [ "후속 글 있음" , "후속 글 없음" ]                  # 근거 이슈 뒤에 같은 일을 다룬 글이 있는지
        self.impacts = [ "원인 언급" , "언급 없음" , "확인 못 함" ]       # 후속 글이 이 일을 지수 · 업종이 움직인 이유로 말했는지
        self.flat = 0.20                                                # 등락률이 0.20% 미만이면 보합 ( 서버1 채점과 같은 기준 )
        self.threshold = 0.65       # 후속 글 후보 유사도 기준 ( 12-15 정답 쌍 241개 : 정밀도 0.60 , 재현율 0.78 , 고르기는 AI 가 다시 한다 )
        self.follow_max = 5         # 근거 이슈마다 후속 글 후보 수
        self.body_max = 300         # 질문에 넣는 후속 글 앞부분 길이
        self.min_sentences = 2      # 검사를 통과한 문장이 이보다 적으면 자동 피드백을 만들지 못한 것으로 둔다
        self.fallback = "출처로 확인되는 문장이 부족해 자동 피드백을 만들지 못했습니다."

        # 답의 모양 ( OBJECT = 딕셔너리 , ARRAY = 리스트 , STRING = 글자 , INTEGER = 정수 , enum : 이 글자들 중 하나만 )
        numbers = { "type" : "ARRAY" , "items" : { "type" : "INTEGER" } }
        sentence_schema = {
            "type" : "OBJECT" ,
            "required" : [ "text" , "sources" ] ,
            "properties" : { "text" : { "type" : "STRING" } , "sources" : numbers }
        }
        evaluation_schema = {
            "type" : "OBJECT" ,
            "required" : [ "issueId" , "matches" , "cause" , "causeSources" , "reason" , "reasonSources" ] ,
            "properties" : {
                "issueId"       : { "type" : "INTEGER" } ,
                "matches"       : numbers ,                                               # 같은 일을 다룬 후속 글 번호
                "cause"         : { "type" : "STRING" , "enum" : [ "있음" , "없음" ] } ,    # 고른 후속 글이 이 일을 움직임의 이유로 말했는지
                "causeSources"  : numbers ,
                "reason"        : { "type" : "STRING" } ,
                "reasonSources" : numbers
            }
        }
        self.schema = {
            "type" : "OBJECT" ,
            "required" : [ "sentences" , "evaluations" ] ,
            "properties" : {
                "sentences"   : { "type" : "ARRAY" , "items" : sentence_schema } ,
                "evaluations" : { "type" : "ARRAY" , "items" : evaluation_schema }
            }
        }

    # 등락률 ==>> 방향 글자 ( 서버1 ScoreService.findDirection 과 같은 규칙 )
    def direction( self , change ) :
        if abs( change ) < self.flat :
            return "보합"
        return "상승" if change > 0 else "하락"

    # 벡터 길이를 1로 맞추기 ( 내적 = 코사인 유사도 )
    def normalize( self , vectors ) :
        X = np.array( vectors , dtype = np.float32 )
        return X / np.linalg.norm( X , axis = 1 , keepdims = True )

    # 1. 글 속 숫자 찾기 ( 날짜 , 시각 , 순위 , 개수 같은 단위가 붙은 정수는 뺀다 )
    #    "4,346억" ==>> 4346 , "−1.10%" ==>> 1.10 ( 부호는 보지 않는다 )
    #    돌려주는 값 : [ ( 숫자 , 소수 자리 수 ) , ... ]
    def numbers( self , text ) :
        text = ( text or "" ).replace( "−" , "-" )
        text = re.sub( r"\d{1,2}:\d{2}" , " " , text )                               # 15:40 같은 시각
        text = re.sub( r"\d{4}-\d{2}-\d{2}|\d{2}-\d{2}" , " " , text )               # 2026-12-10 , 12-10 같은 날짜
        text = re.sub( r"\d+\s*(년|월|일|위|번|시|분|개|곳|명|차|주)" , " " , text )      # 12월 , 3위 , 2개 같은 단위
        found = [ ]
        # \d{1,3}(?:,\d{3})+ : 1,240 처럼 세 자리마다 쉼표 , \d+ : 그냥 숫자 , (?:\.\d+)? : 소수점 뒤
        for m in re.finditer( r"\d{1,3}(?:,\d{3})+(?:\.\d+)?|\d+(?:\.\d+)?" , text ) :
            raw = m.group().replace( "," , "" )
            decimals = len( raw.split( "." )[1] ) if "." in raw else 0
            found.append( ( float( raw ) , decimals ) )
        return found

    # 숫자 하나가 허용된 값 중 하나와 같은지 ( 반올림 허용 : 1.71 을 1.7 로 써도 된다 , 10 이하 정수는 개수로 보고 허용 )
    def allowed( self , number , decimals , values ) :
        if decimals == 0 and number <= 10 :
            return True
        for v in values :
            if abs( round( abs( v ) , decimals ) - number ) < 1e-9 :
                return True
        return False

    # 2. 근거 이슈 하나의 후속 글 후보 ( 유사도 높은 순서 , 기준 이상 , 근거 이슈의 글 자신은 뺀다 )
    #    follow_list : 대상일 뒤 글 ( issue_service.clean 을 거친 글 ) , follow_vectors : 그 벡터 ( 길이 1 )
    #    돌려주는 값 : [ ( 글 , 유사도 ) , ... ]
    def find_follows( self , basis , follow_list , follow_vectors ) :
        # 근거 이슈로 묶은 글 ( 머리말을 지운 글로 , 이슈 묶기와 같다 )
        base_list = issue_service.clean( [ dict( m ) for m in basis.get( 'messages' ) or [ ] ] )
        if len( base_list ) == 0 or len( follow_list ) == 0 :
            return [ ]
        base_vectors = self.normalize( embedder.embed( [ m['text'] for m in base_list ] ) )
        own_ids = { m['messageId'] for m in basis.get( 'messages' ) or [ ] }

        # 후보마다 근거 글들과의 유사도 중 가장 큰 값 ( 행렬 곱 : 후보 수 × 근거 글 수 )
        best = ( follow_vectors @ base_vectors.T ).max( axis = 1 )
        picked = [ ]
        # np.argsort( -best ) : 유사도가 높은 순서의 위치
        for i in np.argsort( -best ) :
            if best[i] < self.threshold :
                break
            if follow_list[i]['messageId'] in own_ids :
                continue
            picked.append( ( follow_list[i] , round( float( best[i] ) , 3 ) ) )
            if len( picked ) >= self.follow_max :
                break
        return picked

    # 3. 출처 목록 만들기 ( 번호 1 부터 )
    #    text : Gemini 가 보는 글이자 숫자 검사의 기준 , label : 코드가 이유를 만들 때 쓰는 짧은 글
    #    follows : { 근거 이슈 번호 : [ ( 글 , 유사도 ) , ... ] }
    def build_sources( self , p , follows ) :
        sources = [ ]

        def add( kind , text , label = "" , issue_id = None , message_id = None , code = None , value = None , similarity = None , channel = None ) :
            sources.append( { "no" : len( sources ) + 1 , "kind" : kind , "text" : text , "label" : label , "issueId" : issue_id ,
                              "messageId" : message_id , "code" : code , "value" : value , "similarity" : similarity , "channel" : channel } )

        # 지수 , 채점 ( 서버1 이 계산한 값 )
        kospi = float( p['kospiChange'] )
        kosdaq = float( p['kosdaqChange'] )
        add( "지수" , f"코스피 {kospi:+.2f}% {self.direction( kospi )} ( ECOS 종가 )" , code = "KOSPI" , value = kospi )
        add( "지수" , f"코스닥 {kosdaq:+.2f}% {self.direction( kosdaq )} ( ECOS 종가 )" , code = "KOSDAQ" , value = kosdaq )
        score_text = " , ".join( f"{s['item']} {s['result']} {s['points']}점" for s in p.get( 'scores' ) or [ ] )
        add( "채점" , f"{score_text} , 총점 {p['totalScore']}점" , code = "총점" , value = float( p['totalScore'] ) )

        # 근거 이슈마다 업종 ( KRX 등락률과 코스피 대비 차이 ) , 후속 글
        sector_map = { x['code'] : float( x['value'] ) for x in p.get( 'sectors' ) or [ ] }
        for b in p['basis'] :
            for name in [ s.strip() for s in ( b.get( 'sectors' ) or "" ).split( "," ) if s.strip() ] :
                code = "업종:" + name
                if code in sector_map :
                    v = sector_map[code]
                    label = f"{name} {v:+.2f}% ( 코스피 대비 {v - kospi:+.2f}%p )"
                    add( "업종" , f"근거 {b['position']} 업종 {label} , KRX" , label = label , issue_id = b['issueId'] , code = code , value = v )
            for message , similarity in follows.get( b['issueId'] , [ ] ) :
                channel = message['sourceKey'].split( "/" )[0]
                posted = str( message['postedAt'] )[5:16].replace( "T" , " " )
                body = message['text'][0:self.body_max].replace( "\n" , " " )
                add( "후속글" , f"근거 {b['position']} 후속 글 후보 ( {channel} {posted} , 유사도 {similarity:.2f} ) : {body}" ,
                     issue_id = b['issueId'] , message_id = message['messageId'] , similarity = similarity , channel = channel )

        # 그날 장 마감 뒤 이슈 ( 서버1 이 16:05 회차일 때만 준다 )
        for issue in p.get( 'dayIssues' ) or [ ] :
            if issue.get( 'issueId' ) is None :
                continue
            add( "그날이슈" , f"그날 {issue['ranking']}위 이슈 {issue['title']} / {issue.get( 'summary' ) or ''}" , issue_id = issue['issueId'] )
        return sources

    # 4. 질문 만들기 ( 예측 한 개 )
    def prompt( self , p , sources ) :
        prompt  = "너는 은행 시황 터미널에서 직원들의 코스피 · 코스닥 예측 연습을 돕는 교육 담당자야.\n"
        prompt += "직원이 장 시작 전에 쓴 예측을 실제 결과와 견줘 피드백해. 아래 [출처] 에 있는 내용만 근거로 쓰고 JSON 으로만 답해.\n"
        prompt += "- sentences : 피드백 3~5문장 한국어. 맞힌 것 , 놓친 것 , 다음 예측에서 고칠 점.\n"
        prompt += "  문장마다 sources 에 근거로 쓴 출처 번호를 1개 이상 적어. 숫자는 그 출처에 있는 숫자만 쓰고 지어내지 마.\n"
        prompt += "  직원의 예측 범위와 근거 글에 있는 숫자는 출처에 없어도 쓸 수 있다.\n"
        prompt += "- evaluations : 아래 근거 이슈마다 한 개씩 ( issueId 를 모두 , 그대로 )\n"
        prompt += "  matches : 그 근거 이슈의 후속 글 후보 중 근거 이슈와 같은 일 ( 같은 발표 , 같은 회사의 같은 일 , 같은 수치 ) 을 다룬 것의 번호. 주제만 비슷하면 넣지 마. 없으면 빈 목록\n"
        prompt += "  cause : matches 에 넣은 글이 이 일을 지수나 업종이 움직인 이유로 직접 말하면 있음 , 아니면 없음\n"
        prompt += "  causeSources : cause 가 있음일 때 그렇게 말한 글의 번호 ( matches 안에서 )\n"
        prompt += "  reason : 1~2문장 한국어 , reasonSources 에 근거로 쓴 출처 번호\n"
        prompt += "- 지수가 움직인 원인을 단정하지 마. 특정 종목을 사라 , 팔라는 말은 하지 마.\n\n"

        # 예측
        prompt += f"[대상일] {p['targetDate']}\n"
        prompt += f"[직원 예측] 코스피 {p['kospiDir']} {p['kospiLo']} ~ {p['kospiHi']}% , 코스닥 {p['kosdaqDir']} {p['kosdaqLo']} ~ {p['kosdaqHi']}%\n"
        prompt += f"[직원 근거 글] {p['reason']}\n"
        prompt += "[근거 이슈] ( 1번이 핵심 근거 )\n"
        for b in p['basis'] :
            follow_numbers = [ s['no'] for s in sources if s['kind'] == "후속글" and s['issueId'] == b['issueId'] ]
            prompt += f"- {b['position']}번 issueId={b['issueId']} : {b.get( 'title' ) or ''} / {b.get( 'summary' ) or ''}"
            prompt += f" ( 후속 글 후보 번호 : {follow_numbers if follow_numbers else '없음'} )\n"

        # 출처 목록
        prompt += "\n[출처]\n"
        for s in sources :
            prompt += f"{s['no']} . {s['text']}\n"
        return prompt

    # 5. 답 검사 ( 문장 , 근거 이슈 평가 ) ==>> 남길 문장 , 판정 , 걸린 수 , 다시 물을 때 알려 줄 문제
    def inspect( self , p , sources , answer ) :
        source_map = { s['no'] : s for s in sources }
        # 직원 자신의 예측 범위 , 근거 글 숫자는 출처 없이 써도 된다
        own = [ float( p[k] ) for k in [ 'kospiLo' , 'kospiHi' , 'kosdaqLo' , 'kosdaqHi' ] ]
        own += [ n for n , d in self.numbers( p.get( 'reason' ) ) ]

        result = { "kept" : [ ] , "basis" : [ ] , "sentences" : 0 , "bad_sources" : 0 , "bad_numbers" : 0 , "problems" : [ ] }

        # 글 하나 검사 ( 출처 번호가 1개 이상이고 모두 목록에 있음 , 숫자는 단 출처나 직원 예측에 있어야 함 ) ==>> 문제 목록 , 출처 번호
        def check_text( label , text , refs ) :
            problems = [ ]
            refs = [ r for r in refs or [ ] if isinstance( r , int ) ]
            wrong = [ r for r in refs if r not in source_map ]
            if len( refs ) == 0 :
                problems.append( f"{label} : 출처 번호가 없음" )
                result['bad_sources'] += 1
            if wrong :
                problems.append( f"{label} : 출처 {wrong} 은 목록에 없음" )
                result['bad_sources'] += len( wrong )
            values = list( own )
            for r in refs :
                if r in source_map :
                    values += [ n for n , d in self.numbers( source_map[r]['text'] ) ]
            for number , decimals in self.numbers( text ) :
                if self.allowed( number , decimals , values ) == False :
                    problems.append( f"{label} : {number:g} 은 단 출처에 없는 숫자" )
                    result['bad_numbers'] += 1
            return problems , sorted( set( r for r in refs if r in source_map ) )

        # 피드백 문장
        sentences = answer.get( "sentences" ) or [ ]
        result['sentences'] = len( sentences )
        for i , s in enumerate( sentences ) :
            text = ( s.get( "text" ) or "" ).strip()
            problems , refs = check_text( f"문장 {i + 1}" , text , s.get( "sources" ) )
            if text == "" :
                problems.append( f"문장 {i + 1} : 빈 문장" )
            if problems :
                result['problems'] += problems
            else :
                result['kept'].append( ( text , refs ) )

        # 근거 이슈 평가 ( 판정은 코드가 정한다 , AI 이유가 검사에 걸리면 코드가 만든 이유로 )
        answer_map = { }
        for e in answer.get( "evaluations" ) or [ ] :
            answer_map[ e.get( "issueId" ) ] = e
        for b in p['basis'] :
            e = answer_map.get( b['issueId'] , { } )
            follow_numbers = { s['no'] for s in sources if s['kind'] == "후속글" and s['issueId'] == b['issueId'] }
            matches = { r for r in e.get( "matches" ) or [ ] if r in follow_numbers }
            cause_sources = [ r for r in e.get( "causeSources" ) or [ ] if r in matches ]

            fact = "후속 글 있음" if matches else "후속 글 없음"
            if not matches :
                impact = "확인 못 함"
            elif e.get( "cause" ) == "있음" and cause_sources :
                impact = "원인 언급"
            elif e.get( "cause" ) == "없음" :
                impact = "언급 없음"
            else :
                impact = "확인 못 함"

            # 이유가 비었으면 ( 평가가 빠짐 ) 출처 검사는 하지 않고 코드가 만든 이유로
            reason = ( e.get( "reason" ) or "" ).strip()
            problems , refs = check_text( f"근거 {b['position']} 이유" , reason , e.get( "reasonSources" ) ) if reason else ( [ f"근거 {b['position']} 평가가 없음" ] , [ ] )
            if problems :
                result['problems'] += problems
                reason = self.code_reason( b , sources , matches )
            else :
                reason = f"{reason} [{','.join( str( r ) for r in refs )}]"
            result['basis'].append( { "issueId" : b['issueId'] , "fact" : fact , "impact" : impact , "reason" : reason ,
                                      "matches" : sorted( matches ) } )
        return result

    # AI 이유를 쓸 수 없을 때 코드가 만드는 이유 ( 후속 글 수와 채널 수 , 업종 숫자 , 출처 번호 )
    def code_reason( self , b , sources , matches ) :
        parts = [ ]
        refs = sorted( matches )
        if matches :
            channels = { s['channel'] for s in sources if s['no'] in matches }
            parts.append( f"후속 글 {len( matches )}개 ( 채널 {len( channels )}곳 )" )
        else :
            parts.append( "후속 글 없음" )
        for s in sources :
            if s['kind'] == "업종" and s['issueId'] == b['issueId'] :
                parts.append( s['label'] )
                refs.append( s['no'] )
        text = ". ".join( parts )
        return f"{text} [{','.join( str( r ) for r in sorted( refs ) )}]" if refs else text

    # 6. 예측 하나 피드백 ( 묻기 ==>> 검사 ==>> 문제가 있으면 한 번 다시 묻기 ==>> 결과 모양 )
    def feedback_one( self , p , follows ) :
        sources = self.build_sources( p , follows )
        prompt = self.prompt( p , sources )
        first = self.inspect( p , sources , server1_client.ask_json( prompt , self.schema ) )
        final = first
        retries = 0
        if first['problems'] :
            retries = 1
            fix = prompt + "\n[앞 답의 문제]\n" + "\n".join( "- " + x for x in first['problems'] ) + "\n문제를 고쳐 같은 모양으로 다시 답해.\n"
            second = self.inspect( p , sources , server1_client.ask_json( fix , self.schema ) )
            # 다시 물은 답이 남는 문장이 같거나 많으면 그 답을 쓴다
            if len( second['kept'] ) >= len( first['kept'] ) :
                final = second

        # 피드백 글 ( 문장 끝에 출처 번호 [1,4] , 남은 문장이 적으면 만들지 못한 것으로 )
        if len( final['kept'] ) >= self.min_sentences :
            feedback = " ".join( f"{text} [{','.join( str( r ) for r in refs )}]" for text , refs in final['kept'] )
        else :
            feedback = self.fallback

        # 출처 ( AI 가 같은 일이라고 고른 후속 글만 confirmed )
        confirmed = set( )
        for b in final['basis'] :
            confirmed |= set( b['matches'] )
        footnotes = [ ]
        for s in sources :
            footnotes.append( { "no" : s['no'] , "issueId" : s['issueId'] , "kind" : s['kind'] , "messageId" : s['messageId'] ,
                                "code" : s['code'] , "value" : s['value'] , "similarity" : s['similarity'] ,
                                "confirmed" : s['kind'] == "후속글" and s['no'] in confirmed } )
        quality = { "sentences" : final['sentences'] , "dropped" : final['sentences'] - len( final['kept'] ) , "retries" : retries ,
                    "badSources" : first['bad_sources'] , "badNumbers" : first['bad_numbers'] }
        basis = [ { "issueId" : b['issueId'] , "fact" : b['fact'] , "impact" : b['impact'] , "reason" : b['reason'] } for b in final['basis'] ]
        return { "predictionId" : p['predictionId'] , "feedback" : feedback , "basis" : basis , "footnotes" : footnotes , "quality" : quality }

    # 대상일 뒤 글과 벡터 ( 같은 날 예측이 여럿이면 한 번만 받는다 )
    def follow_messages( self , target_date , cache ) :
        if target_date not in cache :
            follow_list = issue_service.clean( server1_client.feedback_messages( target_date ) )
            vectors = self.normalize( embedder.embed( [ m['text'] for m in follow_list ] ) ) if follow_list else None
            cache[ target_date ] = ( follow_list , vectors )
        return cache[ target_date ]

    # 전체 실행 : 기다리는 예측 받기 ==>> 예측마다 출처 만들고 묻기 ==>> 결과 만들기 ( 서버3 job_worker.py 가 부르고 , 결과를 작업 큐 결과 칸에 쓴다 )
    # scheduled_for : 회차 시각 ( 서버1 이 작업 큐에 넣은 값 , 예 : 2026-11-30 08:40 )
    # retry_errors : True 면 오류를 그대로 일으킨다 ==>> job_worker.py 가 3번까지 다시 하고 , 3번 다 실패하면 서버1 이 실패로 남긴다
    #                False 면 결과를 실패로 만들어 돌려준다
    def build_result( self , scheduled_for , retry_errors = False ) :
        result_list = [ ]
        status = "성공"
        try :
            prediction_list = server1_client.feedback_targets()
            print( "AI 피드백" , scheduled_for , ": 기다리는 예측" , len( prediction_list ) , "개" )
            if len( prediction_list ) == 0 :
                status = "자료 없음"
            cache = { }
            skipped = 0
            for p in prediction_list :
                # 12-15 예측 하나가 실패해도 ( Gemini 오류 등 ) 나머지는 저장한다 ==>> 빠진 예측은 피드백이 비어 있어 서버1 이 30분마다 다시 부탁한다
                try :
                    follow_list , vectors = self.follow_messages( p['targetDate'] , cache )
                    follows = { }
                    for b in p['basis'] :
                        follows[ b['issueId'] ] = self.find_follows( b , follow_list , vectors ) if follow_list else [ ]
                    result_list.append( self.feedback_one( p , follows ) )
                except Exception as e :
                    skipped += 1
                    print( "AI 피드백 예측" , p.get( 'predictionId' ) , "건너뜀 :" , e )
            # 모두 실패했으면 회차를 다시 하게 오류로 ( 하나라도 되면 된 것만 성공으로 )
            if skipped > 0 and len( result_list ) == 0 :
                raise Exception( f"예측 {skipped}개 모두 피드백 실패" )
        except Exception as e :
            if retry_errors :
                raise
            print( "AI 피드백 실패 :" , e )
            status = "실패"
            result_list = [ ]

        print( "AI 피드백" , scheduled_for , ":" , status , "예측" , len( result_list ) , "개" )
        return { "scheduledFor" : scheduled_for.isoformat() , "status" : status , "predictions" : result_list }


#----------------------------------------------------------------
# 클래스 밖
# 서비스 객체 생성
feedback_service = FeedbackService()
