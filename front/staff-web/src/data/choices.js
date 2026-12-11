// 화면에서 고르는 값 ( 늘 같은 목록이라 API 를 연결해도 그대로 쓴다 )

// 조치 의견 ( S6 , S7 )
export const actions = [ "동결 유지" , "동결 해제" , "동결 유지 · 수사기관 통보 검토" ];

// 거래 유형 ( S11 )
export const transactionTypes = [ "전체" , "입금" , "출금" , "이체입금" , "이체출금" ];

// 지수 방향 ( T3 , T8 )
export const directions = [
    { name : "상승" , color : "#C62828" } ,
    { name : "보합" , color : "#374151" } ,
    { name : "하락" , color : "#1D4ED8" }
];

// AI 도우미가 쓰는 도구 4개 ( T4 , 서버3 시황의 AI 에이전트가 질문에 맞게 고른다 )
export const tools = [
    { name : "이슈 찾기" , what : "이슈 Top 20과 원문" } ,
    { name : "시장 값 보기" , what : "ECOS, KRX에서 받은 지수, 수급, 환율, 금리, 업종 값" } ,
    { name : "내 예측과 피드백" , what : "내가 쓴 예측과 근거, 점수, AI 피드백" } ,
    { name : "채점 규칙" , what : "방향과 범위 점수 계산 방법" }
];
