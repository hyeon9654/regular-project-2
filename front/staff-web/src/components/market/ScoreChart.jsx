// 점수 추이 꺾은선 ( scores : 점수 배열 , dates : 아래에 적을 날짜 3개 )
export default function ScoreChart( props ){
    const { scores , dates } = props;

    // 1. 그림 안 위치 : x 는 40 ~ 580 을 똑같이 나누고 , y 는 100점이 20 , 0점이 180
    const getX = ( index ) => { return 40 + 540 * index / ( scores.length - 1 ); }
    const getY = ( score ) => { return 180 - 1.6 * score; }

    // 2. 선 ( M 은 시작점 , L 은 다음 점까지 선 )
    const path = "M" + scores.map( ( score , index ) => { return getX( index ).toFixed( 1 ) + " " + getY( score ).toFixed( 1 ); } ).join( " L" );

    // 3. 평균
    let sum = 0;
    scores.forEach( ( score ) => { sum += score; } );
    const average = sum / scores.length;
    const averageY = getY( average );

    // 4. 마지막 점수
    const last = scores[ scores.length - 1 ];

    return (
        <svg viewBox="0 0 600 210" role="img" aria-label={ `최근 ${scores.length}거래일 점수 추이. 마지막 ${last}점` }>
            <g stroke="#E5E7EB" strokeWidth="1">
                <line x1="40" y1="20" x2="580" y2="20"></line>
                <line x1="40" y1="100" x2="580" y2="100"></line>
                <line x1="40" y1="180" x2="580" y2="180"></line>
            </g>
            <g fontSize="11" fill="#4B5563">
                <text x="32" y="24" textAnchor="end">100</text>
                <text x="32" y="104" textAnchor="end">50</text>
                <text x="32" y="184" textAnchor="end">0</text>
                <text x="40" y="202" textAnchor="start">{dates[0]}</text>
                <text x="310" y="202" textAnchor="middle">{dates[1]}</text>
                <text x="580" y="202" textAnchor="end">{dates[2]}</text>
            </g>
            <line x1="40" y1={averageY} x2="580" y2={averageY} stroke="#6B7280" strokeWidth="1" strokeDasharray="4 4"></line>
            <text x="44" y={averageY - 8} fontSize="11" fill="#4B5563">평균 {Math.round( average )}</text>
            <path d={path} fill="none" stroke="#0C6B5E" strokeWidth="2" strokeLinejoin="round" strokeLinecap="round"></path>
            <rect x="575.5" y={getY( last ) - 4.5} width="9" height="9" fill="#0C6B5E" stroke="#FFFFFF" strokeWidth="2"></rect>
            <text x="566" y={getY( last ) - 6} fontSize="12" fontWeight="700" fill="#111827" textAnchor="end">{last.toFixed( 1 )}</text>
        </svg>
    );
}
