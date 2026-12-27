import { useEffect , useState } from "react";
import { Navigate , Route , Routes , useLocation , useParams , useSearchParams } from "react-router-dom";
import { getCsrf } from "./api/client";
import { loadUser , logout , saveUser , SERVER_EVIDENCE } from "./api/staffApi";
import StaffLayout from "./components/staff/StaffLayout";
import CreditDesk from "./pages/staff/credit/CreditDesk";
import MarketLayout from "./components/market/MarketLayout";
// 직원 업무 12화면
import Login from "./pages/staff/Login";
import LoginOtp from "./pages/staff/LoginOtp";
import Dashboard from "./pages/staff/Dashboard";
import LeaderDashboard from "./pages/staff/LeaderDashboard";
import AlertList from "./pages/staff/AlertList";
import AlertDetail from "./pages/staff/AlertDetail";
import EvidenceReview from "./pages/staff/EvidenceReview";
import EvidenceList from "./pages/staff/explanation/EvidenceList";
import SubmittedEvidence from "./pages/staff/explanation/SubmittedEvidence";
import ReportWrite from "./pages/staff/ReportWrite";
import SubmitList from "./pages/staff/SubmitList";
import Approval from "./pages/staff/Approval";
import ReportHistory from "./pages/staff/ReportHistory";
import { riskReviewGroups } from "./utils/riskReview";
import FreezeRequest from "./pages/staff/FreezeRequest";
import LedgerList from "./pages/staff/LedgerList";
import PcAndAccess from "./pages/staff/PcAndAccess";
// 시황 8화면 ( 오늘과 예측은 휴대폰 화면이 따로 있다 )
import Today from "./pages/market/Today";
import IssueTop from "./pages/market/IssueTop";
import Prediction from "./pages/market/Prediction";
import Assistant from "./pages/market/Assistant";
import Review from "./pages/market/Review";
import Admin from "./pages/market/Admin";

// 로그인하지 않았으면 로그인 화면으로 ( 가려던 주소를 ? 뒤 조건까지 함께 넘긴다 )
function NeedLogin( ){
    const location = useLocation( );
    return <Navigate to="/login" replace state={ { from : location.pathname + location.search } }></Navigate>;
}

// 로그인이 끝나면 가려던 주소로 ( 없으면 처음 화면 )
function AfterLogin( ){
    const location = useLocation( );
    return <Navigate to={ location.state?.from || "/" } replace></Navigate>;
}

function ReviewRedirect() {
    const { caseNo } = useParams();
    const [params] = useSearchParams();
    const selected = caseNo || params.get("caseNo");
    return <Navigate to={selected ? "/evidence/" + encodeURIComponent(selected) : "/evidence"} replace />;
}

export default function App( ){

    // 로그인한 직원 ( 없으면 null )
    const [ user , setUser ] = useState( loadUser( ) );

    // 앱을 켤 때 한 번 : 서버1 에서 XSRF-TOKEN 쿠키 받기
    useEffect( ( ) => { getCsrf( ).catch(() => {}); } , [ ] );

    // 로그인 : 직원을 기억한다 ( user 가 바뀌면 아래 2번 경로에서 AfterLogin 이 화면을 옮긴다 )
    const onLogin = ( newUser ) => {
        saveUser( newUser );
        setUser( newUser );
    }
    // 로그아웃 : 화면에 남은 값이 없도록 앱을 새로 연다
    const onLogout = async ( ) => {
        await logout( );
        window.location.replace( "/login" );
    }

    // 1. 로그인 전
    if( user === null ){
        return (
            <Routes>
                <Route path="/login" element={ <Login onLogin={onLogin}></Login> }></Route>
                <Route path="/login/otp" element={ <LoginOtp onLogin={onLogin}></LoginOtp> }></Route>
                <Route path="*" element={ <NeedLogin></NeedLogin> }></Route>
            </Routes>
        );
    }

    // 2. 로그인 뒤 ( 실제 권한은 서버1 이 확인하고 , 여기서는 메뉴와 주소만 나눈다 )
    const leader = user.role === "팀장";
    return (
        <Routes>
            {/* 이상거래 업무 */}
            <Route element={ <StaffLayout user={user} onLogout={onLogout}></StaffLayout> }>
                <Route path="/credit" element={<CreditDesk user={user}/>} />
                <Route path="/" element={leader ? <LeaderDashboard user={user} />
                    : SERVER_EVIDENCE ? <SubmittedEvidence view="dashboard" /> : <Dashboard />} />
                <Route path="/alerts" element={SERVER_EVIDENCE
                    ? leader ? <Navigate to="/approvals" replace /> : <SubmittedEvidence view="alerts" />
                    : <AlertList user={user} />} />
                <Route path="/alerts/:caseNo" element={SERVER_EVIDENCE
                    ? leader ? <Navigate to="/approvals" replace /> : <SubmittedEvidence view="alerts" />
                    : <AlertDetail user={user} />} />
                {!leader && riskReviewGroups.map(group => (
                    <Route key={group.path} path={SERVER_EVIDENCE ? group.path + "/:caseNo?" : group.path} element={SERVER_EVIDENCE
                        ? <SubmittedEvidence key={group.path} riskGroup={group} />
                        : <AlertList user={user} riskGroup={group} />} />
                ))}
                {!leader && <Route path="/evidence" element={<EvidenceList />} />}
                {SERVER_EVIDENCE && !leader && <Route path="/evidence/:caseNo" element={<SubmittedEvidence />} />}
                {!SERVER_EVIDENCE && <Route path="/evidence/:caseNo" element={<EvidenceReview user={user} />} />}
                <Route path="/ledger" element={ <LedgerList></LedgerList> }></Route>
                {leader
                    ? <Route path="/received-submissions/:reportId?" element={<ReportHistory leader />} />
                    : <Route path="/my-submissions/:reportId?" element={<ReportHistory />} />}
                {/* 사원만 */}
                { !leader && <Route path="/reports/:reportNo" element={SERVER_EVIDENCE ? <ReviewRedirect /> : <ReportWrite user={user} />} /> }
                { !leader && <Route path="/freeze" element={SERVER_EVIDENCE ? <ReviewRedirect /> : <FreezeRequest />} /> }
                {/* 팀장만 */}
                { leader ? <Route path="/approvals" element={ SERVER_EVIDENCE ? <SubmittedEvidence leader /> : <SubmitList user={user} /> }></Route> : null }
                { leader && SERVER_EVIDENCE && <Route path="/approvals/:caseNo" element={<SubmittedEvidence leader />} /> }
                { leader && !SERVER_EVIDENCE && <Route path="/approvals/:reportNo" element={<Approval user={user} />} /> }
                { leader ? <Route path="/pcs" element={ <PcAndAccess></PcAndAccess> }></Route> : null }
            </Route>
            {/* 시황 터미널 */}
            <Route path="/market" element={ <MarketLayout user={user} onLogout={onLogout}></MarketLayout> }>
                <Route index element={ <Today onLogout={onLogout}></Today> }></Route>
                <Route path="issues" element={ <IssueTop></IssueTop> }></Route>
                <Route path="predict" element={ <Prediction></Prediction> }></Route>
                <Route path="ai" element={ <Assistant></Assistant> }></Route>
                <Route path="review" element={ <Review></Review> }></Route>
                <Route path="admin" element={ <Admin></Admin> }></Route>
            </Route>
            <Route path="/login/*" element={ <AfterLogin></AfterLogin> }></Route>
            {/* 없는 주소는 처음 화면으로 */}
            <Route path="*" element={ <Navigate to="/" replace></Navigate> }></Route>
        </Routes>
    );
}
