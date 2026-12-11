// 시황 터미널 화면이 서버1 에 부탁하는 일 모음
// T1 오늘의 시장 값 · 오늘 작업 , T2 이슈 조회 , T6 관리의 조회 4개 , 등록 6개는 서버1 주소가 정해졌다. 나머지는 정해지면 [경로 미정] 자리만 바꾼다
import client , { EXAMPLE } from "./client";
import * as data from "../data/marketData";

// 화면마다 받아 올 값 이름 : 주소
const paths = {
    today : "[경로 미정]" ,          // T1 · T7 내 예측 , 최근 점수 ( T3 예측 , T5 채점을 만들 때 정한다 )
    indicators : "/api/staff/market/indicators" ,   // T1 · T7 시장 값 ( ECOS 항목마다 최근 2개 , KRX 업종 값이 가장 최근에 온 하루치 )
    jobs : "/api/staff/market/runs" ,           // T1 · T7 오늘 작업 ( T6 작업 기록과 같은 주소에 ?date=2026-11-27 , 그날 회차 모두 )
    issues : "/api/staff/market/issues" ,       // T2 이슈 Top 20 ( 회차를 고르면 ?runId=6 ) , T1 이슈 요약 3개
    prediction : "[경로 미정]" ,     // T3 · T8 예측
    chat : "" ,                     // T4 AI 도우미 예시 대화 ( 대화는 저장하지 않아 서버에는 없고 , 예시 상태에서만 읽는다 )
    review : "[경로 미정]" ,         // T5 채점 · AI 피드백 ( 최근 채점한 예측 2개 )
    runs : "/api/staff/market/runs" ,           // T6 작업 기록 ( 최근 10회 )
    channels : "/api/staff/market/channels" ,   // T6 텔레그램 채널
    keys : "/api/staff/market/keys" ,           // T6 키 등록 여부
    holidays : "/api/staff/market/holidays"     // T6 앞으로 올 휴장일
};

// 1. 조회
export const read = async ( name , params ) => {
    if( EXAMPLE ){ return data[name]; }
    const response = await client.get( paths[name] , { params } );
    return response.data;
}

// 등록할 일 : 보내는 방식 , 주소 ( 표에 없는 일은 아직 [경로 미정] )
const sends = {
    "다시 실행" : { method : "post" , path : "/api/staff/market/runs" } ,              // T6 { runId }
    "채널 수집 바꾸기" : { method : "put" , path : "/api/staff/market/channels" } ,     // T6 { channelId , active }
    "채널 추가" : { method : "post" , path : "/api/staff/market/channels" } ,          // T6 { handle }
    "채널 삭제" : { method : "delete" , path : "/api/staff/market/channels" } ,        // T6 { channelId } ==>> 주소 ?channelId=3
    "휴장일 추가" : { method : "post" , path : "/api/staff/market/holidays" } ,        // T6 { tradeDate , name }
    "휴장일 삭제" : { method : "delete" , path : "/api/staff/market/holidays" }        // T6 { tradeDate } ==>> 주소 ?tradeDate=2027-01-01
};

// 2. 등록 ( 예측 임시 저장 · 제출 , AI 도우미 질문 , 다시 실행 ... )
//    T6 등록은 서버1 이 했으면 true , 못 했으면 false 를 돌려준다
export const send = async ( what , body ) => {
    if( EXAMPLE ){
        console.log( "예시 : 서버에 보내지 않음" , what , body );
        return true;
    }
    const target = sends[ what ] || { method : "post" , path : "[경로 미정]" };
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
