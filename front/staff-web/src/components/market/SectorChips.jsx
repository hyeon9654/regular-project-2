import { sectors } from "../../data/choices";

// 고른 업종 보여 주기 + 업종 더하기
//   list : 고른 업종 , other : 반대쪽에서 고른 업종 ( 같은 업종을 두 번 고르지 않게 ) , onChange : 바뀐 목록 돌려주기
export default function SectorChips( props ){

    // 1. 더하기
    const add = ( e ) => {
        if( e.target.value === "" ){ return; }
        props.onChange( [ ...props.list , e.target.value ] );
    }
    // 2. 빼기 ( 누른 업종만 빼고 남긴다 )
    const remove = ( name ) => {
        props.onChange( props.list.filter( ( row ) => { return row !== name; } ) );
    }
    // 아직 고르지 않은 업종
    const rest = sectors.filter( ( row ) => { return !props.list.includes( row ) && !props.other.includes( row ); } );

    return (
        <>
            { props.list.map( ( row ) => {
                return <button type="button" key={row} className="chip" disabled={props.disabled} title="누르면 빠집니다" onClick={ ( ) => { remove( row ); } }>{row}</button>;
            } ) }
            <select className="add-chip" value="" disabled={props.disabled} aria-label={props.label} onChange={add}>
                <option value="">{props.text}</option>
                { rest.map( ( row ) => { return <option key={row} value={row}>{row}</option>; } ) }
            </select>
        </>
    );
}
