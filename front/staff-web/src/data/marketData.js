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

// 근거 이슈 평가까지 끝난 예측 ( T1 최근 점수 , T5 채점 · AI 피드백 , 시트 예시의 예측 1번 : 11.26 , 70.0 점 )
const scored26 = {
    predictionId : 1 , targetDate : "2026-11-26" , lockAt : "2026-11-26T09:00:00" ,
    kospiDir : "상승" , kospiLo : 0.2 , kospiHi : 1.2 , kosdaqDir : "상승" , kosdaqLo : 0.0 , kosdaqHi : 0.8 ,
    reason : "반도체 규제 우려보다 밤사이 나스닥 강세가 더 크게 작용할 것으로 봄" ,
    basis : [
        { position : 1 , issueId : 1 , ranking : 2 , title : "미 반도체 수출 규제 추가 발표 가능성" , summary : "" , fact : "후속 글 없음" , impact : "확인 못 함" , reason : "후속 글 없음. 전기전자 +1.42% ( 코스피 대비 +0.67%p ) [4]" } ,
        { position : 2 , issueId : 2 , ranking : 1 , title : "밤사이 나스닥 강세, 대형 기술주 실적 기대" , summary : "" , fact : "후속 글 있음" , impact : "원인 언급" , reason : "장 마감 글에서 나스닥 강세가 전기전자 상승의 이유로 언급됨 [6]" }
    ] ,
    submittedAt : "2026-11-26T08:12:00" ,
    totalScore : 70.0 , scoredAt : "2026-11-27T08:01:00" ,
    scores : [
        { item : "코스피 방향" , result : "적중" , points : 30 } ,
        { item : "코스피 범위" , result : "적중" , points : 20 } ,
        { item : "코스닥 방향" , result : "빗나감" , points : 0 } ,
        { item : "코스닥 범위" , result : "적중" , points : 20 }
    ] ,
    kospiChange : 0.75 , kosdaqChange : 0.13 , ecosAt : "2026-11-27T08:00:00" ,
    feedback : "코스피는 +0.75% 올라 방향과 범위를 모두 맞혔음. [1,3] 코스닥은 +0.13%로 보합이었는데 상승으로 봐서 방향 점수를 놓쳤음. [2,3] 근거 2인 나스닥 강세는 장 마감 글에서 전기전자 상승의 이유로 언급됨. [5,6]" ,
    model : "llm-v1" , feedbackAt : "2026-11-27T08:41:00" ,
    // 12-15 출처 ( 글 속 번호 순서 ) 와 검사 기록
    footnotes : [
        { no : 1 , issueId : null , kind : "지수" , code : "KOSPI" , value : 0.75 , confirmed : false } ,
        { no : 2 , issueId : null , kind : "지수" , code : "KOSDAQ" , value : 0.13 , confirmed : false } ,
        { no : 3 , issueId : null , kind : "채점" , code : "총점" , value : 70.0 , confirmed : false } ,
        { no : 4 , issueId : 1 , kind : "업종" , code : "업종:전기전자" , value : 1.42 , confirmed : false } ,
        { no : 5 , issueId : 2 , kind : "업종" , code : "업종:전기전자" , value : 1.42 , confirmed : false } ,
        { no : 6 , issueId : 2 , kind : "후속글" , messageId : 21 , similarity : 0.774 , confirmed : true ,
          sourceKey : "[채널 A]/20433" , postedAt : "2026-11-26T15:35:00" , body : "나스닥 강세 이어받아 전기전자 1.4% 상승 마감" }
    ] ,
    quality : { sentences : 4 , dropped : 1 , retries : 1 , badSources : 0 , badNumbers : 1 }
};

