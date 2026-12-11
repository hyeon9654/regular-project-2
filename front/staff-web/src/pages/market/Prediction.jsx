import { useEffect , useState } from "react";
import { useSearchParams } from "react-router-dom";
import { read , send , getClock , getDay } from "../../api/marketApi";
import { EXAMPLE , EXAMPLE_TEXT } from "../../api/client";
import useMobile from "../../hooks/useMobile";
import { getNow , toDayName } from "../../utils/time";
import { getRangeText } from "../../utils/score";
import PredictionDesk from "./PredictionDesk";
import PredictionMobile from "./PredictionMobile";

// 임시 저장을 둘 브라우저 저장소 이름 ( 대상일 , 저장 시각 , 입력 값을 함께 둔다 )
const DRAFT = "market-prediction-draft";

// 빈 입력 칸
const empty = { kospiDir : "보합" , kospiLo : "" , kospiHi : "" , kosdaqDir : "보합" , kosdaqLo : "" , kosdaqHi : "" , reason : "" , basis : [ ] };

// 1. 임시 저장 읽기 ( 그 대상일 것만 , 없으면 null )
//    localStorage : 브라우저에 글자를 남겨 두는 곳 ( 새로고침 · 창을 닫아도 남고 , 서버에는 보내지 않는다 )
//    JSON.parse : 글자 ==>> 객체 , JSON.stringify : 객체 ==>> 글자
const loadDraft = async ( targetDate ) => {
    const saved = EXAMPLE ? await read( "draft" ) : JSON.parse( localStorage.getItem( DRAFT ) || "null" );
    if( saved === null || saved.targetDate !== targetDate ){ return null; }
    return saved;
}

// 2. 제출한 예측 ==>> 입력 칸 ( 숫자는 입력 칸이라 글자로 )
const toForm = ( prediction ) => {
    return {
        kospiDir : prediction.kospiDir , kospiLo : String( prediction.kospiLo ) , kospiHi : String( prediction.kospiHi ) ,
        kosdaqDir : prediction.kosdaqDir , kosdaqLo : String( prediction.kosdaqLo ) , kosdaqHi : String( prediction.kosdaqHi ) ,
        reason : prediction.reason ,
        basis : prediction.basis.map( ( row ) => { return row.issueId; } )
    };
}

// 3. 잠금까지 남은 초 ( 예시 상태에서는 예시 날짜와 시각 기준 )
const getLeft = ( lockAt ) => {
    const now = EXAMPLE ? new Date( getDay( ) + "T" + getClock( "/market/predict" ) ) : new Date( );
    return Math.max( 0 , Math.floor( ( new Date( lockAt ) - now ) / 1000 ) );
}

