# AI 도우미 서비스 ( T4 , 직원 질문 ==>> 도구로 자료를 찾아 Gemini 가 답 )
# 공부한 랭그래프 에이전트 ( day107 ) 와 같은 흐름
#   START ==>> agent ( LLM 이 답할지 , 도구를 부를지 정한다 ) ==>> 도구를 부르면 tools ==>> 다시 agent ==>> ... ==>> 답
# 다른 점 하나 : 서버3 은 인터넷과 키가 없어서 ChatGoogleGenerativeAI 대신 서버1 에 Redis 요청 chat 으로 Gemini 를 부른다 ( server1_client.py )
#   그래서 agent 노드에서 랭체인 메세지 ==>> Gemini 모양으로 바꿔 보내고 , 받은 답 ==>> AIMessage 로 바꾼다
# 도구 4개 ( 직원 웹 T4 에 쓴 이름 )
#   이슈 찾기 , 시장 값 보기 , 내 예측과 피드백 , 채점 규칙
# 대화는 저장하지 않는다 ( 직원 웹이 지금까지 대화를 매번 함께 보낸다 )

# re : 정규 표현식 ( 피드백 글 속 출처 번호 [1,4] 지우기 )
import re
# 날짜 ( 안내 글에 넣을 오늘 날짜 , 12-24 )
import datetime as dt
# 랭체인 도구 만들기 , 메세지 종류
from langchain_core.tools import tool
from langchain_core.messages import HumanMessage , AIMessage , ToolMessage
# 랭그래프 : 상태 그래프 , 메세지 상태 , 시작점 , 도구 노드 , 도구를 부를지 나누는 조건
from langgraph.graph import StateGraph , MessagesState , START
from langgraph.prebuilt import ToolNode , tools_condition
# 서버1 내부 API ( 도구 대화 , 이슈 , 시장 값 , 예측 )
from market.server1_client import server1_client


