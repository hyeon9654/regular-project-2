// 시황 화면 예시 값 ( 구글 시트 "6.DB3 시황" 예시와 같은 값 )
// 서버1 API 가 정해지면 api/client.js 의 EXAMPLE 을 false 로 바꾸고 이 파일은 쓰지 않는다

// 화면마다 보여 줄 시각 ( 예시 상태에서만 쓴다 , 실제로는 지금 시각 )
export const clocks = {
    "/market" : "08:13" ,
    "/market/issues" : "08:13" ,
    "/market/predict" : "08:14:48" ,
    "/market/ai" : "08:48" ,
    "/market/review" : "08:45"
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

// 예시 상태의 오늘 ( T1 오늘 화면의 날짜 , 오늘 작업을 받아 올 날짜 )
export const day = "2026-11-27";

// T1 · T7 시장 값 ( 서버1 GET /api/staff/market/indicators 와 같은 모양 , 화면 이름과 숫자 모양은 화면이 바꾼다 )
// ECOS 는 항목마다 최근 거래일 2개 ( 늦은 날이 앞 ) , KRX 는 가장 최근 하루치 업종 등락률 ( 높은 순서 , 예시는 24개 중 3개만 )
// 외국인 순매수는 억 원 , 국고채 3년은 연 % ( 소수 셋째 자리까지 )
export const indicators = [
    { code : "KOSPI" , tradeDate : "2026-11-26" , value : 2617.85 , source : "ECOS" } ,
    { code : "KOSPI" , tradeDate : "2026-11-25" , value : 2598.36 , source : "ECOS" } ,
    { code : "KOSDAQ" , tradeDate : "2026-11-26" , value : 743.05 , source : "ECOS" } ,
    { code : "KOSDAQ" , tradeDate : "2026-11-25" , value : 742.09 , source : "ECOS" } ,
    { code : "FRGN_NET" , tradeDate : "2026-11-26" , value : 1240 , source : "ECOS" } ,
    { code : "FRGN_NET" , tradeDate : "2026-11-25" , value : -386 , source : "ECOS" } ,
    { code : "USDKRW" , tradeDate : "2026-11-26" , value : 1381.2 , source : "ECOS" } ,
    { code : "USDKRW" , tradeDate : "2026-11-25" , value : 1384.5 , source : "ECOS" } ,
    { code : "KTB3Y" , tradeDate : "2026-11-26" , value : 2.982 , source : "ECOS" } ,
    { code : "KTB3Y" , tradeDate : "2026-11-25" , value : 3.004 , source : "ECOS" } ,
    { code : "업종:전기전자" , tradeDate : "2026-11-26" , value : 1.42 , source : "KRX" } ,
    { code : "업종:제약" , tradeDate : "2026-11-26" , value : 0.91 , source : "KRX" } ,
    { code : "업종:화학" , tradeDate : "2026-11-26" , value : -0.64 , source : "KRX" }
];

// T1 · T7 오늘 작업 ( 서버1 GET /api/staff/market/runs?date=2026-11-27 과 같은 모양 , 그날 회차 모두 , 번호 큰 것부터 )
// 이슈 묶기 3번은 T2 예시 회차와 같다
export const jobs = [
    { runId : 5 , job : "KRX" , scheduledFor : "2026-11-27T08:00:00" , status : "성공" , createdAt : "2026-11-27T08:00:10" , tradeDate : "2026-11-26" , recheck : false } ,
    { runId : 4 , job : "ECOS" , scheduledFor : "2026-11-27T08:00:00" , status : "성공" , createdAt : "2026-11-27T08:00:13" , tradeDate : "2026-11-26" , recheck : false } ,
    { runId : 3 , job : "이슈 묶기" , scheduledFor : "2026-11-27T07:05:00" , status : "성공" , createdAt : "2026-11-27T07:06:50" , tradeDate : null , recheck : false } ,
    { runId : 2 , job : "텔레그램" , scheduledFor : "2026-11-27T07:00:00" , status : "성공" , createdAt : "2026-11-27T07:01:03" , tradeDate : null , recheck : false }
];

// T1 · T7 내 예측 , 최근 점수 ( 예측 · 채점 API 를 만들기 전까지 쓰는 예시 값 )
export const today = {
    mine : {
        kospi : { direction : "하락" , range : "-1.5 ~ -0.2%" } ,
        kosdaq : { direction : "하락" , range : "-2.0 ~ -0.5%" } ,
        reason : "미 금리 반등으로 전기전자가 약하고 지수도 내릴 것으로 봄" ,
        basisCount : 3 ,
        core : "미 국채금리 반등, 성장주 부담"
    } ,
    scores : [ { date : "11.26 (목)" , value : "70.0" } , { date : "11.27 (금)" , value : "채점 전" } ]
};

// T2 이슈 Top 20 ( 서버1 GET /api/staff/market/issues 와 같은 모양 , 날짜 모양과 수집 회차 이름은 화면이 바꾼다 )
// 태그는 쉼표로 이은 글자 , 원문의 sourceKey 는 채널주소/글번호 ( 화면은 / 앞을 채널로 보여 준다 )
// 이슈 번호 4 , 5 , 6 은 예측 화면 예시의 근거 이슈 번호와 같다
export const issues = {
    runId : 3 ,
    scheduledFor : "2026-11-27T07:05:00" ,
    status : "성공" ,
    createdAt : "2026-11-27T07:06:50" ,
    channelCount : 22 ,
    messageCount : 254 ,
    rounds : [
        { runId : 3 , job : "이슈 묶기" , scheduledFor : "2026-11-27T07:05:00" , status : "성공" , createdAt : "2026-11-27T07:06:50" , tradeDate : null , recheck : false }
    ] ,
    issues : [
        {
            issueId : 4 , ranking : 1 , title : "미 국채금리 반등, 성장주 부담" , score : 90 ,
            summary : "미 10년물 금리가 4.4%를 다시 넘음. 성장주와 전기전자 업종에 부담." ,
            sectors : "전기전자,IT 서비스" , stocks : "" ,
            messages : [ { messageId : 12 , channelId : 2 , sourceKey : "[채널 B]/12" , body : "미 10년물 금리 4.4% 재돌파, 성장주 부담" , postedAt : "2026-11-27T06:12:00" } ]
        } ,
        {
            issueId : 5 , ranking : 2 , title : "제약사 기술수출 계약 공시 예고" , score : 84 ,
            summary : "제약사 한 곳이 기술수출 계약 공시를 예고함." ,
            sectors : "제약" , stocks : "[종목 C]" ,
            messages : [ { messageId : 15 , channelId : 5 , sourceKey : "[채널 E]/15" , body : "제약사 기술수출 계약 공시 예고" , postedAt : "2026-11-27T06:40:00" } ]
        } ,
        {
            issueId : 6 , ranking : 3 , title : "화학 업황 부진, 중국 증설 부담" , score : 79 ,
            summary : "중국 증설로 화학 제품 가격 약세가 이어짐." ,
            sectors : "화학" , stocks : "" ,
            messages : [ { messageId : 16 , channelId : 6 , sourceKey : "[채널 F]/16" , body : "화학 업황 부진, 중국 증설 부담 이어짐" , postedAt : "2026-11-27T06:48:00" } ]
        }
    ]
};

// T3 · T8 예측 작성 ( leftSeconds : 09:00 잠금까지 남은 초 , reason : 근거 글 , basis : 근거 이슈 번호 중요한 순서 )
export const prediction = {
    date : "11.27 (금)" ,
    savedAt : "08:14" ,
    leftSeconds : 2712 ,
    form : {
        kospiDir : "하락" , kospiLo : "-1.5" , kospiHi : "-0.2" ,
        kosdaqDir : "하락" , kosdaqLo : "-2.0" , kosdaqHi : "-0.5" ,
        reason : "미 금리 반등으로 전기전자가 약하고 지수도 내릴 것으로 봄" ,
        basis : [ 4 , 5 , 6 ]
    } ,
    issues : issueRows
};

// T4 AI 도우미 예시 대화 ( 대화는 저장하지 않아서 예시 상태에서만 처음에 보여 준다 , tools : 서버3 이 고른 도구 )
export const chat = [
    { who : "me" , text : "어제 내 예측에서 뭘 놓쳤어?" , at : "08:46" } ,
    { who : "ai" , text : "11.26 예측은 70.0점입니다. 코스피는 방향과 범위를 모두 맞혔고, 코스닥은 0.13% 올라 보합이었는데 상승으로 봐서 방향 30점을 놓쳤습니다. 핵심 근거로 고른 반도체 규제는 일어나지 않았고, 실제로는 밤사이 나스닥 강세가 지수를 끌어올렸습니다." , tools : [ "내 예측과 피드백" ] , at : "08:46" } ,
    { who : "me" , text : "오늘 예측에 참고할 이슈 알려 줘" , at : "08:48" } ,
    { who : "ai" , text : "11.27 07:00 이슈 중 점수가 높은 3개입니다. 1위 미 국채금리 반등, 성장주 부담(90점)은 전기전자 약세 쪽 근거가 됩니다. 2위 제약사 기술수출 계약 공시 예고(84점), 3위 화학 업황 부진, 중국 증설 부담(79점)도 함께 보세요. 방향과 범위는 직접 정해 주세요." , tools : [ "이슈 찾기" ] , at : "08:48" }
];

// T5 채점 · AI 피드백 ( 최근 채점한 내 예측 2개 , 늦은 날이 앞 , 시트 예시의 예측 3번 , 1번과 같은 값 )
// rows : 항목마다 내 예측 , 실제 값과 출처 , 결과 , 점수 / 배점 , evaluation : 근거 이슈마다 AI 판정 ( no 1 이 핵심 근거 )
export const review = [
    {
        date : "2026-11-27" , name : "11.27 (금)" , total : "96.8" , scoredAt : "11.30 08:01" ,
        rows : [
            { item : "코스피 방향" , mine : "하락" , real : "-0.64% · 하락 · ECOS 11.30 08:00" , result : "적중" , points : "30 / 30" } ,
            { item : "코스피 범위" , mine : "-1.5 ~ -0.2% (폭 1.3%p)" , real : "-0.64% · 범위 안" , result : "적중" , points : "18.8 / 20" } ,
            { item : "코스닥 방향" , mine : "하락" , real : "-1.06% · 하락 · ECOS 11.30 08:00" , result : "적중" , points : "30 / 30" } ,
            { item : "코스닥 범위" , mine : "-2.0 ~ -0.5% (폭 1.5%p)" , real : "-1.06% · 범위 안" , result : "적중" , points : "18 / 20" }
        ] ,
        reason : "미 금리 반등으로 전기전자가 약하고 지수도 내릴 것으로 봄" , submittedAt : "11.27 08:20" , basisCount : 3 ,
        feedback : "코스피와 코스닥의 방향과 범위를 모두 맞혔음. 핵심 근거인 미 금리 반등이 실제로 전기전자 하락의 주원인이었음. 범위 폭을 1%p 안으로 좁혔다면 범위 점수도 만점이었음." ,
        model : "llm-v1" , feedbackAt : "11.30 08:41" ,
        evaluation : [
            { no : 1 , title : "미 국채금리 반등, 성장주 부담" , fact : "일어남" , impact : "주원인" , reason : "금리 반등에 전기전자 1.10% 하락, 코스피 0.64% 하락." } ,
            { no : 2 , title : "제약사 기술수출 계약 공시 예고" , fact : "일어남" , impact : "일부" , reason : "제약은 0.40% 올라 코스피보다 강했지만 지수에 준 영향은 작았음." } ,
            { no : 3 , title : "화학 업황 부진, 중국 증설 부담" , fact : "일어남" , impact : "일부" , reason : "화학 1.25% 하락으로 약세 업종 중 하나였음." }
        ]
    } ,
    {
        date : "2026-11-26" , name : "11.26 (목)" , total : "70.0" , scoredAt : "11.27 08:01" ,
        rows : [
            { item : "코스피 방향" , mine : "상승" , real : "+0.75% · 상승 · ECOS 11.27 08:00" , result : "적중" , points : "30 / 30" } ,
            { item : "코스피 범위" , mine : "0.2 ~ 1.2% (폭 1%p)" , real : "+0.75% · 범위 안" , result : "적중" , points : "20 / 20" } ,
            { item : "코스닥 방향" , mine : "상승" , real : "+0.13% · 보합 · ECOS 11.27 08:00" , result : "빗나감" , points : "0 / 30" } ,
            { item : "코스닥 범위" , mine : "0.0 ~ 0.8% (폭 0.8%p)" , real : "+0.13% · 범위 안" , result : "적중" , points : "20 / 20" }
        ] ,
        reason : "반도체 규제 우려보다 밤사이 나스닥 강세가 더 크게 작용할 것으로 봄" , submittedAt : "11.26 08:12" , basisCount : 2 ,
        feedback : "코스피는 방향과 범위를 모두 맞혔음. 코스닥은 0.13% 올라 보합이었는데 상승으로 봄. 핵심 근거로 고른 반도체 규제는 일어나지 않았고 나스닥 강세가 지수를 끌어올렸으니, 밤사이 미국 증시 흐름을 핵심 근거로 두는 편이 나았음." ,
        model : "llm-v1" , feedbackAt : "11.27 08:41" ,
        evaluation : [
            { no : 1 , title : "미 반도체 수출 규제 추가 발표 가능성" , fact : "안 일어남" , impact : "무관" , reason : "규제 발표는 없었음. 전기전자 강세는 나스닥 강세 영향이 컸음." } ,
            { no : 2 , title : "밤사이 나스닥 강세, 대형 기술주 실적 기대" , fact : "일어남" , impact : "주원인" , reason : "나스닥 강세를 이어받아 전기전자 1.42% 상승, 코스피 0.75% 상승." }
        ]
    }
];

// T6 관리 : 서버1 API 4개가 보내는 모양 그대로 ( 화면에 보일 이름 , 서버 , 날짜 모양은 Admin.jsx 가 바꾼다 )
// 작업 기록 GET /api/staff/market/runs ( 최근 10회 , 번호 큰 것부터 )
// tradeDate : 받으려던 거래일 ( ECOS , KRX 만 ) , recheck : 서버1 이 30분 뒤 다시 확인하는지
export const runs = [
    { runId : 10 , job : "ECOS" , scheduledFor : "2026-12-01T12:00:00" , status : "자료 없음" , createdAt : "2026-12-01T12:00:08" , tradeDate : "2026-11-30" , recheck : true } ,
    { runId : 9 , job : "이슈 묶기" , scheduledFor : "2026-12-01T07:15:00" , status : "성공" , createdAt : "2026-12-01T07:16:38" , tradeDate : null , recheck : false } ,
    { runId : 8 , job : "이슈 묶기" , scheduledFor : "2026-12-01T07:05:00" , status : "실패" , createdAt : "2026-12-01T07:09:00" , tradeDate : null , recheck : false } ,
    { runId : 7 , job : "텔레그램" , scheduledFor : "2026-12-01T07:00:00" , status : "성공" , createdAt : "2026-12-01T07:00:47" , tradeDate : null , recheck : false } ,
    { runId : 6 , job : "AI 피드백" , scheduledFor : "2026-11-30T08:40:00" , status : "성공" , createdAt : "2026-11-30T08:41:36" , tradeDate : null , recheck : false } ,
    { runId : 5 , job : "KRX" , scheduledFor : "2026-11-30T08:00:00" , status : "성공" , createdAt : "2026-11-30T08:00:10" , tradeDate : "2026-11-27" , recheck : false } ,
    { runId : 4 , job : "ECOS" , scheduledFor : "2026-11-30T08:00:00" , status : "성공" , createdAt : "2026-11-30T08:00:13" , tradeDate : "2026-11-27" , recheck : false } ,
    { runId : 3 , job : "이슈 묶기" , scheduledFor : "2026-11-30T07:05:00" , status : "성공" , createdAt : "2026-11-30T07:06:50" , tradeDate : null , recheck : false } ,
    { runId : 2 , job : "텔레그램" , scheduledFor : "2026-11-30T07:00:00" , status : "성공" , createdAt : "2026-11-30T07:01:03" , tradeDate : null , recheck : false } ,
    { runId : 1 , job : "AI 피드백" , scheduledFor : "2026-11-27T08:40:00" , status : "성공" , createdAt : "2026-11-27T08:41:35" , tradeDate : null , recheck : false }
];

// 텔레그램 채널 GET /api/staff/market/channels ( 전체 , 번호 순서 )
export const channels = [
    { channelId : 1 , handle : "[채널 A]" , active : true } , { channelId : 2 , handle : "[채널 B]" , active : true } ,
    { channelId : 3 , handle : "[채널 C]" , active : true } , { channelId : 4 , handle : "[채널 D]" , active : true } ,
    { channelId : 5 , handle : "[채널 E]" , active : true } , { channelId : 6 , handle : "[채널 F]" , active : true } ,
    { channelId : 7 , handle : "[채널 G]" , active : true } , { channelId : 8 , handle : "[채널 H]" , active : false } ,
    { channelId : 9 , handle : "[채널 I]" , active : true } , { channelId : 10 , handle : "[채널 J]" , active : false } ,
    { channelId : 11 , handle : "[채널 K]" , active : true } , { channelId : 12 , handle : "[채널 L]" , active : true } ,
    { channelId : 13 , handle : "[채널 M]" , active : true } , { channelId : 14 , handle : "[채널 N]" , active : true } ,
    { channelId : 15 , handle : "[채널 O]" , active : true } , { channelId : 16 , handle : "[채널 P]" , active : true } ,
    { channelId : 17 , handle : "[채널 Q]" , active : true } , { channelId : 18 , handle : "[채널 R]" , active : true } ,
    { channelId : 19 , handle : "[채널 S]" , active : true } , { channelId : 20 , handle : "[채널 T]" , active : true } ,
    { channelId : 21 , handle : "[채널 U]" , active : true } , { channelId : 22 , handle : "[채널 V]" , active : true }
];

// 키 등록 여부 GET /api/staff/market/keys ( 키 값은 오지 않는다 )
export const keys = [
    { name : "ECOS" , registered : true } ,
    { name : "KRX" , registered : true } ,
    { name : "LLM" , registered : true }
];

// 휴장일 GET /api/staff/market/holidays ( 오늘부터 앞으로 , 날짜 순서 )
export const holidays = [
    { tradeDate : "2026-12-25" , name : "성탄절" } ,
    { tradeDate : "2026-12-31" , name : "연말 휴장일" } ,
    { tradeDate : "2027-01-01" , name : "신정" }
];
