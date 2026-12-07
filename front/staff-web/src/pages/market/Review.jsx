import { useEffect , useState } from "react";
import { read , send } from "../../api/marketApi";
import { EXAMPLE , EXAMPLE_TEXT } from "../../api/client";
import { factors } from "../../data/choices";
import { getNow } from "../../utils/time";
import HitChart from "../../components/market/HitChart";
import ScoreChart from "../../components/market/ScoreChart";

// T5 채점 · 리뷰
export default function Review( ){

    const [ data , setData ] = useState( null );
    const [ missed , setMissed ] = useState( [ ] );    // 놓친 요인
    const [ note , setNote ] = useState( "" );         // 한 줄 복기
    const [ savedAt , setSavedAt ] = useState( "" );
    const [ message , setMessage ] = useState( "" );

    useEffect( ( ) => {
        const 조회 = async ( ) => {
            const response = await read( "review" );
            setData( response );
            setMissed( response.missed );
            setNote( response.note );
            setSavedAt( response.savedAt );
        };
        조회( );
    } , [ ] );

    // 조회가 끝나기 전에는 그리지 않는다 ( 아래 함수들이 data 를 쓰므로 먼저 확인 )
    if( data === null ){ return null; }

    // 놓친 요인 누르기 : 골랐던 것이면 빼고 아니면 더한다
    const onToggle = ( name ) => {
        if( missed.includes( name ) ){
            setMissed( missed.filter( ( row ) => { return row !== name; } ) );
        }else{
            setMissed( [ ...missed , name ] );
        }
    }
    // 복기 저장
    const onSave = async ( ) => {
        await send( "복기 저장" , { missed , note } );
        if( EXAMPLE ){ setMessage( EXAMPLE_TEXT ); return; }
        setSavedAt( getNow( ) );
    }

    return (
        <main className="market-main">
            <h1>채점 · 리뷰</h1>
            <div className="two d same">
                {/* 1. 채점표 */}
                <section className="card">
                    <div className="card-head"><h2>{data.title}</h2><span className="total-score">총점 {data.total} <span className="ex">예시</span></span></div>
                    <table className="mtable">
                        <thead><tr><th>항목</th><th>내 예측</th><th>실제 · 출처</th><th>결과</th><th className="right">점수</th></tr></thead>
                        <tbody>
                            { data.rows.map( ( row ) => {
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
                            <tr className="total"><td colSpan="4">총점 · 소수 둘째 자리에서 반올림</td><td className="point">{data.total}</td></tr>
                        </tbody>
                    </table>
                </section>
                {/* 2. AI 근거 평가 */}
                <section className="card pad eval">
                    <div className="between base"><h2>AI 근거 평가</h2><span className="tiny">{data.evaluation.note}</span></div>
                    { data.evaluation.rows.map( ( row ) => {
                        return (
                            <article key={row.no}>
                                <b><span>{ row.no === 1 ? "1 핵심" : row.no }</span> {row.title}</b>
                                <div><span className="main">사실 {row.fact}</span><span className={ row.impact === "주원인" ? "main" : "" }>영향 {row.impact}</span></div>
                                <p>{row.reason}</p>
                            </article>
                        );
                    } ) }
                </section>
            </div>
            <div className="two d same">
                {/* 3. 그래프 */}
                <figure className="card chart">
                    <figcaption><b>점수 추이 · 최근 {data.scores.length}거래일</b><span className="tiny">예시 · 0~100점</span></figcaption>
                    <ScoreChart scores={data.scores} dates={data.scoreDates}></ScoreChart>
                </figure>
                <figure className="card chart">
                    <figcaption><b>확신도별 방향 적중률</b><span className="tiny">예시 · 20회</span></figcaption>
                    <HitChart rows={data.hits}></HitChart>
                </figure>
            </div>
            <div className="two d same">
                {/* 4. 놓친 요인과 복기 */}
                <section className="card pad">
                    <h2>놓친 요인</h2>
                    <span className="sub dark">{data.market}</span>
                    <div className="factors">
                        { factors.map( ( row ) => {
                            const on = missed.includes( row );
                            return <button type="button" key={row} className={ on ? "on" : "" } aria-pressed={on} onClick={ ( ) => { onToggle( row ); } }>{row}</button>;
                        } ) }
                    </div>
                    <span className="tiny">정해진 12개 중에서 고름 · 예시</span>
                </section>
                <section className="card pad">
                    <h2>한 줄 복기 · {data.date}</h2>
                    <textarea className="memo" aria-label="한 줄 복기" value={note} onChange={ ( e ) => { setNote( e.target.value ); } }></textarea>
                    <div className="between"><span className="tiny">{ message || "저장 " + savedAt }</span><button type="button" className="go-btn memo-save" onClick={onSave}>복기 저장</button></div>
                </section>
            </div>
        </main>
    );
}
