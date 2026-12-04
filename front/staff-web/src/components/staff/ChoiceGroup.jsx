// 하나만 고르는 네모 버튼 ( items : 고를 값 , value : 지금 값 , onChange : 바뀐 값을 돌려주는 함수 )
export default function ChoiceGroup( props ){
    return (
        <div className="choices" role="radiogroup" aria-label={props.label}>
            { props.items.map( ( item ) => {
                const on = item === props.value;
                return (
                    <button type="button" key={item} role="radio" aria-checked={on}
                        className={ on ? "choice on" : "choice" }
                        onClick={ ( ) => { props.onChange( item ); } }><i></i>{item}</button>
                );
            } ) }
        </div>
    );
}
