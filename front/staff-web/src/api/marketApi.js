// 시황 터미널 화면이 서버1 에 부탁하는 일 모음
// 시황 API 주소는 팀이 정하기 전이라 비워 두었다. 정해지면 [경로 미정] 자리만 바꾼다
import client , { EXAMPLE } from "./client";
import * as data from "../data/marketData";

// 화면마다 받아 올 값 이름 : 주소
const paths = {
    today : "[경로 미정]" ,          // T1 · T7 오늘
    issues : "[경로 미정]" ,         // T2 이슈 Top 20
    prediction : "[경로 미정]" ,     // T3 · T8 예측
    mid : "[경로 미정]" ,            // T4 장중시황
    review : "[경로 미정]" ,         // T5 채점 · 리뷰
    admin : "[경로 미정]"            // T6 관리
};

// 1. 조회
export const read = async ( name , params ) => {
    if( EXAMPLE ){ return data[name]; }
    const response = await client.get( paths[name] , { params } );
    return response.data;
}

// 2. 등록 ( 예측 저장 · 제출 , 장중시황 저장 , 복기 저장 , 다시 실행 ... )
export const send = async ( what , body ) => {
    if( EXAMPLE ){
        console.log( "예시 : 서버에 보내지 않음" , what , body );
        return true;
    }
    const response = await client.post( "[경로 미정]" , body );
    return response.data;
}

// 3. 지금 시각 ( 예시 상태에서는 화면마다 정해 둔 시각 )
export const getClock = ( path ) => {
    if( EXAMPLE && data.clocks[path] ){ return data.clocks[path]; }
    const now = new Date( );
    return String( now.getHours( ) ).padStart( 2 , "0" ) + ":" + String( now.getMinutes( ) ).padStart( 2 , "0" );
}
