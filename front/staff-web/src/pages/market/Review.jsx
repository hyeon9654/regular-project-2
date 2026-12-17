import { useEffect , useState } from "react";
import { useSearchParams } from "react-router-dom";
import { read } from "../../api/marketApi";
import { EXAMPLE } from "../../api/client";
import { toDayName , toStamp } from "../../utils/time";
import { toEdge } from "../../utils/score";

// 숫자 ==>> 부호를 붙인 소수 둘째 자리 ( 0.75 ==>> "+0.75" , -0.64 ==>> "-0.64" )
const toSign = ( number ) => {
    const text = Number( number ).toFixed( 2 );
    return Number( text ) > 0 ? "+" + text : text;
}

// 실제 등락률 ==>> 방향 ( 0.20% 미만이면 보합 , 서버1 채점과 같은 기준 )
const toDirection = ( change ) => {
    if( Math.abs( change ) < 0.2 ){ return "보합"; }
    return change > 0 ? "상승" : "하락";
}

// 피드백 글 ==>> 조각 ( 12-15 , 문장 끝의 출처 번호 [1,4] 를 떼어 번호 칸으로 그린다 )
//   "문장 가 [1,4] 문장 나 [3]" ==>> [ { text : "문장 가" , refs : [ 1 , 4 ] } , { text : " 문장 나" , refs : [ 3 ] } ]
//   /\s*\[([\d,]+)\]/g : 대괄호 안에 숫자와 쉼표만 있는 것 , g = 글 끝까지 차례로 찾기 , exec( ) 가 찾을 때마다 위치 index 와 괄호 안 글 [1] 을 준다
const toParts = ( text ) => {
    const parts = [ ];
    const pattern = /\s*\[([\d,]+)\]/g;
    let start = 0;
    let found = pattern.exec( text );
    while( found !== null ){
        parts.push( { text : text.substring( start , found.index ) , refs : found[1].split( "," ).map( Number ) } );
        start = found.index + found[0].length;
        found = pattern.exec( text );
    }
    if( start < text.length ){ parts.push( { text : text.substring( start ) , refs : [ ] } ); }
    return parts;
}

// 출처 한 개 ==>> 화면 글 ( 12-15 , kospi : 그날 코스피 등락률 , 업종은 코스피 대비 차이를 함께 )
const toSource = ( f , kospi ) => {
    if( f.kind === "지수" ){ return ( f.code === "KOSPI" ? "코스피 " : "코스닥 " ) + toSign( f.value ) + "% · ECOS 종가"; }
    if( f.kind === "채점" ){ return "총점 " + Number( f.value ) + " · 서버1 채점"; }
    if( f.kind === "업종" ){ return toSector( f , kospi ) + " · 한국거래소 통계정보"; }
    if( f.kind === "그날이슈" ){ return "그날 " + ( f.ranking || "" ) + "위 이슈 · " + ( f.title || "" ); }
    // 후속글 : 채널 · 시각 · 유사도 · AI 가 같은 일이라고 골랐는지
    return ( f.sourceKey || "" ).split( "/" )[0] + " · " + toStamp( f.postedAt ) + " · 유사도 " + Number( f.similarity ).toFixed( 2 ) + ( f.confirmed ? " · 같은 일" : " · 후보" );
}

// 업종 출처 ==>> "전기전자 -1.10% · 코스피 대비 -0.46%p"
const toSector = ( f , kospi ) => {
    return f.code.replace( "업종:" , "" ) + " " + toSign( f.value ) + "% · 코스피 대비 " + toSign( Number( f.value ) - Number( kospi ) ) + "%p";
}

// 후속 글 본문 첫 줄 ( 길면 60자까지 )
const toFirstLine = ( body ) => {
    const line = ( body || "" ).split( "\n" )[0];
    return line.length > 60 ? line.substring( 0 , 60 ) : line;
}

// 검사 기록 ==>> 한 줄 ( 출처 수 , 뺀 문장 , 다시 물은 횟수 )
const toCheck = ( q , count ) => {
    if( !q ){ return ""; }
    const dropped = q.dropped > 0 ? "검사에 걸린 문장 " + q.dropped + "개 뺌" : "검사 통과";
    return "AI 해석 · 출처 " + count + "개 · " + dropped + ( q.retries > 0 ? " · 다시 물음 " + q.retries + "번" : "" );
}

