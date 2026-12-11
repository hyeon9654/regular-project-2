import { useState } from "react";
import { Link , NavLink } from "react-router-dom";
import { EXAMPLE } from "../../api/client";

// T7 오늘 ( 휴대폰 , 화면에 보일 값은 Today.jsx 가 서버 값으로 만들어 넘긴다 )
export default function TodayMobile( props ){

    const data = props.data;
    const mine = data.mine;
    const [ more , setMore ] = useState( false );   // 더보기를 눌렀는지

    // 예시 표시 : 서버 값은 예시 상태에서만 붙이고 , 내 예측은 아직 예시라서 서버 값과 함께 볼 때 붙인다 ( 예시 상태에서는 원본처럼 )
    const ex = EXAMPLE ? <span className="ex">예시</span> : null;
    const notYet = EXAMPLE ? null : <span className="ex">예시</span>;

    // 아래 메뉴 한 칸의 class
    const getClass = ( { isActive } ) => { return isActive ? "on" : ""; }

    return (
        <div className="phone">
            <header className="phone-head">
                <span className="logo"><img src="/fink-logo.png" alt="Fink!" /><span>시황 터미널</span></span>
                <span className="badge before">장 전 · 개장 47분 전</span>
            </header>
            <main className="phone-main">
                <div className="between base"><h1>오늘 · {data.date}</h1><span className="tiny">{data.now} 기준</span></div>
                {/* 휴대폰에는 앞의 4개만 */}
                <div className="phone-quotes">
                    { data.quotes.slice( 0 , 4 ).map( ( row ) => {
                        return (
                            <div className="quote" key={row.name}>
                                <span className="name">{row.name} {ex}</span>
                                <span className="value">{row.value.replace( "억 원" , "억" )}</span>
                                <span className={ "change " + row.color }>{row.change}</span>
                                <span className="mini">{row.source}</span>
                            </div>
                        );
                    } ) }
                </div>
                <section className="card pad">
                    <div className="between"><h2>내 예측 {notYet}</h2><span className="lock-text">09:00 잠금 · 47분</span></div>
                    <p>코스피 {mine.kospi.direction} {mine.kospi.range} · 코스닥 {mine.kosdaq.direction} {mine.kosdaq.range} · 근거 이슈 {mine.basisCount}개</p>
                    <Link className="go-btn" to="/market/predict">예측 이어서 쓰기</Link>
                </section>
                <section className="card phone-issues">
                    <div className="between"><h2>이슈 Top 3{ data.round ? " · " + data.round : "" }</h2><Link className="go" to="/market/issues">전체</Link></div>
                    { data.issues.length === 0 ? <div><span className="gray">묶은 이슈가 없습니다.</span></div> : null }
                    { data.issues.slice( 0 , 3 ).map( ( row ) => {
                        return <div key={row.id}><span className="issue-no">{row.no}</span><span className="title">{row.title}</span><span className="issue-point">{row.score}</span></div>;
                    } ) }
                </section>
            </main>
            {/* 더보기를 누르면 남은 메뉴 두 개와 로그아웃 ( 휴대폰 머리글에는 자리가 없어서 여기에 둔다 , 원본 화면에는 없어서 더했다 ) */}
            { more ? (
                <div className="phone-more">
                    <Link to="/market/ai">AI 도우미</Link>
                    <Link to="/market/admin">관리</Link>
                    <button type="button" className="logout" onClick={props.onLogout}>로그아웃</button>
                </div>
            ) : null }
            <nav className="phone-nav" aria-label="하단 메뉴">
                <NavLink to="/market" end className={getClass}>오늘</NavLink>
                <NavLink to="/market/issues" className={getClass}>이슈</NavLink>
                <NavLink to="/market/predict" className={getClass}>예측</NavLink>
                <NavLink to="/market/review" className={getClass}>리뷰</NavLink>
                <button type="button" onClick={ ( ) => { setMore( !more ); } }>더보기</button>
            </nav>
        </div>
    );
}
