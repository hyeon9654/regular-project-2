# 임베딩 전에 텔레그램 글에서 머리말 , 꼬리말 , 꾸밈 기호를 지운다
# 왜 : 임베딩이 내용보다 글 양식을 크게 봐서 , 같은 증권사 머리말이 붙은 다른 소식끼리 가깝게 나온다
#      ( 예 : [메리츠증권 …] ▶ DRAM 수출 , [메리츠증권 …] ▶ CCL 수출 )
# 시험 ( 글 210개 , 정답 쌍 94개 , ko-sroberta 128토큰 ) : AUC 0.883 ==>> 0.903
# 원문 ( message ) 표에는 그대로 남고 , 이슈 묶기 ( 임베딩 , Gemini 요약 ) 에만 지운 글을 쓴다

# 정규표현식 ( 글자 모양으로 찾기 , 바꾸기 )
import re
# 글자 종류 알아보기 ( 이모지 , 기호인지 )
import unicodedata


class TextCleaner :
    # 생성자
    def __init__( self ) :
        # 증권사 , 리서치 이름 ( [삼성 이영진] , [메리츠증권 반도체/디스플레이 김선우] , [KB: 산업] 같은 작성자 줄을 알아보는 데 쓴다 )
        # 이름 뒤에 띄어쓰기 , : , / , ] 가 올 때만 ( (?=…) : 뒤를 확인만 하고 지우지는 않음 )
        # ==>> [삼성전자 실적 발표] , [신한지주 배당] , [증권사 목표주가] 같은 제목 줄은 지우지 않는다
        broker = r"(\S+증권|리서치센터|삼성|하나|메리츠|대신|미래에셋|KB|한국투자|한투|키움|신한|NH|유안타|IBK|교보|이베스트|하이투자)(?=[\s:/\]])"
        # 줄 앞에 붙은 작성자 [ … ] 떼기
        self.author_prefix = re.compile( r"^\[[^\]]{0,50}" + broker + r"[^\]]{0,50}\]\s*" )
        # 줄 전체를 지울 모양 ( re.compile : 모양을 미리 만들어 두고 여러 번 쓴다 , IGNORECASE : 대소문자 구분 안 함 )
        drop_list = [
            r"^\[[^\]]{0,50}" + broker + r"[^\]]{0,50}\]$" ,               # [삼성 이영진]
            r"^◈.*◈$" ,                                                     # ◈하나증권 해외주식분석◈
            r"T\.\s?0\d{1,2}-\d{3,4}-\d{4}" ,                               # 전화번호가 있는 줄
            r"^안녕하세요" ,                                                # 인사
            r"감사(합니다|드립니다)[.!]?$" ,                                # 끝인사
            r"텔레그램.{0,10}채널" ,                                        # 채널 홍보
            r"^[-*•]?\s*\(?\s*(출처|자료)\s*[:：]" ,                         # - 출처 : 로이터 , ( 자료 : KIND )
            r"^\(\s*차트\s*[:：]" ,                                          # ( 차트 : 중국 화타이증권 ) , 차트 설명 줄 ( 차트 : 11월 CPI … ) 은 남김
            r"원문\s*(\(|:|$)" ,                                            # TechTarget 원문 ( 2026.12.01 ):
            # 면책 문구 ( 내용 속 "컴플라이언스" 같은 낱말은 남기고 , 면책 문장 모양일 때만 )
            r"(컴플라이언스의 승인|Compliance 규정|당사의 코멘트 없이)" ,
            r"^\*\s*(본|동)\s*(내용|자료)(은|는)" ,                          # *본 내용은 … , *동 자료는 …
            r"(자료 링크|보고서\s*원문|보고서를 참고|PDF)" ,                  # 링크 안내
            r"^종목공시\s*:?$" ,
            r"^기준\s*[:：]" ,                                              # 기준 : 2026년 12월 2일 장마감 기준
            r"^\[공지\]" ,
        ]
        self.drop_list = [ re.compile( p , re.IGNORECASE ) for p in drop_list ]
        # 꾸밈 기호 ( 이모지는 글자 종류로 , 나머지는 이 목록으로 )
        self.symbols = "■□▶▷►◀◁→←↑↓➡•◆◇◈▼▲△▽★☆※◎○●ㆍ️‍"

    # 중국어 원문 줄인지 ( 한글이 하나도 없고 한자가 5자 이상 )
    def is_chinese( self , line ) :
        han = sum( 1 for ch in line if "一" <= ch <= "鿿" )
        hangul = sum( 1 for ch in line if "가" <= ch <= "힣" )
        return hangul == 0 and han >= 5

    # 꾸밈 기호를 띄어쓰기로 ( 숫자 , 글자 , % $ + - . , / ( ) 는 남긴다 )
    def strip_symbols( self , line ) :
        char_list = [ ]
        for ch in line :
            # unicodedata.category( 글자 ) : 글자 종류 , So = 기호 ( 이모지 포함 ) , Sk = 꾸밈 기호
            if unicodedata.category( ch ) in ( "So" , "Sk" , "Cs" , "Co" ) or ch in self.symbols :
                char_list.append( " " )
            else :
                char_list.append( ch )
        line = "".join( char_list )
        # 줄 앞의 >> , ㄴ , : , - 떼기
        line = re.sub( r"^\s*(>+|ㄴ|:|-)\s*" , "" , line )
        # 여러 칸 띄어쓰기를 한 칸으로
        return re.sub( r"\s+" , " " , line ).strip()

    # 글 하나 ==>> 머리말 , 꼬리말 , 꾸밈 기호를 지운 글
    def strip( self , text ) :
        keep_list = [ ]
        for line in text.split( "\n" ) :
            line = line.strip()
            # 1. 줄 앞 작성자 , 뒤의 ∥미래에셋증권 윤재홍 , 가운데 ( 한국투자증권 ) 떼기
            line = self.author_prefix.sub( "" , line )
            line = re.sub( r"\s*∥.*$" , "" , line )
            line = re.sub( r"\(\s*\S{0,10}증권\s*\)" , "" , line )
            # 2. 빈 줄 , 지울 모양의 줄 , 중국어 원문 줄은 빼기
            if line == "" or self.is_chinese( line ) :
                continue
            if any( p.search( line ) for p in self.drop_list ) :
                continue
            # 3. 꾸밈 기호 지우기 , 기호만 남은 줄은 빼기 ( [\W_] : 글자 , 숫자가 아닌 것 )
            line = self.strip_symbols( line )
            if re.sub( r"[\W_]" , "" , line ) == "" :
                continue
            keep_list.append( line )
        return "\n".join( keep_list )


#----------------------------------------------------------------
# 클래스 밖
# 서비스 객체 생성
text_cleaner = TextCleaner()