// 11.27 예측 ( 시트 예시의 예측 3번 , 근거 이슈 4 , 5 , 6 은 이슈 예시와 같은 번호 )
const made27 = {
    predictionId : 3 , targetDate : "2026-11-27" , lockAt : "2026-11-27T09:00:00" ,
    kospiDir : "하락" , kospiLo : -1.5 , kospiHi : -0.2 , kosdaqDir : "하락" , kosdaqLo : -2.0 , kosdaqHi : -0.5 ,
    reason : "미 금리 반등으로 전기전자가 약하고 지수도 내릴 것으로 봄" ,
    basis : [
        { position : 1 , issueId : 4 , ranking : 1 , title : "미 국채금리 반등, 성장주 부담" , summary : "미 10년물 금리가 4.4%를 다시 넘음. 성장주와 전기전자 업종에 부담." } ,
        { position : 2 , issueId : 5 , ranking : 2 , title : "제약사 기술수출 계약 공시 예고" , summary : "제약사 한 곳이 기술수출 계약 공시를 예고함." } ,
        { position : 3 , issueId : 6 , ranking : 3 , title : "화학 업황 부진, 중국 증설 부담" , summary : "중국 증설로 화학 제품 가격 약세가 이어짐." }
    ] ,
    submittedAt : "2026-11-27T08:10:00" ,
    totalScore : null , scoredAt : null , scores : [ ] , kospiChange : null , kosdaqChange : null , ecosAt : null ,
    feedback : null , model : null , feedbackAt : null
};

// T1 · T7 내 예측 ( 서버1 GET /api/staff/market/predictions/now 와 같은 모양 : 지금 쓰는 예측 , 11.27 08:13 )
// T3 · T8 도 같은 값을 받는다 ( 제출한 값 , 대상일 , 잠기는 시각 )
export const predictionNow = made27;

// T3 · T8 브라우저 임시 저장 ( 예시 : 08:14 에 저장한 값 , 실제로는 localStorage 에 둔다 )
export const draft = {
    targetDate : "2026-11-27" ,
    savedAt : "08:14" ,
    form : {
        kospiDir : "하락" , kospiLo : "-1.5" , kospiHi : "-0.2" ,
        kosdaqDir : "하락" , kosdaqLo : "-2.0" , kosdaqHi : "-0.5" ,
        reason : "미 금리 반등으로 전기전자가 약하고 지수도 내릴 것으로 봄" ,
        basis : [ 4 , 5 , 6 ]
    }
};

// T1 · T7 최근 점수 ( 서버1 GET /api/staff/market/predictions 와 같은 모양 : 최근 예측 5개 , 대상일이 늦은 것부터 , 11.27 아침이라 11.27 은 채점 전 )
export const predictions = [ made27 , scored26 ];

// T2 이슈 Top 20 ( 서버1 GET /api/staff/market/issues 와 같은 모양 , 날짜 모양과 수집 회차 이름은 화면이 바꾼다 )
// 태그는 쉼표로 이은 글자 , 원문의 sourceKey 는 채널주소/글번호 ( 화면은 / 앞을 채널로 보여 준다 )
// 이슈 번호 4 , 5 , 6 은 예측 예시 ( made27 ) 의 근거 이슈 번호와 같다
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

// T4 AI 도우미 예시 대화 ( 대화는 저장하지 않아서 예시 상태에서만 처음에 보여 준다 , tools : 서버3 이 고른 도구 )
export const chat = [
    { who : "me" , text : "어제 내 예측에서 뭘 놓쳤어?" , at : "08:46" } ,
    { who : "ai" , text : "11.26 예측은 70.0점입니다. 코스피는 방향과 범위를 모두 맞혔고, 코스닥은 0.13% 올라 보합이었는데 상승으로 봐서 방향 30점을 놓쳤습니다. 핵심 근거로 고른 반도체 규제는 일어나지 않았고, 실제로는 밤사이 나스닥 강세가 지수를 끌어올렸습니다." , tools : [ "내 예측과 피드백" ] , at : "08:46" } ,
    { who : "me" , text : "오늘 예측에 참고할 이슈 알려 줘" , at : "08:48" } ,
    { who : "ai" , text : "11.27 07:00 이슈 중 점수가 높은 3개입니다. 1위 미 국채금리 반등, 성장주 부담(90점)은 전기전자 약세 쪽 근거가 됩니다. 2위 제약사 기술수출 계약 공시 예고(84점), 3위 화학 업황 부진, 중국 증설 부담(79점)도 함께 보세요. 방향과 범위는 직접 정해 주세요." , tools : [ "이슈 찾기" ] , at : "08:48" }
];

