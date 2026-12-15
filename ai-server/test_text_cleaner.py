# 이슈 묶기 전에 머리말 , 꼬리말 , 꾸밈 기호를 지우는 TextCleaner.strip 시험 ( 글 고르기 IssueService.clean 포함 )
# Gemini , Redis , 서버1 없이 돈다
# 실행 : ai-server 폴더에서 python -m unittest test_text_cleaner -v

import unittest

from market.text_cleaner import text_cleaner
from market.issue_service import issue_service


class TextCleanerTest( unittest.TestCase ) :

    # 1. 작성자 줄 , 꾸밈 기호 ( ▶ , - ) 는 지우고 내용 , 숫자는 그대로
    def test_author_line_and_symbols( self ) :
        text = "[메리츠증권 반도체/디스플레이 김선우]\n\n▶ 2026년 12월 반도체 수출입통계 잠정치 발표 (~12.10)\n\n- 수출 금액: 130억 5,137만 달러\n(+342.9% YoY, +16.5% MoM)"
        self.assertEqual( text_cleaner.strip( text ) ,
                          "2026년 12월 반도체 수출입통계 잠정치 발표 (~12.10)\n수출 금액: 130억 5,137만 달러\n(+342.9% YoY, +16.5% MoM)" )

    # 2. 줄 앞에 붙은 작성자 , 뒤에 붙은 ∥작성자 , 가운데 ( 증권사 ) 는 떼기
    def test_author_inside_line( self ) :
        self.assertEqual( text_cleaner.strip( "[삼성 이영진] 세일즈포스(CRM) F3Q27 실적 요약" ) , "세일즈포스(CRM) F3Q27 실적 요약" )
        self.assertEqual( text_cleaner.strip( "[ETF·파생 전략] 12월 정기변경 (2026.12.2)∥미래에셋증권 윤재홍" ) , "[ETF·파생 전략] 12월 정기변경 (2026.12.2)" )
        self.assertEqual( text_cleaner.strip( "📌 RFHIC – 완벽한 삼중주 (한국투자증권)" ) , "RFHIC – 완벽한 삼중주" )

    # 3. 회사 이름이 들어간 제목 줄은 지우지 않는다 ( 증권사 이름 뒤에 띄어쓰기가 없음 )
    def test_keep_title_with_company( self ) :
        for title in [ "[삼성전자 4분기 실적 발표]" , "[신한지주 배당 확대]" , "[SK하이닉스 자사주 매매 현황]" , "[단독] 테라팹, 인텔 14A 적용" , "[증권사 목표주가 상향]" ] :
            self.assertEqual( text_cleaner.strip( title ) , title )

    # 4. 인사 , 끝인사 , 채널 홍보 , 출처 , 면책 문구 , 링크 안내 , 중국어 원문 줄은 지우기
    def test_drop_footer_lines( self ) :
        text = "\n".join( [
            "안녕하세요, 대신증권 이경민입니다." ,
            "엔비디아 실적 전망 상향" ,
            "- 출처: 로이터" ,
            "(자료: KIND)" ,
            "출처: The Information (12/2)" ,
            "*본 내용은 당사의 코멘트 없이 국내외 언론사 뉴스를 인용한 것으로 별도의 승인 절차 없이 제공합니다." ,
            "(위 문자의 내용은 컴플라이언스의 승인을 득하였음)" ,
            "▼[자료 링크]" ,
            "📎PDF | ➡️보고서원문| 🔴AI요약/해설" ,
            ">高盛：去全球化陷阱锁死供给，铜、油短缺时间恐超传统周期" ,
            "텔레그램 공개 채널: @defence_24" ,
            "감사합니다." ,
        ] )
        self.assertEqual( text_cleaner.strip( text ) , "엔비디아 실적 전망 상향" )

    # 4-1. 내용 속 낱말 ( 컴플라이언스 ) , 숫자가 담긴 차트 설명 줄은 남기기 ( run 19 에서 잘못 지워졌던 줄 )
    def test_keep_content_lines( self ) :
        text = "우리는 엔비디아 AI 인프라 공급에 있어 엔드투엔드 컴플라이언스 비즈니스를 제공\n차트: 2026년 11월 미국 CPI에서 주거비는 +0.3%\n(차트 : 중국 화타이증권)"
        self.assertEqual( text_cleaner.strip( text ) , "우리는 엔비디아 AI 인프라 공급에 있어 엔드투엔드 컴플라이언스 비즈니스를 제공\n차트: 2026년 11월 미국 CPI에서 주거비는 +0.3%" )

    # 5. 줄 앞의 >> , ㄴ 은 떼고 , 기호만 있는 줄 ( > , ■ ) 은 빼기 , + - % $ 는 남기기
    def test_line_marks( self ) :
        text = ">>골드만삭스: 구리 부족 길어질 가능성\n>\n■\nㄴ테온 +41.40% 폭등 , 목표주가 $250"
        self.assertEqual( text_cleaner.strip( text ) , "골드만삭스: 구리 부족 길어질 가능성\n테온 +41.40% 폭등 , 목표주가 $250" )

    # 6. 글 고르기 : 지운 글을 text 에 넣고 , 지우고 20자도 안 남으면 원문 그대로
    def test_clean_uses_stripped_text( self ) :
        message_list = [
            { "messageId" : 1 , "body" : "[대신증권 이경민]\n미국 하원 에너지 인프라 인허가 개혁 법안 통과\n감사합니다." , "postedAt" : "2026-12-14T07:10:00" } ,
            { "messageId" : 2 , "body" : "[삼성 이영진]\n짧은 글\n감사합니다. 텔레그램 채널 홍보입니다" , "postedAt" : "2026-12-14T07:11:00" } ,
            { "messageId" : 3 , "body" : "짧음 https://t.me/abc" , "postedAt" : "2026-12-14T07:12:00" } ,
        ]
        result = issue_service.clean( message_list )
        self.assertEqual( [ m['messageId'] for m in result ] , [ 1 , 2 ] )
        self.assertEqual( result[0]['text'] , "미국 하원 에너지 인프라 인허가 개혁 법안 통과" )
        self.assertEqual( result[1]['text'] , "[삼성 이영진]\n짧은 글\n감사합니다. 텔레그램 채널 홍보입니다" )


if __name__ == "__main__" :
    unittest.main()
