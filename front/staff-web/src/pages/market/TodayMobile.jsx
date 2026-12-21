import { useState } from "react";
import { Link , NavLink } from "react-router-dom";
import { EXAMPLE } from "../../api/marketApi";

// T7 오늘 ( 휴대폰 , 화면에 보일 값은 Today.jsx 가 서버 값으로 만들어 넘긴다 )
export default function TodayMobile( props ){

    const data = props.data;
    const mine = data.mine;
    const [ more , setMore ] = useState( false );   // 더보기를 눌렀는지

    // 예시 표시 : 예시 상태에서만 서버 값 옆에 붙인다
    const ex = EXAMPLE ? <span className="ex">예시</span> : null;

    // 장 상태 ( 09:00 개장 , 15:30 마감 , 거래일이 아니면 휴장 )
    const minutes = Number( data.now.substring( 0 , 2 ) ) * 60 + Number( data.now.substring( 3 , 5 ) );
    let market = { name : "close" , text : "장 마감" };
    if( !data.tradeDay ){ market = { name : "close" , text : "휴장" }; }
    else if( minutes < 540 ){ market = { name : "before" , text : "장 전 · 개장 " + ( 540 - minutes ) + "분 전" }; }
    else if( minutes < 930 ){ market = { name : "open" , text : "장중" }; }

    // 아래 메뉴 한 칸의 class
    const getClass = ( { isActive } ) => { return isActive ? "on" : ""; }

    return (
        <div className="phone">
            <header className="phone-head">
                <span className="logo"><img src="/fink-logo.png" alt="Fink!" /><span>시황 터미널</span></span>
                <span className={ "badge " + market.name }>{market.text}</span>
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
                    <div className="between"><h2>내 예측</h2>{ data.lock ? <span className="lock-text">{data.lock.replace( " 남음" , "" )}</span> : null }</div>
                    { mine === null ? <p className="gray">아직 제출한 예측이 없습니다.</p>
                        : <p>코스피 {mine.kospi.direction} {mine.kospi.range} · 코스닥 {mine.kosdaq.direction} {mine.kosdaq.range} · 근거 이슈 {mine.basisCount}개</p> }
                    <Link className="go-btn" to="/market/predict">{ mine === null ? "예측 쓰기" : "예측 이어서 쓰기" }</Link>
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
