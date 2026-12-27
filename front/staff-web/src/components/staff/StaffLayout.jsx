import { useEffect , useState } from "react";
import { Link , NavLink , Outlet } from "react-router-dom";
import { SERVER_EVIDENCE } from "../../api/staffApi";
import { read } from "../../api/marketApi";
import RulePanel from "./RulePanel";

// 왼쪽 메뉴 ( to 가 비어 있으면 아직 화면이 없는 메뉴 , count : 건수 , color : 건수 색 )
const menus = {
    "사원" : {
        work : [
            { name : "내 업무" , to : "/" } ,
            { name : "이상거래 알림" , to : "/alerts" , count : "6건" } ,
            SERVER_EVIDENCE ? { name : "소명서류" , to : "/evidence" }
                : { name : "소명서류" , to : "/evidence/CA-20261126-0007" , count : "1건" , color : "blue" } ,
            ...(SERVER_EVIDENCE ? [] : [{ name : "보고서" , to : "/reports/RP-20261126-0014" }])
        ] ,
        safe : [
            { name : "계좌 동결 · 해제" , to : "/freeze" } ,
            { name : "거래내역 조회" , to : "/ledger" }
        ]
    } ,
    "팀장" : {
        work : [
            SERVER_EVIDENCE ? { name : "결재 대기", to : "/approvals" } : { name : "상신 알림" , to : "/approvals" , count : "1건" , color : "green" } ,
            { name : "이상거래 알림" , to : "/alerts" } ,
            { name : "보고서 조회" , to : "" }
        ] ,
        safe : [
            { name : "동결 승인" , to : "" } ,
            { name : "거래내역 조회" , to : "/ledger" } ,
            { name : "등록 PC · 접속 기록" , to : "/pcs" }
        ]
    }
};

// 메뉴 한 줄
function MenuItem( props ){
    const { name , to , count , color } = props.menu;
    const number = count ? <em className={color}>{count}</em> : null;
    // 화면이 아직 없는 메뉴는 누를 수 없게 글자만 보여 준다
    if( to === "" ){ return <span className="no-page">{name}{number}</span>; }
    return <NavLink to={to} end={ to === "/" } className={ ( { isActive } ) => { return isActive ? "on" : ""; } }>{name}{number}</NavLink>;
}

// 머리글 + 왼쪽 메뉴 + 본문( Outlet )
export default function StaffLayout( props ){
    const user = props.user;
    // 12-22 시황에 초대된 직원인지 ( 초대됐으면 머리글에 시황 터미널 버튼 , 아니면 서버1 이 403 ==>> 버튼 없음 )
    const [ market , setMarket ] = useState( false );
    useEffect( ( ) => {
        const 조회 = async ( ) => {
            try{ await read( "me" ); setMarket( true ); }
            catch{ setMarket( false ); }
        };
        조회( );
    } , [ ] );
    const menu = SERVER_EVIDENCE ? {
        work: user.role === "팀장" ? [{ name: "상신 알림", to: "/approvals" }]
            : [
                { name: "내 업무", to: "/" },
                { name: "이상거래 알림", to: "/alerts" },
                { name: "소명서류", to: "/evidence" },
            ],
        safe: menus[user.role].safe.filter(row => row.to && row.to !== "/freeze"),
    } : menus[user.role];

    return (
        <div className="staff">
            <header className="staff-head">
                <span className="logo"><img src="/fink-logo.png" alt="Fink!" /><span>업무포털</span></span>
                <span className="server-tag">직원 웹 · 서버1</span>
                <span className="fill"></span>
                { user.role === "팀장" ? <span className="role-tag">팀장</span> : null }
                { market ? <Link className="market-link" to="/market">시황 터미널</Link> : null }
                <span className="me">{user.name} {user.role}{ user.team ? " · " + user.team : "" }</span>
                <button type="button" className="logout" onClick={props.onLogout}>로그아웃</button>
            </header>
            <div className="staff-body">
                <nav className="staff-menu" aria-label="업무 메뉴">
                    <small>여신</small>
                    <MenuItem menu={{name:'마이너스통장 관리',to:'/credit'}} />
                    { menu.work.map( ( row ) => { return <MenuItem key={row.name} menu={row}></MenuItem>; } ) }
                    <small>계좌 · 보안</small>
                    { menu.safe.map( ( row ) => { return <MenuItem key={row.name} menu={row}></MenuItem>; } ) }
                </nav>
                <main className="staff-main">
                    {/* 여기에 주소에 맞는 화면이 표시됨 */}
                    <Outlet></Outlet>
                </main>
            </div>
            {/* 어느 화면에서나 여는 업무 도우미 옆 창 */}
            <RulePanel></RulePanel>
        </div>
    );
}
