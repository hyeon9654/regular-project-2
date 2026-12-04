// 붙어 있는 버튼 중 하나 고르기 ( items : [ { name , color } ] , value : 지금 값 , onChange : 바뀐 값 돌려주기 )
export default function Segment( props ){
    return (
        <div className={ "segment " + ( props.className || "" ) } role="radiogroup" aria-label={props.label}
            style={ { gridTemplateColumns : `repeat(${props.items.length}, minmax(0, 1fr))` } }>
            { props.items.map( ( item ) => {
                const on = item.name === props.value;
                return (
                    <button type="button" key={item.name} role="radio" aria-checked={on} disabled={props.disabled}
                        className={ on ? "on" : "" } style={ { color : item.color } }
                        onClick={ ( ) => { props.onChange( item.name ); } }>{item.name}</button>
                );
            } ) }
        </div>
    );
}
