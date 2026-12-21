import { useEffect , useRef , useState } from "react";
import { useNavigate , useSearchParams } from "react-router-dom";
import { EXAMPLE , read } from "../../api/marketApi";
import { toCollect , toMove } from "../../utils/time";

// 요일 ( Date 의 getDay( ) 가 0 일요일 ~ 6 토요일 )
const days = [ "일" , "월" , "화" , "수" , "목" , "금" , "토" ];

// 12-22 이슈 묶기 회차는 거래일 06:05 ~ 18:05 10분마다 ( 텔레그램 수집 5분 뒤라서 08:05 회차가 08:00 수집 , toCollect )
// 최신 회차를 보고 있으면 1분마다 새 회차가 나왔는지 본다
const REFRESH = 60000;

// 회차 결과 ==>> 화면에 보일 글
const states = { "성공" : "완료" , "자료 없음" : "자료 없음" , "실패" : "실패" };

// 처음에 보여 줄 이슈 수 ( 나머지는 더 보기 )
const FIRST = 3;

// 서버가 보낸 시각 "2026-11-27T07:05:00" ==>> 날짜 "11.27 (금)"
const toDate = ( time ) => {
    // 연 , 월 , 일로 나눠 그 날의 Date 를 만든다 ( 월은 0 부터 세서 1 을 뺀다 )
    const date = new Date( Number( time.substring( 0 , 4 ) ) , Number( time.substring( 5 , 7 ) ) - 1 , Number( time.substring( 8 , 10 ) ) );
    return time.substring( 5 , 7 ) + "." + time.substring( 8 , 10 ) + " (" + days[ date.getDay( ) ] + ")";
}

// 서버가 보낸 시각 "2026-11-27T06:12:00" ==>> 원문 시각 "11.27 06:12"
const toTime = ( time ) => {
    return time.substring( 5 , 7 ) + "." + time.substring( 8 , 10 ) + " " + time.substring( 11 , 16 );
}

// 쉼표로 이은 태그 "전기전자,IT 서비스" ==>> [ "전기전자" , "IT 서비스" ] ( 빈칸이면 빈 목록 )
const toTags = ( text ) => {
    if( !text ){ return [ ]; }
    return text.split( "," ).map( ( row ) => { return row.trim( ); } ).filter( ( row ) => { return row !== ""; } );
}

