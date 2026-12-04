// 지폐 무늬 물결 ( color : 선 색 , opacity : 진하기 )
export default function Wave( props ){

    // 줄마다 위로 휘는 선과 아래로 휘는 선을 한 쌍씩 만든다
    const lines = [];
    for( let y = 8 ; y < 153 ; y += 16 ){
        lines.push( `M0 ${y} C 50 ${y - 14}, 100 ${y + 14}, 150 ${y} S 250 ${y - 14}, 300 ${y} S 400 ${y + 14}, 450 ${y}` );
        lines.push( `M0 ${y} C 50 ${y + 14}, 100 ${y - 14}, 150 ${y} S 250 ${y + 14}, 300 ${y} S 400 ${y - 14}, 450 ${y}` );
    }

    return (
        <svg className="wave" viewBox="0 0 400 168" preserveAspectRatio="none" aria-hidden="true">
            <g fill="none" stroke={props.color} strokeOpacity={props.opacity} strokeWidth="1">
                { lines.map( ( d , index ) => { return <path key={index} d={d}></path>; } ) }
            </g>
        </svg>
    );
}
