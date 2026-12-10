import { useEffect , useState } from "react";
import { useSearchParams } from "react-router-dom";
import { read , send } from "../../api/marketApi";
import { EXAMPLE , EXAMPLE_TEXT } from "../../api/client";
import useMobile from "../../hooks/useMobile";
import { getNow } from "../../utils/time";
import { getRangeText } from "../../utils/score";
import PredictionDesk from "./PredictionDesk";
import PredictionMobile from "./PredictionMobile";

// T3 예측 작성 ( 휴대폰이면 T8 ) : 값과 할 일은 여기에 두고 , 모양만 두 화면으로 나눈다
export default function Prediction( ){

    const mobile = useMobile( );
    const [ searchParams ] = useSearchParams( );
    const [ data , setData ] = useState( null );
    const [ form , setForm ] = useState( null );      // 입력하는 값 전부 ( 객체 하나 )
    const [ left , setLeft ] = useState( 0 );         // 잠금까지 남은 초
    const [ savedAt , setSavedAt ] = useState( "" );
    const [ message , setMessage ] = useState( "" );

    // 1. 처음 열릴 때 한 번 조회
    const add = Number( searchParams.get( "add" ) );   // 이슈 화면에서 넘어온 이슈 번호 ( ?add=6 , 없으면 0 )
    useEffect( ( ) => {
        const 조회 = async ( ) => {
            const response = await read( "prediction" );
            const basis = response.form.basis;
            // 이슈 화면에서 고른 이슈를 근거 맨 뒤에 더한다 ( 이미 있거나 5개면 그대로 , 이 화면 이슈 목록에 없는 번호도 더하지 않는다 )
            const known = response.issues.some( ( row ) => { return row.id === add; } );
            const newBasis = add && known && !basis.includes( add ) && basis.length < 5 ? [ ...basis , add ] : basis;
            setData( response );
            setForm( { ...response.form , basis : newBasis } );
            setLeft( response.leftSeconds );
            setSavedAt( response.savedAt );
        };
        조회( );
    } , [ add ] );

    // 2. 1초마다 남은 시간 줄이기
    useEffect( ( ) => {
        const timer = setInterval( ( ) => { setLeft( ( old ) => { return old > 0 ? old - 1 : 0; } ); } , 1000 );
        return ( ) => { clearInterval( timer ); }
    } , [ ] );

    if( data === null ){ return null; }

    // 3. 값 하나 바꾸기 ( name : 바꿀 속성명 )
    const change = ( name , value ) => { setForm( { ...form , [name] : value } ); }

    // 4. 근거 이슈 순서 바꾸기 ( index 번째를 step 만큼 옮긴다 , 위로 -1 아래로 +1 )
    const move = ( index , step ) => {
        const basis = [ ...form.basis ];
        const other = basis[index + step];
        basis[index + step] = basis[index];
        basis[index] = other;
        change( "basis" , basis );
    }

    // 5. 임시 저장
    const onSave = async ( ) => {
        await send( "예측 임시 저장" , form );
        setSavedAt( getNow( ) );
        setMessage( EXAMPLE ? EXAMPLE_TEXT : "" );
    }

    // 6. 제출 ( 빠진 것이 없는지 먼저 확인 )
    const onSubmit = async ( ) => {
        if( getRangeText( form.kospiLo , form.kospiHi , 15 ).startsWith( "범위" ) || getRangeText( form.kosdaqLo , form.kosdaqHi , 10 ).startsWith( "범위" ) ){
            setMessage( "등락률 범위를 확인하세요." );
            return;
        }
        if( form.strong.length === 0 || form.weak.length === 0 ){ setMessage( "강세와 약세 업종을 하나 이상씩 고르세요." ); return; }
        if( form.base === "" || form.upside === "" || form.downside === "" ){ setMessage( "시나리오 3개를 모두 적으세요." ); return; }
        await send( "예측 제출" , form );
        setMessage( EXAMPLE ? EXAMPLE_TEXT : "제출했습니다. 09:00 전까지 고칠 수 있습니다." );
    }

    // 7. 두 화면에 똑같이 넘길 값
    const view = {
        data , form , left , savedAt , message , change , move , onSave , onSubmit ,
        locked : left === 0 ,
        kospiText : getRangeText( form.kospiLo , form.kospiHi , 15 ) ,
        kosdaqText : getRangeText( form.kosdaqLo , form.kosdaqHi , 10 ) ,
        basis : form.basis.map( ( id ) => { return data.issues.find( ( row ) => { return row.id === id; } ); } )
    };

    return mobile ? <PredictionMobile view={view}></PredictionMobile> : <PredictionDesk view={view}></PredictionDesk>;
}
