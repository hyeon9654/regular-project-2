// 지금 시각 HH:MM
export const getNow = ( ) => {
    const now = new Date( );
    return String( now.getHours( ) ).padStart( 2 , "0" ) + ":" + String( now.getMinutes( ) ).padStart( 2 , "0" );
}

// 초를 분:초로 ( 161 → 2:41 )
export const toMinute = ( seconds ) => {
    return Math.floor( seconds / 60 ) + ":" + String( seconds % 60 ).padStart( 2 , "0" );
}
