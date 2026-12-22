// 시황 터미널 화면이 서버1 에 부탁하는 일 모음
// 시황 화면 8개의 조회 · 등록 주소가 모두 정해졌다 ( 12-11 예측 , 채점 · AI 피드백 , AI 도우미 연결 )
// as : 가져온 이름을 이 파일에서는 다른 이름으로 부른다 ( 아래 시황 EXAMPLE 과 이름이 겹치지 않게 )
import client , { EXAMPLE as STAFF_EXAMPLE , SERVER_LOGIN } from "./client";
import * as data from "../data/marketData";

// 시황 화면 예시 스위치 ( 12-20 팀원 화면의 client.js EXAMPLE 과 따로 둔다 , 시황 화면은 모두 이 값을 쓴다 )
//   true  : 서버에 요청하지 않고 data/marketData.js 의 예시 값을 쓴다
//   false : 서버1 시황 API 를 부른다
//   client.js EXAMPLE 이 false 이거나 , .env.local 에 VITE_SERVER_LOGIN=true 와 VITE_SERVER_MARKET=true 를 함께 적으면 false
//   ( 시황 API 는 직원 로그인 쿠키가 있어야 해서 로그인 스위치도 켜져 있어야 한다 , 둘 다 없으면 지금처럼 예시 화면 )
export const EXAMPLE = STAFF_EXAMPLE && !( SERVER_LOGIN && import.meta.env.VITE_SERVER_MARKET === "true" );

// 화면마다 받아 올 값 이름 : 주소
const paths = {
    predictionNow : "/api/staff/market/predictions/now" ,   // T1 · T7 내 예측 , T3 · T8 예측 작성 ( 지금 쓰는 예측 , 제출했으면 그 값 )
    predictions : "/api/staff/market/predictions" ,         // T1 · T7 최근 점수 ( 내 최근 예측 5개 , 대상일이 늦은 것부터 )
    draft : "" ,                    // T3 · T8 임시 저장 ( 브라우저에만 두어 서버에는 없고 , 예시 상태에서만 읽는다 )
    indicators : "/api/staff/market/indicators" ,   // T1 · T7 시장 값 ( ECOS 항목마다 최근 2개 , KRX 업종 값이 가장 최근에 온 하루치 )
    jobs : "/api/staff/market/runs" ,           // T1 · T7 오늘 작업 ( T6 작업 기록과 같은 주소에 ?date=2026-11-27 , 그날 회차 모두 )
    issues : "/api/staff/market/issues" ,       // T2 이슈 Top 20 ( 회차를 고르면 ?runId=6 ) , T1 이슈 요약 3개
    chat : "" ,                     // T4 AI 도우미 예시 대화 ( 대화는 저장하지 않아 서버에는 없고 , 예시 상태에서만 읽는다 )
    review : "/api/staff/market/predictions" ,              // T5 채점 · AI 피드백 ( T1 과 같은 주소 , 화면이 채점한 예측 2개를 고른다 )
    runs : "/api/staff/market/runs" ,           // T6 작업 기록 ( 최근 10회 )
    channels : "/api/staff/market/channels" ,   // T6 텔레그램 채널
    keys : "/api/staff/market/keys" ,           // T6 키 등록 여부
    holidays : "/api/staff/market/holidays" ,   // T6 앞으로 올 휴장일
    me : "/api/staff/market/me"                 // 12-22 나의 시황 초대 여부 ( 초대됐으면 { userId , role } , 아니면 403 ) , 업무 화면 시황 터미널 버튼
};

// 1. 조회
export const read = async ( name , params ) => {
    if( EXAMPLE ){ return data[name]; }
    const response = await client.get( paths[name] , { params } );
    return response.data;
}

// 등록할 일 : 보내는 방식 , 주소
const sends = {
    "예측 제출" : { method : "post" , path : "/api/staff/market/predictions" } ,      // T3 · T8 { targetDate , kospiDir , kospiLo , ... , reason , issueIds }
    "AI 도우미 질문" : { method : "post" , path : "/api/staff/market/assistant" } ,   // T4 { messages : [ { who , text } ] } ==>> { text , tools }
    "다시 실행" : { method : "post" , path : "/api/staff/market/runs" } ,              // T6 { runId }
    "채널 수집 바꾸기" : { method : "put" , path : "/api/staff/market/channels" } ,     // T6 { channelId , active }
    "채널 추가" : { method : "post" , path : "/api/staff/market/channels" } ,          // T6 { handle }
    "채널 삭제" : { method : "delete" , path : "/api/staff/market/channels" } ,        // T6 { channelId } ==>> 주소 ?channelId=3
    "휴장일 추가" : { method : "post" , path : "/api/staff/market/holidays" } ,        // T6 { tradeDate , name }
    "휴장일 삭제" : { method : "delete" , path : "/api/staff/market/holidays" }        // T6 { tradeDate } ==>> 주소 ?tradeDate=2027-01-01
};

// 2. 등록 ( 예측 제출 , AI 도우미 질문 , 다시 실행 ... )
//    T6 등록은 서버1 이 했으면 true , 못 했으면 false 를 돌려준다
export const send = async ( what , body ) => {
    if( EXAMPLE ){
        console.log( "예시 : 서버에 보내지 않음" , what , body );
        return true;
    }
    const target = sends[ what ];
    // 고치는 일은 put , 지우는 일은 delete ( 값을 주소 ? 뒤에 붙인다 ) , 새로 만드는 일은 post
    if( target.method === "put" ){
        const response = await client.put( target.path , body );
        return response.data;
    }
    if( target.method === "delete" ){
        const response = await client.delete( target.path , { params : body } );
        return response.data;
    }
    const response = await client.post( target.path , body );
    return response.data;
}

// 3. 지금 시각 ( 예시 상태에서는 화면마다 정해 둔 시각 )
export const getClock = ( path ) => {
    if( EXAMPLE && data.clocks[path] ){ return data.clocks[path]; }
    const now = new Date( );
    return String( now.getHours( ) ).padStart( 2 , "0" ) + ":" + String( now.getMinutes( ) ).padStart( 2 , "0" );
}

// 4. 오늘 날짜 "2026-12-11" ( 예시 상태에서는 예시 값의 날짜 )
export const getDay = ( ) => {
    if( EXAMPLE ){ return data.day; }
    const now = new Date( );
    return now.getFullYear( ) + "-" + String( now.getMonth( ) + 1 ).padStart( 2 , "0" ) + "-" + String( now.getDate( ) ).padStart( 2 , "0" );
}
