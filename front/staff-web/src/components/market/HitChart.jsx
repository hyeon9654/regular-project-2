// 확신도별 방향 적중률 막대 ( rows : [ { name , percent , count } ] )
export default function HitChart( props ){
    return (
        <svg viewBox="0 0 360 212" role="img" aria-label="확신도별 방향 적중률">
            <line x1="24" y1="170" x2="348" y2="170" stroke="#D1D5DB" strokeWidth="1"></line>
            { props.rows.map( ( row , index ) => {
                // 막대 하나 : 왼쪽 위치 x , 위쪽 위치 top ( 100% 가 높이 140 )
                const x = 40 + 64 * index;
                const top = 170 - 1.4 * row.percent;
                return (
                    <g key={row.name} textAnchor="middle">
                        <rect x={x} y={top} width="36" height={170 - top} fill="#0C6B5E"></rect>
                        <text x={x + 18} y={top - 7} fontSize="12" fontWeight="600" fill="#111827">{row.percent}%</text>
                        <text x={x + 18} y="188" fontSize="12" fill="#374151">{row.name}</text>
                        <text x={x + 18} y="204" fontSize="11" fill="#4B5563">{row.count}</text>
                    </g>
                );
            } ) }
        </svg>
    );
}
