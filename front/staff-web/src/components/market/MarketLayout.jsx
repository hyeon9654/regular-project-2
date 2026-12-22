import { useEffect , useState } from "react";
import { Link , NavLink , Outlet , useLocation } from "react-router-dom";
import { getClock , read } from "../../api/marketApi";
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
    // 12-22 시황에 초대된 직원인지 ( null : 확인 중 , 서버1 이 403 이면 false , 서버가 꺼져 있는 등 다른 오류는 화면마다 처리하게 true )
    const [ invited , setInvited ] = useState( null );
    // 초대를 부탁할 시황 관리자 "이름 ( 사번 )" ( 403 답에 함께 온다 )
    const [ admins , setAdmins ] = useState( [ ] );
    useEffect( ( ) => {
        const 조회 = async ( ) => {
            try{
                await read( "me" );
                setInvited( true );
            }catch( e ){
                const forbidden = e.response && e.response.status === 403;
                if( forbidden && e.response.data && e.response.data.admins ){ setAdmins( e.response.data.admins ); }
                setInvited( !forbidden );
            }
        };
        조회( );
    } , [ ] );

    // 0. 초대 확인 전에는 그리지 않고 , 초대되지 않은 직원은 안내만 ( 주소로 바로 들어와도 같다 )
    if( invited === null ){ return null; }
    if( invited === false ){
        return (
            <div className="market">
                <header className="market-head">
                    <span className="logo"><img src="/fink-logo.png" alt="Fink!" /><span>시황 터미널</span></span>
                    <span className="where">직원 웹 · 서버1 · 초대제</span>
                    <span className="fill"></span>
                    <Link className="portal" to="/">업무 포털</Link>
                    <button type="button" className="logout" onClick={props.onLogout}>로그아웃</button>
                </header>
                <main className="market-main">
                    <div className="head-line"><div><h1>시황 터미널</h1><span className="sub">시황 터미널은 초대된 직원만 쓸 수 있습니다.</span></div></div>
                    <section className="card pad no-invite">
                        <h2>시황 관리자에게 초대를 요청해 주세요</h2>
                        { admins.length === 0 ? <p>시황 관리자에게 초대를 요청해 주세요.</p> : (
                            <ul>{ admins.map( ( name ) => { return <li key={name}>{name}</li>; } ) }</ul>
                        ) }
                        <p className="gray">초대되면 업무 포털 머리글에 시황 터미널 버튼이 보입니다.</p>
                        <Link className="go-btn" to="/">업무 포털로 돌아가기</Link>
                    </section>
                </main>
            </div>
        );
    }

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
                <Link className="portal" to="/">업무 포털</Link>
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
