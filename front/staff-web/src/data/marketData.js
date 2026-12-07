// 시황 화면 예시 값 ( 구글 시트 "6.DB3 시황" 예시와 같은 값 )
// 서버1 API 가 정해지면 api/client.js 의 EXAMPLE 을 false 로 바꾸고 이 파일은 쓰지 않는다

// 화면마다 보여 줄 시각 ( 예시 상태에서만 쓴다 , 실제로는 지금 시각 )
export const clocks = {
    "/market" : "08:13" ,
    "/market/issues" : "08:13" ,
    "/market/predict" : "08:14:48" ,
    "/market/mid" : "12:02" ,
    "/market/review" : "17:45"
};

// 이슈 ( no : 순위 , id : 이슈 번호 )
const issueRows = [
    {
        no : 1 , id : 4 , title : "미 국채금리 반등, 성장주 부담" , sub : "전기전자 · IT 서비스" , score : 90 ,
        summary : "미 10년물 금리가 4.4%를 다시 넘음. 성장주와 전기전자 업종에 부담." ,
        sectors : [ "전기전자" , "IT 서비스" ] , stocks : [ ] ,
        messages : [ { from : "[채널 B] · 11.27 06:12" , text : "미 10년물 금리 4.4% 재돌파, 성장주 부담" } ]
    } ,
    {
        no : 2 , id : 5 , title : "제약사 기술수출 계약 공시 예고" , sub : "제약 · [종목 C]" , score : 84 ,
        summary : "제약사 한 곳이 기술수출 계약 공시를 예고함." ,
        sectors : [ "제약" ] , stocks : [ "[종목 C]" ] ,
        messages : [ { from : "[채널 E] · 11.27 06:40" , text : "제약사 기술수출 계약 공시 예고" } ]
    } ,
    {
        no : 3 , id : 6 , title : "화학 업황 부진, 중국 증설 부담" , sub : "화학" , score : 79 ,
        summary : "중국 증설로 화학 제품 가격 약세가 이어짐." ,
        sectors : [ "화학" ] , stocks : [ ] ,
        messages : [ { from : "[채널 F] · 11.27 06:48" , text : "화학 업황 부진, 중국 증설 부담 이어짐" } ]
    }
];

// T1 · T7 오늘 ( change 의 color : up 빨강 , down 파랑 , flat 회색 )
export const today = {
    date : "11.27 (금)" ,
    now : "08:13" ,
    quotes : [
        { name : "코스피" , value : "2,617.85" , change : "+0.75%" , color : "up" , source : "ECOS · 11.26 종가" } ,
        { name : "코스닥" , value : "743.05" , change : "+0.13%" , color : "up" , source : "ECOS · 11.26 종가" } ,
        { name : "코스피 외국인" , value : "+1,240억 원" , change : "순매수" , color : "up" , source : "ECOS · 11.26" } ,
        { name : "원/달러" , value : "1,381.20" , change : "매매기준율" , color : "flat" , source : "ECOS · 11.26" } ,
        { name : "국고채 3년" , value : "2.98%" , change : "-0.02%p" , color : "down" , source : "ECOS · 11.26" } ,
        { name : "업종 1위 · 전기전자" , value : "+1.42%" , change : "코스피보다 +0.67%p" , color : "up" , source : "한국거래소 통계정보 · 11.26" }
    ] ,
    round : "07:00" ,
    issues : issueRows ,
    jobs : [
        { time : "07:00" , name : "텔레그램 수집" , server : "서버1" , state : "성공" } ,
        { time : "07:05" , name : "이슈 묶기와 AI 요약" , server : "서버4" , state : "성공" } ,
        { time : "08:00" , name : "ECOS 11.26 값" , server : "서버1" , state : "성공" } ,
        { time : "08:00" , name : "KRX 업종 11.26 값" , server : "서버1" , state : "성공" } ,
        { time : "08:40" , name : "AI 근거 평가" , server : "서버4" , state : "대기" } ,
        { time : "11:50" , name : "텔레그램 수집" , server : "서버1" , state : "대기" } ,
        { time : "11:55" , name : "AI 장중시황" , server : "서버4" , state : "대기" }
    ] ,
    mine : {
        kospi : { direction : "하락" , range : "-1.5 ~ -0.2%" } ,
        kosdaq : { direction : "하락" , range : "-2.0 ~ -0.5%" } ,
        foreign : "순매도" ,
        confidence : 3 ,
        strong : [ "전기전자" , "제약" ] ,
        weak : [ "화학" ]
    } ,
    scores : [ { date : "11.26 (목)" , value : "90.0" } , { date : "11.27 (금)" , value : "채점 전" } ]
};