// 서버1 이 준 예측 한 개 ==>> 화면 값 ( 채점표 4줄 , 근거 글 , AI 피드백 , 근거 이슈 평가 )
const toReview = ( p ) => {
    const ecos = "ECOS " + toStamp( p.ecosAt );
    // 채점 줄 찾기 ( 항목 이름으로 )
    const score = ( item ) => { return p.scores.find( ( row ) => { return row.item === item; } ) || { result : "" , points : 0 }; };
    // 지수 하나의 방향 줄 , 범위 줄 ( name : 코스피 , prefix : 값 이름 앞부분 , change : 실제 등락률 )
    const index = ( name , prefix , change ) => {
        const low = Number( p[prefix + "Lo"] );
        const high = Number( p[prefix + "Hi"] );
        const width = Math.round( ( high - low ) * 100 ) / 100;
        const inside = low <= change && change <= high;
        const direction = score( name + " 방향" );
        const range = score( name + " 범위" );
        return [
            { item : name + " 방향" , mine : p[prefix + "Dir"] , real : toSign( change ) + "% · " + toDirection( change ) + " · " + ecos , result : direction.result , points : Number( direction.points ) + " / 30" } ,
            { item : name + " 범위" , mine : toEdge( low ) + " ~ " + toEdge( high ) + "% (폭 " + width + "%p)" , real : toSign( change ) + "% · " + ( inside ? "범위 안" : "범위 밖" ) , result : range.result , points : Number( range.points ) + " / 20" }
        ];
    };
    return {
        date : p.targetDate ,
        name : toDayName( p.targetDate ) ,
        total : Number( p.totalScore ).toFixed( 1 ) ,
        scoredAt : toStamp( p.scoredAt ) ,
        rows : [ ...index( "코스피" , "kospi" , p.kospiChange ) , ...index( "코스닥" , "kosdaq" , p.kosdaqChange ) ] ,
        reason : p.reason ,
        submittedAt : toStamp( p.submittedAt ) ,
        basisCount : p.basis.length ,
        feedback : p.feedback ,
        parts : p.feedback ? toParts( p.feedback ) : [ ] ,
        model : p.model ,
        feedbackAt : toStamp( p.feedbackAt ) ,
        // 출처 ( 12-15 , 후속글에는 텔레그램 원문 주소 ) , 검사 기록
        footnotes : ( p.footnotes || [ ] ).map( ( f ) => {
            return { ...f , label : toSource( f , p.kospiChange ) , link : f.sourceKey ? "https://t.me/" + f.sourceKey : null };
        } ) ,
        check : toCheck( p.quality , ( p.footnotes || [ ] ).length ) ,
        // 근거 이슈 평가 ( AI 피드백 전이면 평가가 없다 ) , 이슈마다 업종 숫자와 AI 가 같은 일이라고 고른 후속 글
        evaluation : p.basis.filter( ( row ) => { return row.fact; } ).map( ( row ) => {
            const mine = ( p.footnotes || [ ] ).filter( ( f ) => { return f.issueId === row.issueId; } );
            return {
                no : row.position , title : row.title , fact : row.fact , impact : row.impact , parts : toParts( row.reason ) ,
                sectors : mine.filter( ( f ) => { return f.kind === "업종"; } ).map( ( f ) => { return toSector( f , p.kospiChange ); } ) ,
                follows : mine.filter( ( f ) => { return f.kind === "후속글" && f.confirmed; } )
            };
        } )
    };
}

// 글 조각들 ==>> 글과 출처 번호 칸 ( 번호 칸을 누르면 아래 출처 목록의 그 줄로 내려간다 , 주소는 바꾸지 않는다 )
function Cited( props ){
    const go = ( no ) => {
        const target = document.getElementById( "src-" + props.date + "-" + no );
        if( target ){ target.scrollIntoView( { behavior : "smooth" , block : "center" } ); target.focus( ); }
    };
    return props.parts.map( ( part , i ) => {
        return (
            <span key={i}>{part.text}{ part.refs.map( ( no ) => {
                return <button type="button" key={no} className="cite" aria-label={ "출처 " + no + " 보기" } onClick={ ( ) => { go( no ); } }>{no}</button>;
            } ) }</span>
        );
    } );
}