// T2 이슈 Top 20
export default function IssueTop( ){

    const navigate = useNavigate( );
    // 고른 회차 , 고른 이슈 , 더 보기는 주소에 담는다 ( /market/issues?round=6&id=112&all=1 , round 는 회차 번호 , id 는 이슈 번호 )
    // 새로고침하거나 예측 화면에서 뒤로 가기로 돌아와도 보던 이슈가 그대로 열린다
    const [ searchParams , setSearchParams ] = useSearchParams( );
    const round = searchParams.get( "round" );       // 없으면 null ==>> 서버1 이 가장 최근에 성공한 회차를 준다
    const id = Number( searchParams.get( "id" ) );
    const all = searchParams.get( "all" ) === "1";
    const [ data , setData ] = useState( null );
    // 지금 그리고 있는 회차 결과 ( 1분마다 새로 받은 회차와 견줄 때 쓴다 , 화면을 다시 그릴 값이 아니라서 useRef )
    const last = useRef( null );

    useEffect( ( ) => {
        // 새 회차로 바뀌면 보던 이슈를 따라간다 ( 앞 회차 순위가 보던 이슈 순위인 이슈 , 없으면 1위 )
        const follow = ( before , after ) => {
            if( !before || after.previousScheduledFor !== before.scheduledFor ){ return; }
            setSearchParams( ( params ) => {
                const old = before.issues.find( ( row ) => { return row.issueId === Number( params.get( "id" ) ); } );
                if( !old ){ return params; }
                const same = after.issues.find( ( row ) => { return row.previousRanking === old.ranking; } );
                const next = new URLSearchParams( params );
                if( same ){ next.set( "id" , String( same.issueId ) ); }
                else{ next.delete( "id" ); }
                return next;
            } , { replace : true } );
        };
        const 조회 = async ( ) => {
            // 회차를 골랐으면 그 회차 번호를 보낸다 ( ?runId=6 ) , 안 골랐으면 가장 최근에 성공한 회차
            const response = round ? await read( "issues" , { runId : round } ) : await read( "issues" );
            // 같은 회차면 다시 그리지 않는다
            if( last.current && last.current.runId === response.runId ){ return; }
            follow( last.current , response );
            last.current = response;
            setData( response );
        };
        조회( );
        // 회차를 골랐으면 그 회차에 머문다 , 최신 회차를 보고 있으면 1분마다 확인 ( 화면을 떠나면 멈춘다 )
        if( round ){ return; }
        const timer = setInterval( 조회 , REFRESH );
        return ( ) => { clearInterval( timer ); };
    } , [ round , setSearchParams ] );

    // 조회가 끝나기 전에는 그리지 않는다 ( 아래 함수들이 data 를 쓰므로 먼저 확인 )
    if( data === null ){ return null; }

    // 묶은 이슈가 없으면 ( 아직 성공한 회차가 없거나 , 자료 없음 · 실패 회차 )
    if( data.issues.length === 0 ){
        return (
            <main className="market-main">
                <div className="head-line"><div><h1>이슈 Top 20</h1><span className="sub">묶은 이슈가 없습니다.</span></div></div>
            </main>
        );
    }

    // 고른 이슈 ( 주소의 번호가 목록에 없으면 1위 )
    const issue = data.issues.find( ( row ) => { return row.issueId === id; } ) || data.issues[0];
    // 더 보기를 눌렀거나 고른 이슈가 처음 3개 밖이면 모두 보여 준다
    const open = all || data.issues.indexOf( issue ) >= FIRST;
    const rows = open ? data.issues : data.issues.slice( 0 , FIRST );
    const rest = data.issues.length - rows.length;

    // 화면에 보일 값 ( 예시 상태에서는 예시 표시를 붙인다 )
    const mark = EXAMPLE ? " · 예시" : "";
    const collect = toCollect( data.scheduledFor );          // 수집 시각 08:00
    const grouped = data.createdAt.substring( 11 , 16 );     // 묶음 시각 08:06
    const note = "텔레그램 공개 채널 " + data.channelCount + "곳 · 하루치 글 " + data.messageCount + "건 · 같은 소식끼리 묶고 시장과 무관한 것은 빼서 " + data.issues.length + "개 · 제목, 요약, 태그는 AI" + mark;
    // 순위 변화를 보여 줄지 ( 앞에 성공한 회차가 있을 때만 ) , 견준 회차의 수집 시각
    const hasPrevious = Boolean( data.previousScheduledFor );
    const previous = hasPrevious ? toCollect( data.previousScheduledFor ) : "";
    const move = toMove( issue , hasPrevious );
    // 자세히 머리글의 순위 변화 ( 앞 회차가 없으면 빈 글자 )
    let moveText = "";
    if( move && move.text === "새 이슈" ){ moveText = " · 새 이슈"; }
    else if( move && move.text === "-" ){ moveText = " · " + previous + " 회차와 같은 순위"; }
    else if( move ){ moveText = " · " + previous + " 회차보다 " + move.text; }
    // 그날 회차 목록 ( 늦은 회차부터 )
    const rounds = data.rounds.slice( ).reverse( );

    // 회차 고르기 : 회차 번호만 주소에 담는다 ( 이슈는 그 회차의 1위부터 , 보고 있는 회차면 그대로 )
    const chooseRound = ( runId ) => {
        if( runId === data.runId ){ return; }
        setSearchParams( { round : String( runId ) } , { replace : true } );
    }
    // 최신 회차로 : 고른 회차를 지운다 ( 다시 1분마다 확인 )
    const chooseLatest = ( ) => {
        setSearchParams( { } , { replace : true } );
    }
    // 이슈 고르기 , 나머지 더 보기 : 보던 회차는 그대로 두고 주소만 바꾼다 ( 화면 안에서 고르는 것이라 뒤로 가기 기록은 늘리지 않는다 )
    const choose = ( newId , newAll ) => {
        const conditions = { id : String( newId ) };
        if( round ){ conditions.round = round; }
        if( newAll ){ conditions.all = "1"; }
        setSearchParams( conditions , { replace : true } );
    }

    return (
        <main className="market-main">
            <div className="head-line">
                <div><h1>이슈 Top 20 · {toDate( data.scheduledFor )}</h1><span className="sub">{note}</span></div>
                {/* 수집 회차 ( 그날 회차를 늦은 것부터 , 성공한 회차만 고를 수 있다 , 최신 회차를 보는 중이면 1분마다 확인 ) */}
                <div className="round-pick">
                    <span>{ round ? "고른 회차" : "최신 회차 · 1분마다 확인" }</span>
                    <select aria-label="수집 회차" value={data.runId} onChange={ ( e ) => { chooseRound( Number( e.target.value ) ); } }>
                        { rounds.map( ( row ) => {
                            return <option key={row.runId} value={row.runId} disabled={ row.status !== "성공" }>{ toCollect( row.scheduledFor ) } 수집 · { states[ row.status ] || row.status }</option>;
                        } ) }
                    </select>
                    { round ? <button type="button" onClick={chooseLatest}>최신 회차로</button> : null }
                </div>
            </div>
            <div className="two b">
                {/* 1. 왼쪽 목록 ( 태그는 업종 다음 종목 ) */}
                <section className="card">
                    <ol className="top-list">
                        { rows.map( ( row ) => {
                            // 앞 회차보다 순위 변화 ( 새 이슈 , 2 오름 , 1 내림 , - )
                            const rowMove = toMove( row , hasPrevious );
                            return (
                                <li key={row.issueId}>
                                    <button type="button" className={ row.issueId === issue.issueId ? "on" : "" } onClick={ ( ) => { choose( row.issueId , open ); } }>
                                        <span className="issue-no">{row.ranking}</span>
                                        <span className="issue-text"><b>{row.title}</b><small>{ toTags( row.sectors ).concat( toTags( row.stocks ) ).join( " · " ) }</small></span>
                                        { rowMove ? <span className={ "issue-move " + rowMove.color }>{rowMove.text}</span> : null }
                                        <span className="issue-point">{row.score}</span>
                                    </button>
                                </li>
                            );
                        } ) }
                    </ol>
                    { rest > 0 ? <button type="button" className="more-issue" onClick={ ( ) => { choose( issue.issueId , true ); } }>나머지 {rest}개 더 보기</button> : null }
                </section>
                {/* 2. 오른쪽 자세히 */}
                <section className="card issue-detail">
                    <div className="top">
                        <div><span className="sub">{issue.ranking}위{moveText} · {collect} 수집 · {grouped} 묶음</span><h2>{issue.title}</h2></div>
                        <span>점수 {issue.score}{mark}</span>
                    </div>
                    <div className="ai-box">
                        <div className="between"><h3>AI 요약</h3><span className="tiny">{grouped}{mark}</span></div>
                        <p>{ issue.summary || <span className="gray">없음</span> }</p>
                        <div className="tags"><small>섹터 태그</small>{ toTags( issue.sectors ).length === 0 ? <span className="gray">없음</span> : toTags( issue.sectors ).map( ( row ) => { return <b key={row}>{row}</b>; } ) }</div>
                        <div className="tags"><small>종목 태그</small>{ toTags( issue.stocks ).length === 0 ? <span className="gray">없음</span> : toTags( issue.stocks ).map( ( row ) => { return <b key={row}>{row}</b>; } ) }</div>
                    </div>
                    <div className="sources">
                        <h3>원문 · 텍스트만 표시</h3>
                        {/* 최근 글부터 ( 맨 앞이 대표 글 ) , 채널 주소는 원본 글 키 ( 채널주소/글번호 ) 의 / 앞 */}
                        { issue.messages.map( ( row ) => {
                            return <div key={row.messageId}><small>{ row.sourceKey.split( "/" )[0] } · { toTime( row.postedAt ) }</small><span>{row.body}</span></div>;
                        } ) }
                    </div>
                    {/* 예측 화면으로 이슈 번호를 넘긴다 ( /market/predict?add=6 ) */}
                    <div className="to-right"><button type="button" className="go-btn" onClick={ ( ) => { navigate( "/market/predict?add=" + issue.issueId ); } }>예측 근거로 추가</button></div>
                </section>
            </div>
        </main>
    );
}
