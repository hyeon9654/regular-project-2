# AI 피드백 서비스 ( 거래일 08:40 , 서버1 이 작업 큐에 부탁하면 서버3 job_worker.py 가 실행 )
# 하는 일
#   1. 서버1 에서 AI 피드백을 기다리는 예측을 받는다 ( 채점은 끝났고 피드백이 없는 예측 )
#      예측마다 방향 · 범위 , 근거 글 , 근거 이슈 , 채점 4줄 , 실제 등락률 , 그날 장 마감 뒤 이슈 , 업종 등락률이 함께 온다
#   2. 예측마다 Gemini 에게 한 번 묻는다 ( 서버1 이 대신 부름 )
#      답 : 피드백 글 + 근거 이슈마다 사실 ( 일어남 / 안 일어남 / 알 수 없음 ) , 영향 ( 주원인 / 일부 / 무관 ) , 이유
#   3. 모두 모아 작업 큐 결과 칸에 한 번에 쓴다 ==>> 서버1 이 읽어 run , prediction.feedback , evaluation 표에 저장
#   예측이 없으면 자료 없음 , 중간에 오류가 나면 3번까지 다시 하고 그래도 안 되면 서버1 이 실패로 남긴다 ( 서버1 이 30분마다 다시 부탁한다 )

# 서버1 에 Redis 로 묻기 ( 기다리는 예측 받기 , 질문 )
from market.server1_client import server1_client


