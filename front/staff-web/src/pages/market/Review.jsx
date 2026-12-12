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
        model : p.model ,
        feedbackAt : toStamp( p.feedbackAt ) ,
        // 근거 이슈 평가 ( AI 피드백 전이면 평가가 없다 )
        evaluation : p.basis.filter( ( row ) => { return row.fact; } ).map( ( row ) => {
            return { no : row.position , title : row.title , fact : row.fact , impact : row.impact , reason : row.reason };
        } )
    };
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
                    <p className="feedback">{ day.feedback ? day.feedback : "채점 뒤 AI 피드백을 쓰는 중입니다." }</p>
                    <h3>근거 이슈 평가</h3>
                    { day.evaluation.map( ( row ) => {
                        return (
                            <article key={row.no}>
                                <b><span>{ row.no === 1 ? "1 핵심" : row.no }</span> {row.title}</b>
                                <div><span className={ row.fact === "일어남" ? "main" : "" }>사실 {row.fact}</span><span className={ row.impact === "주원인" ? "main" : "" }>영향 {row.impact}</span></div>
                                <p>{row.reason}</p>
                            </article>
                        );
                    } ) }
                </section>
            </div>
        </main>
    );
}
