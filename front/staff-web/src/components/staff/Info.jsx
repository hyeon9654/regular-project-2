// 이름과 값을 한 줄씩 ( rows : [ [ 이름 , 값 ] , ... ] )
export function InfoList( props ){
    return (
        <dl className="kv">
            { props.rows.map( ( row ) => {
                return <div key={row[0]}><dt>{row[0]}</dt><dd>{row[1]}</dd></div>;
            } ) }
        </dl>
    );
}

// 이름과 값을 세 칸씩
export function InfoGrid( props ){
    return (
        <dl className="kv3">
            { props.rows.map( ( row ) => {
                return <div key={row[0]}><dt>{row[0]}</dt><dd>{row[1]}</dd></div>;
            } ) }
        </dl>
    );
}
