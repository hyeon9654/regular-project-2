import { useEffect , useState } from "react";
import { read , send } from "../../api/marketApi";
import { EXAMPLE } from "../../api/client";
import { getNow , toMinute } from "../../utils/time";

// T4 장중시황 작성 · AI 비교
export default function MidReport( props ){

    const [ data , setData ] = useState( null );
    const [ body , setBody ] = useState( "" );        // 내가 쓴 글
    const [ seconds , setSeconds ] = useState( 0 );   // 작성 시간(초)
    const [ savedAt , setSavedAt ] = useState( "" );  // 저장한 시각 ( 빈 글자면 저장 전 )
    const [ error , setError ] = useState( "" );

    useEffect( ( ) => {
        const 조회 = async ( ) => {
            const response = await read( "mid" );
            setData( response );
            setBody( response.mine.body );
            setSeconds( response.mine.writeSeconds );
        };
        조회( );
    } , [ ] );

    // 쓰기 시작하고 저장하기 전까지 1초씩 늘린다
    const writing = body !== "" && savedAt === "";
    useEffect( ( ) => {
        if( writing === false ){ return; }
        const timer = setInterval( ( ) => { setSeconds( ( old ) => { return old + 1; } ); } , 1000 );
        return ( ) => { clearInterval( timer ); }
    } , [ writing ] );

    // 조회가 끝나기 전에는 그리지 않는다 ( 아래 함수들이 data 를 쓰므로 먼저 확인 )
    if( data === null ){ return null; }

    // 저장하고 비교
    const onSave = async ( ) => {
        if( body === "" ){ setError( "장중시황을 적어 주세요." ); return; }
        await send( "장중시황 저장" , { body , writeSeconds : seconds } );
        setSavedAt( EXAMPLE ? data.mine.savedAt : getNow( ) );
        setError( "" );
    }

    const saved = savedAt !== "";

    return (
        <main className="market-main">
            <div className="head-line center">
                <div><h1>장중시황 쓰기 · {data.date}</h1><span className="sub">{data.collectedAt}에 모은 텔레그램 글을 참고해 쓰고, 저장하면 가려 둔 AI 장중시황이 열립니다</span></div>
                <div className="card write-time"><span className="tiny">작성 시간</span><b>{toMinute( seconds )}</b></div>
            </div>
            <div className="two c same">
                {/* 1. 내 글 */}
                <section className="card mid">
                    <div className="between"><h2>내 장중시황</h2><span className="tiny">{props.user.name} · { saved ? "저장 " + savedAt : "저장 전" }</span></div>
                    <textarea aria-label="내 장중시황" value={body} readOnly={saved} onChange={ ( e ) => { setBody( e.target.value ); } }></textarea>
                    { error ? <p className="error">{error}</p> : null }
                    <div className="to-right"><button type="button" className="go-btn" disabled={saved} onClick={onSave}>저장하고 비교</button></div>
                </section>
                {/* 2. AI 글 ( 저장하기 전까지 가린다 ) */}
                <section className="card mid">
                    <div className="between"><h2>AI 장중시황</h2><span><span className="tiny">{data.ai.model} · {data.ai.time}</span><span className="state ok">저장 뒤 열림</span></span></div>
                    { saved ? <p className="ai-text">{data.ai.body}</p> : <p className="ai-text hide">내 글을 저장하면 열립니다</p> }
                    <span className="sub">내 글을 저장하기 전까지 가려 둡니다. 숫자는 {data.collectedAt} 텔레그램 글에서 가져온 값이라 실시간 시세가 아닙니다.</span>
                </section>
            </div>
        </main>
    );
}