// T2 이슈 Top 20
export const issues = {
    date : "11.27 (금)" ,
    note : "텔레그램 공개 채널 22곳 · 글 254건 · 같은 소식끼리 묶고 시장과 무관한 것은 빼서 20개 · 제목, 요약, 태그는 AI · 예시" ,
    rounds : [ { time : "07:00" , state : "완료" } , { time : "11:50" , state : "예정" } , { time : "16:00" , state : "예정" } ] ,
    collectedAt : "07:00 수집" ,
    groupedAt : "07:06" ,
    total : 20 ,
    rows : issueRows
};

// T3 · T8 예측 작성 ( leftSeconds : 09:00 잠금까지 남은 초 )
export const prediction = {
    date : "11.27 (금)" ,
    savedAt : "08:14" ,
    leftSeconds : 2712 ,
    form : {
        kospiDir : "하락" , kospiLo : "-1.5" , kospiHi : "-0.2" ,
        kosdaqDir : "하락" , kosdaqLo : "-2.0" , kosdaqHi : "-0.5" ,
        foreign : "순매도" ,
        strong : [ "전기전자" , "제약" ] ,
        weak : [ "화학" ] ,
        base : "전날 흐름 이어감" , upside : "외국인 매수 확대" , downside : "환율 부담" ,
        basis : [ 4 , 5 , 6 ] ,
        confidence : 3
    } ,
    issues : issueRows
};

// T4 장중시황 ( writeSeconds : 지금까지 쓴 시간(초) )
export const mid = {
    date : "11.27 (금)" ,
    collectedAt : "11:50" ,
    mine : { body : "금리 반등으로 전기전자 약세, KOSPI 0.5% 하락." , writeSeconds : 900 , savedAt : "12:02" } ,
    ai : { body : "KOSPI는 전일 대비 0.48% 하락한 2,605.30pt에서 오전장 마감함. 미 금리 반등에 전기전자 약세, 외국인 순매도." , model : "llm-v1" , time : "11:55" }
};

// T5 채점 · 리뷰
export const review = {
    date : "11.27" ,
    title : "11.27 (금) 예측 채점 · 11.30 08:01" ,
    total : "91.4" ,
    rows : [
        { item : "코스피 방향" , mine : "하락" , real : "-0.64% · 하락 · ECOS 11.30 08:00" , result : "적중" , points : "30 / 30" } ,
        { item : "코스피 범위" , mine : "-1.5 ~ -0.2% (폭 1.3%p)" , real : "-0.64% · 범위 안" , result : "적중" , points : "14.1 / 15" } ,
        { item : "코스닥 방향" , mine : "하락" , real : "-1.06% · 하락" , result : "적중" , points : "10 / 10" } ,
        { item : "코스닥 범위" , mine : "-2.0 ~ -0.5% (폭 1.5%p)" , real : "-1.06% · 범위 안" , result : "적중" , points : "9 / 10" } ,
        { item : "코스피 외국인 수급" , mine : "순매도" , real : "순매도 2,150억 원 · ECOS" , result : "적중" , points : "15 / 15" } ,
        { item : "업종" , mine : "강세 전기전자, 제약 · 약세 화학" , real : "전기전자 -1.10%, 제약 +0.40%, 화학 -1.25% · 한국거래소 통계정보" , result : "2/3 적중" , points : "13.33 / 20" }
    ] ,
    evaluation : {
        note : "모델 llm-v1 · 11.30 08:41 · 100점 밖 · 예시" ,
        rows : [
            { no : 1 , title : "미 국채금리 반등, 성장주 부담" , fact : "일어남" , impact : "주원인" , reason : "금리 반등에 전기전자 1.10% 하락, 코스피 0.64% 하락." } ,
            { no : 2 , title : "제약사 기술수출 계약 공시 예고" , fact : "일어남" , impact : "일부" , reason : "제약은 0.40% 올라 코스피보다 강했지만 지수에 준 영향은 작았음." } ,
            { no : 3 , title : "화학 업황 부진, 중국 증설 부담" , fact : "일어남" , impact : "일부" , reason : "화학 1.25% 하락으로 약세 업종 중 하나였음." }
        ]
    } ,
    // 점수 추이 20거래일 ( 11.25까지 값은 예시 )
    scores : [ 52 , 58 , 61 , 49 , 66 , 70 , 63 , 58 , 72 , 68 , 55 , 60 , 64 , 71 , 66 , 58 , 66 , 64 , 90.0 , 91.4 ] ,
    scoreDates : [ "11.02" , "11.13" , "11.27" ] ,
    hits : [
        { name : "확신 1" , percent : 50 , count : "2회" } ,
        { name : "2" , percent : 50 , count : "4회" } ,
        { name : "3" , percent : 57 , count : "7회" } ,
        { name : "4" , percent : 75 , count : "4회" } ,
        { name : "5" , percent : 67 , count : "3회" }
    ] ,
    market : "11.27 시장 값 · 원/달러 +0.38% · 코스피 외국인 순매도 2,150억 원 · 전기전자 -1.10%" ,
    missed : [ "금리" ] ,
    note : "금리 반등을 보고도 전기전자를 강세로 고름" ,
    savedAt : "11.30 17:45"
};