// T3 예측 작성 ( 휴대폰이면 T8 ) : 값과 할 일은 여기에 두고 , 모양만 두 화면으로 나눈다
export default function Prediction( ){

    const mobile = useMobile( );
    const [ searchParams ] = useSearchParams( );
    const [ data , setData ] = useState( null );
    const [ form , setForm ] = useState( null );      // 입력하는 값 전부 ( 객체 하나 )
    const [ left , setLeft ] = useState( 0 );         // 잠금까지 남은 초
    const [ savedAt , setSavedAt ] = useState( "" );
    const [ message , setMessage ] = useState( "" );

    // 1. 처음 열릴 때 한 번 조회 ( 지금 쓰는 예측 , 고를 수 있는 이슈 )
    const add = Number( searchParams.get( "add" ) );   // 이슈 화면에서 넘어온 이슈 번호 ( ?add=6 , 없으면 0 )
    useEffect( ( ) => {
        const 조회 = async ( ) => {
            try{
                const now = await read( "predictionNow" );
                const latest = await read( "issues" );

                // 1-1. 고를 수 있는 이슈 : 가장 최근 회차 Top 20 + 이미 고른 근거 이슈 ( 앞 회차 이슈일 수 있다 )
                const issues = latest.issues.map( ( row ) => { return { id : row.issueId , no : row.ranking , title : row.title }; } );
                for( const row of now.basis ){
                    if( !issues.some( ( issue ) => { return issue.id === row.issueId; } ) ){
                        issues.push( { id : row.issueId , no : row.ranking , title : row.title } );
                    }
                }

                // 1-2. 쓰던 값 : 임시 저장 ==>> 제출한 값 ==>> 빈 칸
                const saved = await loadDraft( now.targetDate );
                let values = empty;
                if( saved !== null ){ values = saved.form; }
                else if( now.predictionId ){ values = toForm( now ); }

                // 1-3. 이슈 화면에서 고른 이슈를 근거 맨 뒤에 더한다 ( 이미 있거나 5개면 그대로 , 고를 수 있는 이슈가 아니면 더하지 않는다 )
                const basis = values.basis;
                const known = issues.some( ( row ) => { return row.id === add; } );
                const newBasis = add && known && !basis.includes( add ) && basis.length < 5 ? [ ...basis , add ] : basis;

                setData( { date : toDayName( now.targetDate ) , targetDate : now.targetDate , submittedAt : now.submittedAt , issues } );
                setForm( { ...values , basis : newBasis } );
                setLeft( getLeft( now.lockAt ) );
                setSavedAt( saved !== null ? saved.savedAt : "" );
            }catch( e ){
                // 403 : 시황에 초대되지 않은 직원
                console.log( "예측 조회 실패" , e.message );
                setData( { error : e.response && e.response.status === 403 ? "시황 터미널에 초대된 직원만 예측을 쓸 수 있습니다." : "예측을 불러오지 못했습니다." } );
            }
        };
        조회( );
    } , [ add ] );

    // 2. 1초마다 남은 시간 줄이기
    useEffect( ( ) => {
        const timer = setInterval( ( ) => { setLeft( ( old ) => { return old > 0 ? old - 1 : 0; } ); } , 1000 );
        return ( ) => { clearInterval( timer ); }
    } , [ ] );

    if( data === null ){ return null; }
    if( data.error ){ return <main className="market-main"><h1>예측</h1><p className="sub">{data.error}</p></main>; }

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

    // 5. 임시 저장 ( 브라우저에만 , 서버에는 제출한 예측만 둔다 )
    const onSave = ( ) => {
        const time = getNow( );
        if( EXAMPLE ){
            setMessage( EXAMPLE_TEXT );
        }else{
            localStorage.setItem( DRAFT , JSON.stringify( { targetDate : data.targetDate , savedAt : time , form } ) );
            setMessage( "이 브라우저에 임시 저장했습니다. 제출해야 채점합니다." );
        }
        setSavedAt( time );
    }

    // 6. 제출 ( 빠진 것이 없는지 먼저 확인 , 범위는 숫자로 바꿔 보낸다 )
    const onSubmit = async ( ) => {
        if( getRangeText( form.kospiLo , form.kospiHi , 20 ).startsWith( "범위" ) || getRangeText( form.kosdaqLo , form.kosdaqHi , 20 ).startsWith( "범위" ) ){
            setMessage( "등락률 범위를 확인하세요." );
            return;
        }
        if( form.reason.trim( ) === "" ){ setMessage( "근거 글을 적어 주세요." ); return; }
        if( form.basis.length === 0 ){ setMessage( "근거 이슈를 하나 이상 고르세요." ); return; }
        const body = {
            targetDate : data.targetDate ,
            kospiDir : form.kospiDir , kospiLo : Number( form.kospiLo ) , kospiHi : Number( form.kospiHi ) ,
            kosdaqDir : form.kosdaqDir , kosdaqLo : Number( form.kosdaqLo ) , kosdaqHi : Number( form.kosdaqHi ) ,
            reason : form.reason ,
            issueIds : form.basis
        };
        try{
            const ok = await send( "예측 제출" , body );
            if( EXAMPLE ){ setMessage( EXAMPLE_TEXT ); return; }
            if( ok ){
                // 제출했으면 임시 저장은 지운다 ( 다음에 열면 제출한 값을 보여 준다 )
                localStorage.removeItem( DRAFT );
                setMessage( "제출했습니다. 09:00 전까지 다시 제출해서 고칠 수 있습니다." );
            }else{
                setMessage( "제출하지 못했습니다. 09:00이 지났거나, 범위가 -30 ~ 30%를 넘었거나, 근거 이슈가 1~5개가 아닙니다." );
            }
        }catch( e ){
            console.log( "예측 제출 실패" , e.message );
            setMessage( "제출하지 못했습니다. 잠시 뒤 다시 해 주세요." );
        }
    }

    // 7. 두 화면에 똑같이 넘길 값
    const view = {
        data , form , left , savedAt , message , change , move , onSave , onSubmit ,
        locked : left === 0 ,
        kospiText : getRangeText( form.kospiLo , form.kospiHi , 20 ) ,
        kosdaqText : getRangeText( form.kosdaqLo , form.kosdaqHi , 20 ) ,
        // 근거 이슈 번호 ==>> 이슈 ( 목록에 없으면 번호만 )
        basis : form.basis.map( ( id ) => { return data.issues.find( ( row ) => { return row.id === id; } ) || { id : id , no : "-" , title : "이슈 " + id }; } )
    };

    return mobile ? <PredictionMobile view={view}></PredictionMobile> : <PredictionDesk view={view}></PredictionDesk>;
}
