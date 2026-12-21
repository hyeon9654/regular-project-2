// 지금 시각 HH:MM
export const getNow = ( ) => {
    const now = new Date( );
    return String( now.getHours( ) ).padStart( 2 , "0" ) + ":" + String( now.getMinutes( ) ).padStart( 2 , "0" );
}

// 초를 분:초로 ( 161 → 2:41 )
export const toMinute = ( seconds ) => {
    return Math.floor( seconds / 60 ) + ":" + String( seconds % 60 ).padStart( 2 , "0" );
}

// 요일 ( Date 의 getDay( ) 가 0 일요일 ~ 6 토요일 )
const weekdays = [ "일" , "월" , "화" , "수" , "목" , "금" , "토" ];

// 날짜 "2026-11-27" ==>> "11.27 (금)"
export const toDayName = ( day ) => {
    const date = new Date( Number( day.substring( 0 , 4 ) ) , Number( day.substring( 5 , 7 ) ) - 1 , Number( day.substring( 8 , 10 ) ) );
    return day.substring( 5 , 7 ) + "." + day.substring( 8 , 10 ) + " (" + weekdays[ date.getDay( ) ] + ")";
}

// 날짜시간 "2026-11-30T08:01:00" ==>> "11.30 08:01" ( 비어 있으면 빈 글자 )
export const toStamp = ( dateTime ) => {
    if( !dateTime ){ return ""; }
    return dateTime.substring( 5 , 7 ) + "." + dateTime.substring( 8 , 10 ) + " " + dateTime.substring( 11 , 16 );
}

// 날짜시간 "2026-09-01T09:00:00" ==>> "2026.09.01 09:00" ( 해까지 보일 때 , 비어 있으면 빈 글자 )
export const toFullStamp = ( dateTime ) => {
    if( !dateTime ){ return ""; }
    return dateTime.substring( 0 , 4 ) + "." + toStamp( dateTime );
}

// 남은 초 ==>> 글자 ( 1시간 안이면 45:12 , 하루 안이면 3시간 12분 , 그보다 길면 2일 )
export const toLeft = ( seconds ) => {
    if( seconds < 3600 ){ return toMinute( seconds ); }
    if( seconds < 86400 ){ return Math.floor( seconds / 3600 ) + "시간 " + Math.floor( seconds % 3600 / 60 ) + "분"; }
    return Math.floor( seconds / 86400 ) + "일";
}

// 이슈 묶기 회차 시각 "2026-12-22T08:05:00" ==>> 텔레그램 수집 시각 "08:00" ( 12-22 묶기는 수집 5분 뒤 , 분 끝자리가 5 일 때만 5분을 뺀다 )
export const toCollect = ( dateTime ) => {
    const hour = Number( dateTime.substring( 11 , 13 ) );
    const minute = Number( dateTime.substring( 14 , 16 ) );
    if( minute % 10 !== 5 ){ return dateTime.substring( 11 , 16 ); }
    const total = hour * 60 + minute - 5;
    return String( Math.floor( total / 60 ) ).padStart( 2 , "0" ) + ":" + String( total % 60 ).padStart( 2 , "0" );
}

// 이슈 순위 변화 ( 12-22 앞 회차 순위 previousRanking 과 견준다 , 앞 회차가 없으면 null )
// 앞 회차에 없던 이슈 ==>> 새 이슈 , 앞 회차 3위가 1위 ==>> 2 오름 , 1위가 3위 ==>> 2 내림 , 그대로 ==>> -
export const toMove = ( row , hasPrevious ) => {
    if( !hasPrevious ){ return null; }
    if( row.previousRanking === null || row.previousRanking === undefined ){ return { text : "새 이슈" , color : "up" }; }
    const gap = row.previousRanking - row.ranking;
    if( gap > 0 ){ return { text : gap + " 오름" , color : "up" }; }
    if( gap < 0 ){ return { text : ( -gap ) + " 내림" , color : "down" }; }
    return { text : "-" , color : "flat" };
}