class FeedbackService :
    # 생성자
    def __init__( self ) :
        self.facts = [ "일어남" , "안 일어남" , "알 수 없음" ]       # 근거 이슈가 말한 일이 실제로 있었는지
        self.impacts = [ "주원인" , "일부" , "무관" ]               # 그날 지수 움직임에 준 영향
        self.flat = 0.20                                          # 등락률이 0.20% 미만이면 보합 ( 서버1 채점과 같은 기준 )
        # 답의 모양 ( 이슈 묶기와 같은 방식 , enum : 이 글자들 중 하나만 )
        evaluation_schema = {
            "type" : "OBJECT" ,
            "required" : [ "issueId" , "fact" , "impact" , "reason" ] ,
            "properties" : {
                "issueId" : { "type" : "INTEGER" } ,
                "fact"    : { "type" : "STRING" , "enum" : self.facts } ,
                "impact"  : { "type" : "STRING" , "enum" : self.impacts } ,
                "reason"  : { "type" : "STRING" }
            }
        }
        self.schema = {
            "type" : "OBJECT" ,
            "required" : [ "feedback" , "evaluations" ] ,
            "properties" : {
                "feedback"    : { "type" : "STRING" } ,
                "evaluations" : { "type" : "ARRAY" , "items" : evaluation_schema }
            }
        }

    # 등락률 ==>> 방향 글자 ( 서버1 ScoreService.findDirection 과 같은 규칙 )
    def direction( self , change ) :
        if abs( change ) < self.flat :
            return "보합"
        return "상승" if change > 0 else "하락"

    # 1. 질문 만들기 ( 예측 한 개 )
    def prompt( self , p ) :
        prompt  = "너는 은행 시황 터미널에서 직원들의 코스피 · 코스닥 예측 연습을 돕는 교육 담당자야.\n"
        prompt += "직원이 장 시작 전에 쓴 예측을 장 마감 뒤 실제 결과와 견줘 피드백해. JSON 으로만 답해.\n"
        prompt += "- feedback : 3~5문장 한국어. 맞힌 것 , 놓친 것 , 다음 예측에서 고칠 점. 숫자는 아래 자료에 있는 것만 쓰고 지어내지 마.\n"
        prompt += "- evaluations : 근거 이슈마다 한 개씩 ( 아래 근거 이슈 번호 issueId 를 모두 , 그대로 )\n"
        prompt += "  fact : 그 이슈가 말한 일이 실제로 일어났으면 일어남 , 아니면 안 일어남 , 아래 자료로 판단할 수 없으면 알 수 없음\n"
        prompt += "  impact : 그날 지수 움직임의 주된 이유였으면 주원인 , 영향이 조금 있었으면 일부 , 관계없었으면 무관\n"
        prompt += "  reason : 1~2문장 한국어 , 그날 이슈나 업종 등락률을 근거로\n"
        prompt += "- 특정 종목을 사라 , 팔라는 말은 하지 마.\n\n"

        # 예측
        prompt += f"[대상일] {p['targetDate']}\n"
        prompt += f"[예측] 코스피 {p['kospiDir']} {p['kospiLo']} ~ {p['kospiHi']}% , 코스닥 {p['kosdaqDir']} {p['kosdaqLo']} ~ {p['kosdaqHi']}%\n"
        prompt += f"[근거 글] {p['reason']}\n"
        prompt += "[근거 이슈] ( 1번이 핵심 근거 )\n"
        for b in p['basis'] :
            prompt += f"- {b['position']}번 issueId={b['issueId']} : {b.get( 'title' ) or ''} / {b.get( 'summary' ) or ''}\n"

        # 실제 결과와 채점
        kospi = p['kospiChange']
        kosdaq = p['kosdaqChange']
        prompt += f"[실제] 코스피 {kospi:+.2f}% {self.direction( kospi )} , 코스닥 {kosdaq:+.2f}% {self.direction( kosdaq )} ( 0.20% 미만이면 보합 )\n"
        prompt += "[채점] "
        for s in p['scores'] :
            prompt += f"{s['item']} {s['result']} {s['points']}점 , "
        prompt += f"총점 {p['totalScore']} / 100\n"

        # 그날 장 마감 뒤 이슈 ( 순위 순서 )
        prompt += "[그날 장 마감 뒤 이슈]\n"
        for issue in p.get( 'dayIssues' ) or [ ] :
            prompt += f"- {issue['ranking']}위 {issue['title']} / {issue.get( 'summary' ) or ''}\n"

        # 업종 등락률 ( 높은 순서로 온다 ==>> 위 5개 , 아래 5개 )
        sectors = p.get( 'sectors' ) or [ ]
        if sectors :
            # 업종:전기전자 ==>> 전기전자
            text_list = [ f"{x['code'].replace( '업종:' , '' )} {x['value']:+.2f}%" for x in sectors ]
            prompt += "[업종 등락률 높은 5개] " + " , ".join( text_list[0:5] ) + "\n"
            prompt += "[업종 등락률 낮은 5개] " + " , ".join( text_list[-5:] ) + "\n"
        return prompt

    # 2. Gemini 답 확인 ==>> 결과 모양
    #    근거 이슈마다 평가가 하나씩 있어야 서버1 이 저장한다
    #    답에 빠진 이슈 , 정해진 말이 아닌 판정은 "알 수 없음 , 무관" 으로 채운다 ( 이유에 그렇게 적는다 )
    def check( self , p , answer ) :
        # { 이슈 번호 : 평가 } 로 바꿔 두기
        answer_map = { }
        for e in answer.get( "evaluations" , [ ] ) :
            answer_map[ e.get( "issueId" ) ] = e

        basis_list = [ ]
        for b in p['basis'] :
            e = answer_map.get( b['issueId'] , { } )
            fact = e.get( "fact" )
            impact = e.get( "impact" )
            reason = ( e.get( "reason" ) or "" ).strip()
            if fact not in self.facts or impact not in self.impacts or reason == "" :
                fact , impact , reason = "알 수 없음" , "무관" , "AI 답에 이 근거 이슈 평가가 없어 판단하지 못함"
            basis_list.append( { "issueId" : b['issueId'] , "fact" : fact , "impact" : impact , "reason" : reason } )

        feedback = ( answer.get( "feedback" ) or "" ).strip()
        if feedback == "" :
            raise Exception( "AI 답에 피드백 글이 없음" )
        return { "predictionId" : p['predictionId'] , "feedback" : feedback , "basis" : basis_list }

    # 전체 실행 : 기다리는 예측 받기 ==>> 예측마다 묻기 ==>> 결과 만들기 ( 서버3 job_worker.py 가 부르고 , 결과를 작업 큐 결과 칸에 쓴다 )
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
            for p in prediction_list :
                answer = server1_client.ask_json( self.prompt( p ) , self.schema )
                result_list.append( self.check( p , answer ) )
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
