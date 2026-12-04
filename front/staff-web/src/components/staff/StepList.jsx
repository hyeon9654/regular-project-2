// 처리 단계 ( rows : [ { state : done / now / wait , name , note } ] )
export default function StepList( props ){
    return (
        <ol className="steps">
            { props.rows.map( ( row , index ) => {
                // 마지막 단계는 아래로 잇는 줄이 없다
                const last = index === props.rows.length - 1;
                return (
                    <li key={row.name}>
                        <div className="mark"><i className={row.state}></i>{ last ? null : <u></u> }</div>
                        <div className="text"><b>{row.name}</b><small className="num">{row.note}</small></div>
                    </li>
                );
            } ) }
        </ol>
    );
}
