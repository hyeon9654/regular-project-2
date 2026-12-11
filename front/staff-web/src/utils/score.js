// 소수 둘째 자리까지만 ( 1.2999999 → 1.3 )
const round2 = ( value ) => { return Math.round( value * 100 ) / 100; }

// 범위를 맞혔을 때 점수 : 폭 1%p 까지 만점 , 넓을수록 깎여 6%p 면 0점
export const getRangePoint = ( low , high , max ) => {
    const width = Number( high ) - Number( low );
    if( width <= 1 ){ return max; }
    if( width >= 6 ){ return 0; }
    return max * ( 6 - width ) / 5;
}

// 범위 옆에 보여 줄 글 ( max : 범위 배점 , 코스피 20 , 코스닥 20 )
export const getRangeText = ( low , high , max ) => {
    // 숫자가 아니거나 아래쪽이 더 크면
    if( low === "" || high === "" || isNaN( low ) || isNaN( high ) || Number( low ) > Number( high ) ){
        return "범위를 확인하세요";
    }
    const width = round2( Number( high ) - Number( low ) );
    return `폭 ${width}%p · 맞히면 ${round2( getRangePoint( low , high , max ) )}점`;
}

// 범위 끝 숫자 ( 0 ==>> "0.0" , -2 ==>> "-2.0" , -1.5 ==>> "-1.5" , 0.25 ==>> "0.25" )
export const toEdge = ( number ) => {
    const value = Number( number );
    return value % 1 === 0 ? value.toFixed( 1 ) : String( value );
}
