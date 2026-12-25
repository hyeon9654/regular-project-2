import { useEffect , useState } from "react";
import { EXAMPLE , read , send } from "../../api/marketApi";
import { EXAMPLE_TEXT } from "../../api/client";
import { tools } from "../../data/choices";
import { getNow } from "../../utils/time";

// T4 AI 도우미 ( 예측과 트레이닝을 돕는 챗봇 , 2026-12-11 장중시황 자리 )
// 서버3 시황의 AI 에이전트가 질문에 맞는 도구를 골라 서버1 API 로 자료를 찾아보고 답한다
// 대화는 저장하지 않는다 ( 화면에만 있어서 새로고침하면 지워진다 )
export default function Assistant( ){

    const [ messages , setMessages ] = useState( [ ] );   // 주고받은 말 { who : "me" 또는 "ai" , text , tools , at }
    const [ question , setQuestion ] = useState( "" );     // 입력 칸 글
    const [ waiting , setWaiting ] = useState( false );    // 답을 기다리는 중인지
    const [ message , setMessage ] = useState( "" );       // 안내 글

    // 1. 예시 상태에서만 예시 대화를 보여 준다 ( 서버에는 지난 대화가 없다 )
    useEffect( ( ) => {
        if( EXAMPLE === false ){ return; }
        const 조회 = async ( ) => {
            const response = await read( "chat" );
            setMessages( response );
        };
        조회( );
    } , [ ] );

    // 2. 묻기 : 내 말을 먼저 보여 주고 , 서버1 을 거쳐 서버3 의 답을 받아 덧붙인다
    const onAsk = async ( ) => {
        const text = question.trim( );
        if( text === "" || waiting ){ return; }
        const list = [ ...messages , { who : "me" , text : text , at : getNow( ) } ];
        setMessages( list );
        setQuestion( "" );
        setMessage( "" );
        setWaiting( true );
        try{
            // 대화는 서버에 없어서 지금까지 대화를 함께 보낸다 ( 최근 20줄 , 맨 끝이 이번 질문 )
            const lines = list.map( ( row ) => { return { who : row.who , text : row.text }; } ).slice( -20 );
            const answer = await send( "AI 도우미 질문" , { messages : lines } );
            if( EXAMPLE ){
                setMessage( EXAMPLE_TEXT );
            }else{
                setMessages( [ ...list , { who : "ai" , text : answer.text , tools : answer.tools , at : getNow( ) } ] );
            }
        }catch( e ){
            // 403 : 시황에 초대되지 않은 직원 , 503 : 서버1 에 서버3 연결 설정이 없음 , 502 : 서버3 이나 Gemini 가 답하지 못함
            console.log( "AI 도우미 질문 실패" , e.message );
            const status = e.response ? e.response.status : 0;
            if( status === 403 ){ setMessage( "시황 터미널에 초대된 직원만 쓸 수 있습니다." ); }
            else if( status === 503 ){ setMessage( "AI 도우미 서버(서버3) 연결 설정이 없습니다. 관리자에게 알려 주세요." ); }
            else{ setMessage( "답을 받지 못했습니다. 잠시 뒤 다시 물어 주세요." ); }
        }
        setWaiting( false );
    }

    return (
        <main className="market-main">
            <div className="head-line">
                <div><h1>AI 도우미</h1><span className="sub">예측과 트레이닝을 돕는 챗봇 · 질문에 맞는 도구를 골라 자료를 찾아보고 답합니다{ EXAMPLE ? " · 예시" : "" }</span></div>
            </div>
            <div className="two e same">
                {/* 1. 대화 */}
                <section className="card chat">
                    <div className="talk">
                        { messages.length === 0 ? <p className="gray">오늘 이슈, 시장 값, 내 예측과 점수, 채점 규칙을 물어볼 수 있습니다.</p> : null }
                        { messages.map( ( row , index ) => {
                            if( row.who === "me" ){
                                return <div className="me" key={index}><p>{row.text}</p><small>{row.at}</small></div>;
                            }
                            // 도구를 하나도 안 쓴 답 ( 종목 추천 거절 같은 ) 은 「찾아본 자료」 없이 시각만 보인다 ( 12-24 )
                            const used = row.tools || [ ];
                            return (
                                <div className="ai" key={index}>
                                    <b>AI 도우미</b>
                                    <p>{row.text}</p>
                                    { used.length > 0
                                        ? <span className="used"><small>찾아본 자료</small>{ used.map( ( tool ) => { return <span key={tool}>{tool}</span>; } ) }<small>· {row.at}</small></span>
                                        : <span className="used"><small>{row.at}</small></span> }
                                </div>
                            );
                        } ) }
                        { waiting ? <p className="gray">답을 찾는 중입니다.</p> : null }
                    </div>
                    <form className="ask" onSubmit={ ( e ) => { e.preventDefault( ); onAsk( ); } }>
                        <input aria-label="질문" placeholder="질문을 입력하세요" maxLength={1000} value={question} onChange={ ( e ) => { setQuestion( e.target.value ); } } />
                        <button type="submit" className="go-btn" disabled={waiting}>보내기</button>
                    </form>
                    { message ? <p className="tiny note">{message}</p> : null }
                </section>
                {/* 2. 쓰는 도구 */}
                <aside className="card pad tools">
                    <h2>쓰는 도구</h2>
                    { tools.map( ( row ) => {
                        return <div key={row.name}><b>{row.name}</b><span>{row.what}</span></div>;
                    } ) }
                    <p>예측 방향과 범위는 대신 정해 주지 않습니다. 대화는 저장하지 않아 새로고침하면 지워집니다. 시세는 실시간이 아닙니다.</p>
                </aside>
            </div>
        </main>
    );
}
