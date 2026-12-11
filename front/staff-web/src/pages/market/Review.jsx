import { useEffect , useState } from "react";
import { useSearchParams } from "react-router-dom";
import { read } from "../../api/marketApi";
import { EXAMPLE } from "../../api/client";

// T5 채점 · AI 피드백
//   채점은 다음 거래일 아침 ECOS 값이 온 뒤 서버1 이 하고 , AI 피드백은 채점 뒤 서버3 이 쓴다
//   최근 채점한 예측 2개 중 하나를 고른다 ( 고른 날은 주소 ?date=2026-11-26 , 없으면 가장 최근 , 고르기는 뒤로 가기 기록을 늘리지 않는다 )
export default function Review( ){

    const [ searchParams , setSearchParams ] = useSearchParams( );
    const [ list , setList ] = useState( null );

    useEffect( ( ) => {
        const 조회 = async ( ) => {
            const response = await read( "review" );
            setList( response );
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
                    <div className="between base"><h2>AI 피드백</h2><span className="tiny">모델 {day.model} · {day.feedbackAt} · 100점 밖{ EXAMPLE ? " · 예시" : "" }</span></div>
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