// T5 채점 · AI 피드백
//   채점은 다음 거래일 아침 ECOS 값이 온 뒤 서버1 이 하고 , AI 피드백은 채점 뒤 서버3 이 쓴다
//   서버1 이 준 최근 예측 5개 중 채점한 예측 2개를 고른다 ( 고른 날은 주소 ?date=2026-11-26 , 없으면 가장 최근 , 고르기는 뒤로 가기 기록을 늘리지 않는다 )
export default function Review( ){

    const [ searchParams , setSearchParams ] = useSearchParams( );
    const [ list , setList ] = useState( null );

    useEffect( ( ) => {
        const 조회 = async ( ) => {
            try{
                const response = await read( "review" );
                const scored = response.filter( ( row ) => { return row.totalScore !== null; } ).slice( 0 , 2 );
                setList( scored.map( toReview ) );
            }catch( e ){
                // 403 : 시황에 초대되지 않은 직원
                console.log( "채점 조회 실패" , e.message );
                setList( [ ] );
            }
        };
        조회( );
    } , [ ] );

    // 조회가 끝나기 전에는 그리지 않는다
    if( list === null ){ return null; }
    if( list.length === 0 ){
        return <main className="market-main"><h1>채점 · AI 피드백</h1><p className="sub">아직 채점한 예측이 없습니다. 다음 거래일 아침 ECOS 값이 오면 채점합니다.</p></main>;
    }

    // 고른 날 ( 주소에 없거나 목록에 없는 날이면 가장 최근 )
    const day = list.find( ( row ) => { return row.date === searchParams.get( "date" ); } ) || list[0];

    return (
        <main className="market-main">
            <div className="head-line">
                <h1>채점 · AI 피드백</h1>
                <div className="days" role="group" aria-label="예측한 날">
                    { list.map( ( row ) => {
                        return <button type="button" key={row.date} className={ row.date === day.date ? "on" : "" } aria-pressed={ row.date === day.date }
                            onClick={ ( ) => { setSearchParams( { date : row.date } , { replace : true } ); } }>{row.name} {row.total}</button>;
                    } ) }
                </div>
            </div>
            <div className="two d">
                <div className="side">
                    {/* 1. 채점표 */}
                    <section className="card">
                        <div className="card-head"><h2>{day.name} 예측 채점 · {day.scoredAt}</h2><span className="total-score">총점 {day.total} { EXAMPLE ? <span className="ex">예시</span> : null }</span></div>
                        <table className="mtable">
                            <thead><tr><th>항목</th><th>내 예측</th><th>실제 · 출처</th><th>결과</th><th className="right">점수</th></tr></thead>
                            <tbody>
                                { day.rows.map( ( row ) => {
                                    return (
                                        <tr key={row.item}>
                                            <td className="keep item">{row.item}</td>
                                            <td className="keep">{row.mine}</td>
                                            <td>{row.real}</td>
                                            <td className="keep"><span className={ row.result === "빗나감" ? "miss" : "hit" }>{row.result}</span></td>
                                            <td className="point">{row.points}</td>
                                        </tr>
                                    );
                                } ) }
                                <tr className="total"><td colSpan="4">총점 · 소수 둘째 자리에서 반올림</td><td className="point">{day.total}</td></tr>
                            </tbody>
                        </table>
                    </section>
                    {/* 2. 내 근거 글 */}
                    <section className="card pad reason-box">
                        <h2>내 근거 글</h2>
                        <p>{day.reason}</p>
                        <span className="tiny">제출 {day.submittedAt} · 근거 이슈 {day.basisCount}개</span>
                    </section>
                </div>
                {/* 3. AI 피드백과 근거 이슈 평가 */}
                <section className="card pad eval">
                    <div className="between base"><h2>AI 피드백</h2><span className="tiny">{ day.model ? "모델 " + day.model + " · " + day.feedbackAt : "피드백 전" } · 100점 밖{ EXAMPLE ? " · 예시" : "" }</span></div>
                    { day.check ? <p className="check-line">{day.check}</p> : null }
                    <p className="feedback">{ day.feedback ? <Cited parts={day.parts} date={day.date}></Cited> : "채점 뒤 AI 피드백을 쓰는 중입니다." }</p>
                    <h3>근거 이슈 평가</h3>
                    { day.evaluation.map( ( row ) => {
                        return (
                            <article key={row.no}>
                                <b><span>{ row.no === 1 ? "1 핵심" : row.no }</span> {row.title}</b>
                                <div><span className={ row.fact === "후속 글 있음" ? "main" : "" }>{row.fact}</span><span className={ row.impact === "원인 언급" ? "main" : "" }>{row.impact}</span></div>
                                { row.sectors.length > 0 ? <p className="fact-line">관련 업종 {row.sectors.join( " · " )} · 같은 날 움직임이며 원인은 아님</p> : null }
                                <p><Cited parts={row.parts} date={day.date}></Cited></p>
                                { row.follows.length > 0 ? (
                                    <ul className="follow">
                                        { row.follows.map( ( f ) => {
                                            return <li key={f.no}><a href={f.link} target="_blank" rel="noreferrer">{f.sourceKey.split( "/" )[0]} · {toStamp( f.postedAt )}</a> {toFirstLine( f.body )}</li>;
                                        } ) }
                                    </ul>
                                ) : null }
                            </article>
                        );
                    } ) }
                    {/* 출처 목록 ( 12-15 , 피드백 글의 번호 칸을 누르면 이 줄로 온다 ) */}
                    { day.footnotes.length > 0 ? (
                        <>
                            <h3>출처</h3>
                            <ul className="sources">
                                { day.footnotes.map( ( f ) => {
                                    return (
                                        <li key={f.no} id={ "src-" + day.date + "-" + f.no } tabIndex="-1">
                                            <span className="cite">{f.no}</span>
                                            <span>{f.label}</span>
                                            { f.link ? <a href={f.link} target="_blank" rel="noreferrer">원문 보기</a> : null }
                                        </li>
                                    );
                                } ) }
                            </ul>
                        </>
                    ) : null }
                </section>
            </div>
        </main>
    );
}
