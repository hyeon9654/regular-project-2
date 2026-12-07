import { useEffect , useState } from "react";
import { Link } from "react-router-dom";
import { read } from "../../api/marketApi";
import useMobile from "../../hooks/useMobile";
import JobState from "../../components/market/JobState";
import TodayMobile from "./TodayMobile";

// 방향에 쓰는 색 ( 상승 빨강 , 하락 파랑 )
const getColor = ( direction ) => {
    if( direction === "상승" ){ return "up"; }
    if( direction === "하락" ){ return "down"; }
    return "";
}

// T1 오늘 ( 휴대폰이면 T7 , 휴대폰 화면은 머리글이 없어서 로그아웃을 넘겨 준다 )
export default function Today( props ){

    const mobile = useMobile( );
    const [ data , setData ] = useState( null );

    useEffect( ( ) => {
        const 조회 = async ( ) => {
            const response = await read( "today" );
            setData( response );
        };
        조회( );
    } , [ ] );

    if( data === null ){ return null; }
    if( mobile ){ return <TodayMobile data={data} onLogout={props.onLogout}></TodayMobile>; }

    const mine = data.mine;

    return (
        <main className="market-main wide">
            <div className="date-line"><h1>오늘 · {data.date}</h1><span className="sub">{data.now} 기준 · 모든 값에 출처와 기준 시각 표시</span></div>

            {/* 1. 시장 값 6개 */}
            <div className="quotes">
                { data.quotes.map( ( row ) => {
                    return (
                        <div className="quote" key={row.name}>
                            <span className="name">{row.name} <span className="ex">예시</span></span>
                            <span className="value">{row.value}</span>
                            <span className={ "change " + row.color }>{row.change}</span>
                            <span className="mini">{row.source}</span>
                        </div>
                    );
                } ) }
            </div>

            <div className="two a">
                <div className="side">
                    {/* 2. 이슈 요약 */}
                    <section className="card">
                        <div className="card-head">
                            <h2>이슈 요약 · {data.round} 수집 <span className="ex">예시</span></h2>
                            <Link className="go" to="/market/issues">Top 20 전체 보기</Link>
                        </div>
                        <ol className="issue-list">
                            { data.issues.map( ( row ) => {
                                return (
                                    <li key={row.id}>
                                        <span className="issue-no">{row.no}</span>
                                        <span className="issue-text"><b>{row.title}</b><small>{row.sub}</small></span>
                                        <span className="issue-point">{row.score}점</span>
                                    </li>
                                );
                            } ) }
                        </ol>
                    </section>
                    {/* 3. 오늘 작업 */}
                    <section className="card pad jobs">
                        <div className="between"><h2>오늘 작업</h2><Link className="go" to="/market/admin">작업 기록</Link></div>
                        { data.jobs.map( ( row ) => {
                            return (
                                <div className="job-row" key={row.time + row.name}>
                                    <b>{row.time}</b><span>{row.name} <span className="gray">{row.server}</span></span><JobState>{row.state}</JobState>
                                </div>
                            );
                        } ) }
                        <span className="mini">수집과 채점은 서버1, 묶기와 AI 글은 서버4 · 돌 때마다 작업 기록에 한 줄씩 남음 · 예시</span>
                    </section>
                </div>
                <aside className="side">
                    {/* 4. 내 예측 */}
                    <section className="card pad mine">
                        <div className="between"><h2>내 예측</h2><span className="lock">09:00 잠금 · 47분 남음</span></div>
                        <dl>
                            <div><dt>코스피</dt><dd><span className={getColor( mine.kospi.direction )}>{mine.kospi.direction}</span> {mine.kospi.range}</dd></div>
                            <div><dt>코스닥</dt><dd><span className={getColor( mine.kosdaq.direction )}>{mine.kosdaq.direction}</span> {mine.kosdaq.range}</dd></div>
                            <div><dt>외국인</dt><dd>{mine.foreign}</dd></div>
                            <div><dt>확신도</dt><dd>{mine.confidence} / 5</dd></div>
                            <div><dt>업종 강세</dt><dd>{mine.strong.join( ", " )}</dd></div>
                            <div><dt>업종 약세</dt><dd>{mine.weak.join( ", " )}</dd></div>
                        </dl>
                        <Link className="go-btn" to="/market/predict">예측 이어서 쓰기</Link>
                    </section>
                    {/* 5. 최근 점수 */}
                    <section className="card pad">
                        <div className="between"><h2>최근 점수</h2><Link className="go" to="/market/review">리뷰</Link></div>
                        <div className="scores">
                            { data.scores.map( ( row ) => {
                                return <div key={row.date}><span>{row.date}</span><b className={ row.value === "채점 전" ? "flat" : "" }>{row.value}</b></div>;
                            } ) }
                        </div>
                        <span className="mini">다음 거래일 ECOS·KRX 값으로 자동 채점 · 예시</span>
                    </section>
                </aside>
            </div>
        </main>
    );
}