// T5 채점 · AI 피드백 ( 서버1 GET /api/staff/market/predictions 와 같은 모양 , 11.30 아침이라 11.27 도 채점 · 피드백이 끝남 )
// 화면은 채점한 예측 2개를 고른다 ( 시트 예시의 예측 3번 96.8 점 , 1번 70.0 점 )
export const review = [
    {
        ...made27 ,
        basis : [
            { ...made27.basis[0] , fact : "후속 글 있음" , impact : "원인 언급" , reason : "장 마감 글에서 미 금리 반등이 전기전자 약세의 이유로 언급됨 [5]" } ,
            { ...made27.basis[1] , fact : "후속 글 없음" , impact : "확인 못 함" , reason : "후속 글 없음. 제약 +0.40% ( 코스피 대비 +1.04%p ) [7]" } ,
            { ...made27.basis[2] , fact : "후속 글 없음" , impact : "확인 못 함" , reason : "후속 글 없음. 화학 -1.25% ( 코스피 대비 -0.61%p ) [8]" }
        ] ,
        submittedAt : "2026-11-27T08:20:00" ,
        totalScore : 96.8 , scoredAt : "2026-11-30T08:01:00" ,
        scores : [
            { item : "코스피 방향" , result : "적중" , points : 30 } ,
            { item : "코스피 범위" , result : "적중" , points : 18.8 } ,
            { item : "코스닥 방향" , result : "적중" , points : 30 } ,
            { item : "코스닥 범위" , result : "적중" , points : 18 }
        ] ,
        kospiChange : -0.64 , kosdaqChange : -1.06 , ecosAt : "2026-11-30T08:00:00" ,
        feedback : "코스피 -0.64%, 코스닥 -1.06%로 방향과 범위를 모두 맞혔음. [1,2,3] 핵심 근거 업종인 전기전자는 -1.10%로 코스피보다 더 내렸고, 장 마감 글에서도 금리 반등이 이유로 언급됨. [4,5] 범위 점수가 18.8점과 18점이라 폭을 더 좁혔다면 만점이었음. [3]" ,
        model : "llm-v1" , feedbackAt : "2026-11-30T08:41:00" ,
        // 12-15 출처 ( 글 속 번호 순서 , 6번은 AI 가 같은 일이 아니라고 본 후보 ) 와 검사 기록
        footnotes : [
            { no : 1 , issueId : null , kind : "지수" , code : "KOSPI" , value : -0.64 , confirmed : false } ,
            { no : 2 , issueId : null , kind : "지수" , code : "KOSDAQ" , value : -1.06 , confirmed : false } ,
            { no : 3 , issueId : null , kind : "채점" , code : "총점" , value : 96.8 , confirmed : false } ,
            { no : 4 , issueId : 4 , kind : "업종" , code : "업종:전기전자" , value : -1.10 , confirmed : false } ,
            { no : 5 , issueId : 4 , kind : "후속글" , messageId : 21 , similarity : 0.812 , confirmed : true ,
              sourceKey : "[채널 B]/8851" , postedAt : "2026-11-27T15:42:00" , body : "미 금리 반등 부담에 전기전자 약세로 마감, 코스피 0.6% 하락" } ,
            { no : 6 , issueId : 4 , kind : "후속글" , messageId : 22 , similarity : 0.701 , confirmed : false ,
              sourceKey : "[채널 D]/3360" , postedAt : "2026-11-27T16:10:00" , body : "외국인 반도체 순매도 이어짐" } ,
            { no : 7 , issueId : 5 , kind : "업종" , code : "업종:제약" , value : 0.40 , confirmed : false } ,
            { no : 8 , issueId : 6 , kind : "업종" , code : "업종:화학" , value : -1.25 , confirmed : false }
        ] ,
        quality : { sentences : 3 , dropped : 0 , retries : 0 , badSources : 0 , badNumbers : 0 }
    } ,
    scored26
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

// 12-22 나의 시황 초대 여부 ( 예시 상태에서는 관리자로 초대된 직원 )
export const me = { userId : 1 , role : "관리자" };
