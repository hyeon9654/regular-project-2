import { useEffect , useState } from "react";
import { useNavigate , useSearchParams } from "react-router-dom";
import { read } from "../../api/marketApi";
import { EXAMPLE } from "../../api/client";

// T2 이슈 Top 20
export default function IssueTop( ){

    const navigate = useNavigate( );
    // 고른 이슈와 더 보기는 주소에 담는다 ( /market/issues?id=6&all=1 , id 는 이슈 번호 )
    // 새로고침하거나 예측 화면에서 뒤로 가기로 돌아와도 보던 이슈가 그대로 열린다
    const [ searchParams , setSearchParams ] = useSearchParams( );
    const id = Number( searchParams.get( "id" ) );
    const all = searchParams.get( "all" ) === "1";
    const [ data , setData ] = useState( null );
    const [ message , setMessage ] = useState( "" );

    useEffect( ( ) => {
        const 조회 = async ( ) => {
            // 더 보기를 눌렀으면 20개 모두 받는다 ( 예시 값은 3개뿐 )
            const response = all && !EXAMPLE ? await read( "issues" , { all : true } ) : await read( "issues" );
            setData( response );
        };
        조회( );
    } , [ all ] );

    // 조회가 끝나기 전에는 그리지 않는다 ( 아래 함수들이 data 를 쓰므로 먼저 확인 )
    if( data === null ){ return null; }

    // 고른 이슈 ( 주소의 번호가 목록에 없으면 1위 )
    const issue = data.rows.find( ( row ) => { return row.id === id; } ) || data.rows[0];
    const rest = data.total - data.rows.length;

    // 이슈 고르기 , 나머지 더 보기 : 주소만 바꾼다 ( 화면 안에서 고르는 것이라 뒤로 가기 기록은 늘리지 않는다 )
    const choose = ( newId , newAll ) => {
        const conditions = { id : String( newId ) };
        if( newAll ){ conditions.all = "1"; }
        setSearchParams( conditions , { replace : true } );
    }
    const onMore = ( ) => {
        if( EXAMPLE ){ setMessage( "예시 이슈는 3개까지입니다." ); return; }
        choose( issue.id , true );
    }

    return (
        <main className="market-main">
            <div className="head-line">
                <div><h1>이슈 Top 20 · {data.date}</h1><span className="sub">{data.note}</span></div>
                {/* 수집 회차 ( 아직 모으지 않은 회차는 누를 수 없다 ) */}
                <div className="rounds" role="group" aria-label="수집 회차">
                    { data.rounds.map( ( row ) => {
                        const done = row.state === "완료";
                        return <button type="button" key={row.time} className={ done ? "on" : "" } disabled={!done}>{row.time} {row.state}</button>;
                    } ) }
                </div>
            </div>
            <div className="two b">
                {/* 1. 왼쪽 목록 */}
                <section className="card">
                    <ol className="top-list">
                        { data.rows.map( ( row ) => {
                            return (
                                <li key={row.id}>
                                    <button type="button" className={ row.id === issue.id ? "on" : "" } onClick={ ( ) => { choose( row.id , all ); } }>
                                        <span className="issue-no">{row.no}</span>
                                        <span className="issue-text"><b>{row.title}</b><small>{row.sub}</small></span>
                                        <span className="issue-point">{row.score}</span>
                                    </button>
                                </li>
                            );
                        } ) }
                    </ol>
                    { rest > 0 ? <button type="button" className="more-issue" onClick={onMore}>{ message || `나머지 ${rest}개 더 보기` }</button> : null }
                </section>
                {/* 2. 오른쪽 자세히 */}
                <section className="card issue-detail">
                    <div className="top">
                        <div><span className="sub">{issue.no}위 · {data.collectedAt} · {data.groupedAt} 묶음</span><h2>{issue.title}</h2></div>
                        <span>점수 {issue.score} · 예시</span>
                    </div>
                    <div className="ai-box">
                        <div className="between"><h3>AI 요약</h3><span className="tiny">{data.groupedAt} · 예시</span></div>
                        <p>{issue.summary}</p>
                        <div className="tags"><small>섹터 태그</small>{ issue.sectors.map( ( row ) => { return <b key={row}>{row}</b>; } ) }</div>
                        <div className="tags"><small>종목 태그</small>{ issue.stocks.length === 0 ? <span className="gray">없음</span> : issue.stocks.map( ( row ) => { return <b key={row}>{row}</b>; } ) }</div>
                    </div>
                    <div className="sources">
                        <h3>원문 · 텍스트만 표시</h3>
                        { issue.messages.map( ( row ) => { return <div key={row.from}><small>{row.from}</small><span>{row.text}</span></div>; } ) }
                    </div>
                    {/* 예측 화면으로 이슈 번호를 넘긴다 ( /market/predict?add=6 ) */}
                    <div className="to-right"><button type="button" className="go-btn" onClick={ ( ) => { navigate( "/market/predict?add=" + issue.id ); } }>예측 근거로 추가</button></div>
                </section>
            </div>
        </main>
    );
}
