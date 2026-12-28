import { useEffect , useState } from "react";
import { useLocation , useNavigate } from "react-router-dom";
import { demoLogin , findDemos , findPc , login } from "../../api/staffApi";
import { errorText } from "../../api/client";
import AppDownload from "../../components/staff/AppDownload";
import LoginFrame from "../../components/staff/LoginFrame";
import PcState from "../../components/staff/PcState";

// S1 직원 로그인 ( 등록 PC )
export default function Login( props ){

    const navigate = useNavigate( );
    const location = useLocation( );
    const [ employeeNo , setEmployeeNo ] = useState( "" );
    const [ password , setPassword ] = useState( "" );
    const [ error , setError ] = useState( location.state?.message || "" );   // 인증 화면에서 돌아왔으면 그 안내
    const [ sending , setSending ] = useState( false );                         // 서버에 묻는 중 ( 버튼 연타 막기 )

    const [ pc , setPc ] = useState( { name : null , state : "확인 중" } );    // 이 PC 이름과 상태
    const [ demos , setDemos ] = useState( [ ] );                               // 체험 버튼 목록 ( 서버1 이 꺼 두었으면 빈 목록 )

    // 화면을 열 때 한 번 : 이 PC 상태 묻기 ( 보여 주기만 하고 , 로그인을 막는 일은 서버1 이 한다 )
    useEffect( ( ) => {
        const 조회 = async ( ) => {
            try { setPc( await findPc( ) ); }
            catch { setPc( { name : null , state : "확인 실패" } ); }
        };
        조회( );
    } , [ ] );

    // 화면을 열 때 한 번 : 체험 계정 버튼 목록 묻기 ( 못 받으면 버튼 없이 일반 로그인만 )
    useEffect( ( ) => {
        const 조회 = async ( ) => {
            try { setDemos( await findDemos( ) ); }
            catch { setDemos( [ ] ); }
        };
        조회( );
    } , [ ] );

    // 체험 계정으로 바로 로그인 ( 사번 · 비밀번호 · 문자 인증 없이 )
    const onDemo = async ( employeeNo ) => {
        setError( "" );
        setSending( true );
        try {
            const staff = await demoLogin( employeeNo );   // { name , role } , 토큰은 쿠키에 이미 있다
            props.onLogin( { employeeNo , ...staff } );
        } catch( err ){
            setError( errorText( err ) );
            setSending( false );
        }
    }

    // 다음 · 문자 인증
    const onSubmit = async ( e ) => {
        e.preventDefault( );   // form 이 화면을 새로 여는 것을 막는다
        // 1. 빈칸 확인
        if( employeeNo === "" || password === "" ){
            setError( "사번과 비밀번호를 입력하세요." );
            return;
        }
        // 2. 서버1 에 확인 ( 틀린 비번 401 , 잠김 423 , 30초 안 다시 429 , 문자 실패 502 는 서버 문구를 띄운다 )
        setSending( true );
        try {
            const sent = await login( employeeNo , password );   // { phone : 가린 번호 , seconds : 180 , staff : null }
            // 체험 계정이면 문자 없이 로그인이 끝났다 ( staff = { name , role } , 토큰은 쿠키에 이미 있다 )
            if( sent.staff ){
                props.onLogin( { employeeNo , ...sent.staff } );
                return;
            }
            // 3. 맞으면 문자 인증 화면으로 ( 사번 · 받는 번호 · 남은 시간 · PC 이름 · 가려던 주소를 넘긴다 )
            navigate( "/login/otp" , { state : { employeeNo , phone : sent.phone , seconds : sent.seconds , pcName : pc.name , from : location.state?.from } } );
        } catch( err ){
            setError( errorText( err ) );
        } finally {
            setSending( false );
        }
    }

    return (
        <LoginFrame note={ <>등록된 회사 PC에서만 로그인할 수 있습니다.<br />로그인할 때마다 문자 본인인증을 하고, 접속 기록을 남깁니다.</> } onSubmit={onSubmit} side={ <AppDownload></AppDownload> }>
            <h1 className="first">직원 로그인</h1>
            <PcState pc={pc}></PcState>
            <label className="field"><span>사번</span>
                <input className="input num" value={employeeNo} inputMode="numeric" autoComplete="username"
                    onChange={ ( e ) => { setEmployeeNo( e.target.value ); } } /></label>
            <label className="field"><span>비밀번호</span>
                <input className="input" type="password" value={password} autoComplete="current-password"
                    onChange={ ( e ) => { setPassword( e.target.value ); } } /></label>
            { error ? <p className="error">{error}</p> : null }
            <button type="submit" className="btn next" disabled={sending}>{ sending ? "확인 중…" : "다음 · 문자 인증" }</button>
            { demos.length > 0 ? (
                <div className="demo">
                    <b>체험 로그인</b>
                    <p>기업 담당자용입니다. 사번과 문자 인증 없이 바로 들어갑니다.</p>
                    <div className="two-btn same">
                        { demos.map( ( demo ) => (
                            <button type="button" className="btn" key={demo.employeeNo} disabled={sending}
                                onClick={ ( ) => { onDemo( demo.employeeNo ); } }>{demo.role}으로 로그인</button>
                        ) ) }
                    </div>
                </div>
            ) : null }
        </LoginFrame>
    );
}
