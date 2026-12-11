import { NavLink , Outlet , useLocation } from "react-router-dom";
import { getClock } from "../../api/marketApi";
import useMobile from "../../hooks/useMobile";

const menus = [
    { name : "오늘" , to : "/market" } ,
    { name : "이슈" , to : "/market/issues" } ,
    { name : "예측" , to : "/market/predict" } ,
    { name : "AI 도우미" , to : "/market/ai" } ,
    { name : "리뷰" , to : "/market/review" } ,
    { name : "관리" , to : "/market/admin" }
];

// 휴대폰 화면이 따로 있는 주소
const mobilePaths = [ "/market" , "/market/predict" ];

// 지금 시각으로 장 상태 글 만들기 ( 09:00 개장 , 15:30 마감 )
const getMarketState = ( clock ) => {
    const part = clock.split( ":" );
    const now = Number( part[0] ) * 60 + Number( part[1] ) + Number( part[2] || 0 ) / 60;
    if( now < 540 ){ return { name : "before" , text : "장 전 · 개장까지 " + Math.floor( 540 - now ) + "분" }; }
    if( now < 930 ){ return { name : "open" , text : "장중 · " + part[0] + ":" + part[1] }; }
    return { name : "close" , text : "장 마감 · " + part[0] + ":" + part[1] };
}

// 머리글 + 메뉴 + 본문( Outlet )
export default function MarketLayout( props ){
    const location = useLocation( );
    const mobile = useMobile( );

    // 1. 휴대폰이면 머리글과 메뉴를 휴대폰 화면이 직접 그린다
    if( mobile && mobilePaths.includes( location.pathname ) ){ return <Outlet></Outlet>; }

    // 2. PC 화면
    let state = getMarketState( getClock( location.pathname ) );
    if( location.pathname === "/market/admin" ){ state = { name : "admin" , text : "관리자" }; }

    return (
        <div className="market">
            <header className="market-head">
                <span className="logo"><img src="/fink-logo.png" alt="Fink!" /><span>시황 터미널</span></span>
                <span className="where">직원 웹 · 서버1 · 초대제</span>
                <span className={ "badge " + state.name }>{state.text}</span>
                <span className="fill"></span>
                <span className="me">{props.user.name}</span>
                <button type="button" className="logout" onClick={props.onLogout}>로그아웃</button>
            </header>
            <nav className="market-menu" aria-label="시황 터미널 메뉴">
                { menus.map( ( menu ) => {
                    return <NavLink key={menu.to} to={menu.to} end className={ ( { isActive } ) => { return isActive ? "on" : ""; } }>{menu.name}</NavLink>;
                } ) }
            </nav>
            {/* 여기에 주소에 맞는 화면이 표시됨 */}
            <Outlet></Outlet>
        </div>
    );
}