// T6 관리
export const admin = {
    warn : { title : "자료 없음 1건" , text : "ECOS 12.01 12:00 · 11.30 값이 아직 올라오지 않아 30분 뒤 다시 확인" } ,
    runs : [
        { id : 10 , job : "ECOS 전날 값" , server : "서버1" , plan : "12.01 12:00" , end : "12:00:08" , state : "자료 없음" } ,
        { id : 9 , job : "이슈 묶기와 AI 요약" , server : "서버4" , plan : "12.01 07:15" , end : "07:16:38" , state : "성공" } ,
        { id : 8 , job : "이슈 묶기와 AI 요약" , server : "서버4" , plan : "12.01 07:05" , end : "07:09:00" , state : "실패" } ,
        { id : 7 , job : "텔레그램 수집" , server : "서버1" , plan : "12.01 07:00" , end : "07:00:47" , state : "성공" } ,
        { id : 6 , job : "AI 근거 평가" , server : "서버4" , plan : "11.30 08:40" , end : "08:41:36" , state : "성공" } ,
        { id : 5 , job : "KRX 업종 전날 값" , server : "서버1" , plan : "11.30 08:00" , end : "08:00:10" , state : "성공" } ,
        { id : 4 , job : "ECOS 전날 값" , server : "서버1" , plan : "11.30 08:00" , end : "08:00:13" , state : "성공" } ,
        { id : 3 , job : "이슈 묶기와 AI 요약" , server : "서버4" , plan : "11.30 07:05" , end : "07:06:50" , state : "성공" } ,
        { id : 2 , job : "텔레그램 수집" , server : "서버1" , plan : "11.30 07:00" , end : "07:01:03" , state : "성공" } ,
        { id : 1 , job : "AI 장중시황" , server : "서버4" , plan : "11.27 11:55" , end : "11:55:29" , state : "성공" }
    ] ,
    channelCount : 22 ,
    channels : [
        { name : "[채널 A]" , active : true } , { name : "[채널 B]" , active : true } ,
        { name : "[채널 C]" , active : true } , { name : "[채널 D]" , active : true } ,
        { name : "[채널 E]" , active : true } , { name : "[채널 F]" , active : true } ,
        { name : "[채널 G]" , active : true } , { name : "[채널 H]" , active : false } ,
        { name : "[채널 I]" , active : true } , { name : "[채널 J]" , active : false }
    ] ,
    keys : [
        { name : "ECOS 키" , state : "등록됨 · 서버1" } ,
        { name : "KRX 키 (팀 키)" , state : "등록됨 · 하루 1만 회" } ,
        { name : "LLM API 키" , state : "등록됨 · 서버1" }
    ] ,
    holidays : [
        { date : "12.25 (금)" , name : "성탄절" } ,
        { date : "12.31 (목)" , name : "연말 휴장일" } ,
        { date : "01.01 (금)" , name : "신정" }
    ]
};
