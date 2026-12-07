// 확신도 1 ~ 5
export default function Confidence( props ){
    return (
        <div className="confidence">
            <span>확신도</span>
            <div role="radiogroup" aria-label="확신도">
                { [ 1 , 2 , 3 , 4 , 5 ].map( ( row ) => {
                    const on = row === props.value;
                    return (
                        <button type="button" key={row} role="radio" aria-checked={on} disabled={props.disabled}
                            className={ on ? "on" : "" } onClick={ ( ) => { props.onChange( row ); } }>{row}</button>
                    );
                } ) }
            </div>
        </div>
    );
}