class AssistantService :
    # 생성자
    def __init__( self ) :
        # 도구 이름 ( 영어 , LLM 이 부를 때 쓰는 이름 ) : 화면에 보일 이름
        self.labels = {
            "find_issues"    : "이슈 찾기" ,
            "market_values"  : "시장 값 보기" ,
            "my_predictions" : "내 예측과 피드백" ,
            "scoring_rules"  : "채점 규칙"
        }
        # ECOS 항목 이름 ( 서버1 IndicatorService.ECOS_CODES )
        self.names = {
            "KOSPI" : "코스피 지수" , "KOSDAQ" : "코스닥 지수" , "FRGN_NET" : "외국인 순매수 ( 억 원 )" ,
            "USDKRW" : "원/달러 환율" , "KTB3Y" : "국고채 3년 ( % )"
        }
        # 대화 내내 지킬 안내 ( 시스템 메세지 )
        self.system  = "너는 은행 시황 터미널의 AI 도우미야. 직원이 다음 거래일 코스피 · 코스닥의 방향과 등락률 범위를 예측하는 연습을 돕는다.\n"
        self.system += "- 이슈 , 시장 값 , 직원의 예측과 피드백 , 채점 규칙은 반드시 도구로 확인하고 , 도구 결과에 없는 숫자나 사실은 지어내지 마.\n"
        self.system += "- 직원 대신 방향과 범위를 정해 주지 마. 근거를 정리하고 따져 볼 점을 짚어 주되 , 결정은 직원이 하게 해.\n"
        self.system += "- 특정 종목을 사라 , 팔라는 말은 하지 마. 시황 예측 연습과 관계없는 질문은 정중히 거절해.\n"
        self.system += "- 한국어로 3~6문장 , 필요하면 - 로 시작하는 짧은 목록. 표 , 굵은 글씨 같은 마크다운은 쓰지 마."

    # 1. 도구 만들기
    # 함수 안에서 @tool 을 만들면 , 도구가 이 직원의 번호 ( user_id ) 를 기억한다 ( 내 예측 도구가 다른 직원 예측을 보지 않게 )
    # !중요! """ 설명 """ 은 LLM 이 이 도구를 언제 쓸지 판단하는 근거 , 받는 값은 타입을 꼭 적는다
    def tools( self , user_id ) :

        @tool
        def find_issues( keyword : str = "" ) -> str :
            """텔레그램 시황 채널 글을 묶은 최근 이슈 Top 20 ( 순위 , 점수 , 제목 , 요약 , 업종 , 종목 ) 을 볼 때 사용합니다. keyword 를 주면 제목 · 요약 · 업종 · 종목에 그 말이 들어간 이슈만 봅니다."""
            data = server1_client.issues()
            if data.get( "runId" ) is None :
                return "아직 묶은 이슈가 없습니다."
            issue_list = data.get( "issues" ) or [ ]
            if keyword.strip() != "" :
                word = keyword.strip()
                found = [ i for i in issue_list if word in ( i.get( "title" ) or "" ) + ( i.get( "summary" ) or "" ) + ( i.get( "sectors" ) or "" ) + ( i.get( "stocks" ) or "" ) ]
                if len( found ) == 0 :
                    return f"'{word}' 이 들어간 이슈가 없습니다. 이번 회차 상위 이슈 : " + " , ".join( i['title'] for i in issue_list[0:5] )
                issue_list = found
            text = f"{data['scheduledFor']} 회차 이슈 ( 글 {data.get( 'messageCount' )}개 , 채널 {data.get( 'channelCount' )}곳 )\n"
            for i in issue_list :
                text += f"- {i['ranking']}위 ( {i['score']}점 ) {i['title']} : {i.get( 'summary' ) or ''} [ 업종 {i.get( 'sectors' ) or '없음'} , 종목 {i.get( 'stocks' ) or '없음'} ]\n"
            return text

        @tool
        def market_values() -> str :
            """ECOS 와 KRX 에서 받은 최근 시장 값 ( 코스피 · 코스닥 지수 , 외국인 순매수 , 원/달러 환율 , 국고채 3년 금리 , 업종 등락률 ) 을 볼 때 사용합니다."""
            value_list = server1_client.indicators()
            if len( value_list ) == 0 :
                return "아직 받은 시장 값이 없습니다."
            text = ""
            # ECOS : 항목마다 최근 2개 ( 늦은 날이 앞 )
            for code , name in self.names.items() :
                rows = [ v for v in value_list if v['code'] == code ]
                if len( rows ) == 0 :
                    continue
                text += f"- {name} {rows[0]['tradeDate']} : {rows[0]['value']}"
                if len( rows ) > 1 :
                    before = rows[1]['value']
                    text += f" ( 앞 거래일 {rows[1]['tradeDate']} {before}"
                    if code in ( "KOSPI" , "KOSDAQ" ) and before :
                        text += f" , 등락률 {( rows[0]['value'] - before ) / before * 100:+.2f}%"
                    text += " )"
                text += "\n"
            # KRX : 가장 최근 하루치 업종 등락률 ( 높은 순서 )
            sectors = [ v for v in value_list if v['source'] == "KRX" ]
            if sectors :
                rows = [ f"{v['code'].replace( '업종:' , '' )} {v['value']:+.2f}%" for v in sectors ]
                text += f"- 업종 등락률 {sectors[0]['tradeDate']} 높은 5개 : " + " , ".join( rows[0:5] ) + "\n"
                text += "- 업종 등락률 낮은 5개 : " + " , ".join( rows[-5:] ) + "\n"
            return text

        @tool
        def my_predictions() -> str :
            """질문한 직원이 쓴 최근 예측 5개 ( 방향 , 범위 , 근거 글 , 근거 이슈 ) 와 채점 결과 , 실제 등락률 , AI 피드백 , 근거 이슈 평가를 볼 때 사용합니다."""
            prediction_list = server1_client.predictions( user_id )
            if len( prediction_list ) == 0 :
                return "아직 제출한 예측이 없습니다."
            # 피드백 글 속 출처 번호 [1,4] 지우기 ( 12-15 , 도우미 답에 번호가 섞이지 않게 )
            # re.sub( 패턴 , 바꿀글자 , 글 ) : \[[\d,]+\] = 대괄호 안에 숫자와 쉼표만 있는 것
            def unmark( text ) :
                return re.sub( r"\s*\[[\d,]+\]" , "" , text or "" )

            text = ""
            for p in prediction_list :
                text += f"[{p['targetDate']} 예측] 코스피 {p['kospiDir']} {p['kospiLo']} ~ {p['kospiHi']}% , 코스닥 {p['kosdaqDir']} {p['kosdaqLo']} ~ {p['kosdaqHi']}%\n"
                text += f"- 근거 글 : {p['reason']}\n"
                for b in p.get( 'basis' ) or [ ] :
                    text += f"- 근거 이슈 {b['position']} : {b.get( 'title' ) or ''}"
                    if b.get( 'fact' ) :
                        text += f" ==>> AI 평가 {b['fact']} , {b['impact']} , {unmark( b['reason'] )}"
                    text += "\n"
                if p.get( 'totalScore' ) is None :
                    text += "- 아직 채점 전\n"
                else :
                    text += f"- 실제 코스피 {p['kospiChange']:+.2f}% , 코스닥 {p['kosdaqChange']:+.2f}% , 총점 {p['totalScore']} : "
                    text += " , ".join( f"{s['item']} {s['result']} {s['points']}" for s in p.get( 'scores' ) or [ ] ) + "\n"
                if p.get( 'feedback' ) :
                    text += f"- AI 피드백 : {unmark( p['feedback'] )}\n"
            return text

        @tool
        def scoring_rules() -> str :
            """예측 채점 방식 ( 방향 점수 , 범위 점수 , 보합 기준 , 잠금 시각 , 채점 시각 ) 을 설명할 때 사용합니다."""
            text  = "- 100점 만점 : 코스피 방향 30 , 코스피 범위 20 , 코스닥 방향 30 , 코스닥 범위 20\n"
            text += "- 방향 : 실제 등락률이 0.20% 미만이면 보합 , 아니면 상승 · 하락 , 맞히면 30점 , 틀리면 0점\n"
            text += "- 범위 : 실제 등락률이 범위 안 ( 끝 포함 ) 이면 점수 , 밖이면 0점 , 폭 1%p 까지 20점 , 넓을수록 깎여 6%p 면 0점 ( 20 × ( 6 - 폭 ) ÷ 5 )\n"
            text += "- 대상일 9시에 잠기고 , 다음 거래일 8시 ECOS 값으로 자동 채점 , 8시 40분에 AI 피드백\n"
            return text

        return [ find_issues , market_values , my_predictions , scoring_rules ]

    # 2. 도구 설명 ==>> Gemini 모양 ( 이름 , 설명 , 받는 값 )
    # tool.args : { 받는 값 이름 : { "type" : "string" , "default" : "" , ... } } ( 받는 값이 없으면 빈 딕셔너리 )
    def declarations( self , tool_list ) :
        result = [ ]
        for t in tool_list :
            item = { "name" : t.name , "description" : t.description }
            if t.args :
                properties = { }
                for name , schema in t.args.items() :
                    properties[ name ] = { "type" : schema.get( "type" , "string" ) }
                item[ "parameters" ] = { "type" : "object" , "properties" : properties }
            result.append( item )
        return result

    # 3. 랭체인 메세지 목록 ==>> Gemini 대화 모양 ( 사람 user , 모델 model )
    def to_contents( self , messages ) :
        contents = [ ]
        for m in messages :
            if isinstance( m , HumanMessage ) :
                contents.append( { "role" : "user" , "parts" : [ { "text" : m.content } ] } )
            elif isinstance( m , AIMessage ) :
                # 이번에 Gemini 가 준 답이면 받은 칸 ( parts ) 그대로 다시 보낸다 ( Gemini 3 은 그래야 도구 결과를 이어서 본다 )
                # 화면에서 온 지난 AI 답이면 글만
                parts = m.additional_kwargs.get( "parts" )
                if parts is None :
                    parts = [ { "text" : m.content } ]
                # 대화 맨 앞이 AI 말이면 뺀다 ( Gemini 대화는 사람 말로 시작 )
                if len( contents ) == 0 :
                    continue
                contents.append( { "role" : "model" , "parts" : parts } )
            elif isinstance( m , ToolMessage ) :
                response = { "name" : m.name , "response" : { "result" : m.content } }
                # Gemini 가 붙인 도구 부르기 번호가 있으면 그대로 ( 내가 붙인 번호 gen- 는 보내지 않는다 )
                if not m.tool_call_id.startswith( "gen-" ) :
                    response[ "id" ] = m.tool_call_id
                part = { "functionResponse" : response }
                # 한 번에 도구 여러 개를 불렀으면 결과도 한 칸에 모은다
                if contents and contents[-1]["role"] == "user" and "functionResponse" in contents[-1]["parts"][0] :
                    contents[-1]["parts"].append( part )
                else :
                    contents.append( { "role" : "user" , "parts" : [ part ] } )
        return contents

    # 4. Gemini 답 한 칸 ==>> AIMessage ( 글 , 부를 도구 목록 tool_calls , 받은 칸 그대로 )
    def to_message( self , content ) :
        parts = content.get( "parts" ) or [ ]
        text = ""
        tool_calls = [ ]
        for i , part in enumerate( parts ) :
            # thought : 모델이 혼자 생각한 글 ( 답이 아님 )
            if "text" in part and not part.get( "thought" ) :
                text += part["text"]
            if "functionCall" in part :
                call = part["functionCall"]
                tool_calls.append( { "name" : call["name"] , "args" : call.get( "args" ) or { } , "id" : call.get( "id" ) or f"gen-{i}" } )
        return AIMessage( content = text , tool_calls = tool_calls , additional_kwargs = { "parts" : parts } )

    # 5. 오늘 날짜 안내 한 줄 ( 12-24 )
    # 왜 : 안내 글에 날짜가 없으면 Gemini 가 오늘을 몰라서 "어제 내 예측" 을 어느 날로 볼지 못 정하고 일반적인 말만 한다
    # 한국은 서머타임이 없어서 UTC+9 로 고정한다 ( dt.timezone( dt.timedelta( hours = 9 ) ) , 서버가 UTC 로 돌아도 한국 날짜 )
    # now : 시험에서 날짜를 정해 줄 수 있게 받는다 ( 없으면 지금 )
    def today_line( self , now = None ) :
        if now is None :
            now = dt.datetime.now( dt.timezone( dt.timedelta( hours = 9 ) ) )
        days = "월화수목금토일"
        # now.weekday( ) : 월요일 0 ~ 일요일 6
        text  = f"\n- 오늘은 {now.year}년 {now.month}월 {now.day}일 ( {days[ now.weekday( ) ]} ) 이야. "
        text += "어제 , 오늘 , 지난주 같은 말은 이 날짜로 따져. 그 날짜를 대상일로 한 예측이 없으면 먼저 그날 예측은 없다고 말하고 , 대상일이 가장 가까운 예측으로 답해."
        return text

    # 6. 질문에 답하기
    # messages : 화면에서 온 대화 [ { "who" : "me" / "ai" , "text" : "..." } , ... ] ( 맨 끝이 이번 질문 )
    # 돌려주는 값 : { "text" : 답 , "tools" : [ 쓴 도구 화면 이름 ] }
    def answer( self , user_id , messages ) :
        tool_list = self.tools( user_id )
        declarations = self.declarations( tool_list )
        # 안내 글 = 지켜야 할 규칙 + 오늘 날짜 ( 질문할 때마다 새로 붙인다 , 자정이 지나도 맞게 )
        system = self.system + self.today_line( )

        # 상태 준비 : 지금까지 대화 ( state ) 를 받아 LLM 이 다음 행동을 정하는 노드
        def agent_node( state ) :
            content = server1_client.chat( system , self.to_contents( state['messages'] ) , declarations )
            return { "messages" : [ self.to_message( content ) ] }

        # 랭그래프 구성 ( 공부한 것과 같은 순서 )
        workflow = StateGraph( MessagesState )
        workflow.add_node( 'agent' , agent_node )
        workflow.add_node( 'tools' , ToolNode( tool_list ) )
        workflow.add_edge( START , 'agent' )
        # 도구 부르기가 있으면 tools , 없으면 끝
        workflow.add_conditional_edges( 'agent' , tools_condition )
        # 도구를 쓴 뒤에는 다시 agent
        workflow.add_edge( 'tools' , 'agent' )
        agent_graph = workflow.compile()

        # 화면 대화 ==>> 랭체인 메세지
        history = [ ]
        for m in messages :
            if m['who'] == "me" :
                history.append( HumanMessage( content = m['text'] ) )
            else :
                history.append( AIMessage( content = m['text'] ) )

        # 실행 ( recursion_limit : 그래프 단계 수 , agent 한 번 · tools 한 번이 각각 1단계 )
        #   10단계 ==>> 도구 부르기는 4번까지 ( 한 번에 도구 여러 개를 부르면 1번으로 센다 ) , 그 뒤 답
        #   5번째 도구 부르기에서 한도를 넘으면 오류 ==>> controller.assistant 가 실패 ( text None ) 로 돌려준다
        result = agent_graph.invoke( { "messages" : history } , config = { "recursion_limit" : 10 } )

        # 쓴 도구 모으기 ( 이번 질문에서 부른 것만 , 같은 도구는 한 번 )
        used = [ ]
        for m in result['messages'][ len( history ) : ] :
            if isinstance( m , AIMessage ) :
                for call in m.tool_calls :
                    label = self.labels.get( call['name'] , call['name'] )
                    if label not in used :
                        used.append( label )

        text = result['messages'][-1].content
        if not text :
            text = "답을 만들지 못했습니다. 질문을 바꿔 다시 물어봐 주세요."
        return { "text" : text , "tools" : used }


#----------------------------------------------------------------
# 클래스 밖
# 서비스 객체 생성
assistant_service = AssistantService()
