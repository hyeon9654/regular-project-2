import { useEffect , useState } from "react";
import { Link , useNavigate } from "react-router-dom";
import { addPc , findPc , sendPcCode } from "../../api/staffApi";
import { errorCode , errorText } from "../../api/client";
import LoginFrame from "../../components/staff/LoginFrame";
import PcState from "../../components/staff/PcState";
import { InfoList } from "../../components/staff/Info";
import { toMinute } from "../../utils/time";

// 이 PC 등록 ( 로그인 전 , 팀장이 새 PC 앞에서 사번 · 비번 · 문자로 등록한다. 등록만 하고 로그인은 되지 않는다 )
export default function PcRegister( ){

    const navigate = useNavigate( );
    const [ pc , setPc ] = useState( { name : null , state : "확인 중" } );   // 이 PC 이름과 상태
    const [ employeeNo , setEmployeeNo ] = useState( "" );
    const [ password , setPassword ] = useState( "" );
    const [ sent , setSent ] = useState( null );          // 문자를 보냈으면 { phone , seconds } , 아직이면 null ( 1단계 )
    const [ left , setLeft ] = useState( 0 );             // 인증번호 남은 시간 ( 초 )
    const [ code , setCode ] = useState( "" );
    const [ error , setError ] = useState( "" );
    const [ sending , setSending ] = useState( false );   // 서버에 묻는 중 ( 버튼 연타 막기 )

    // 화면을 열 때 한 번 : 이 PC 상태 묻기
    useEffect( ( ) => {
        const 조회 = async ( ) => {
            try { setPc( await findPc( ) ); }
            catch { setPc( { name : null , state : "확인 실패" } ); }
        };
        조회( );
    } , [ ] );

    // 문자를 보낸 뒤 1초마다 남은 시간 줄이기
    useEffect( ( ) => {
        if( sent === null ){ return; }
        const timer = setInterval( ( ) => { setLeft( ( old ) => { return old > 0 ? old - 1 : 0; } ); } , 1000 );
        return ( ) => { clearInterval( timer ); }   // 1단계로 돌아가거나 화면이 사라지면 멈춘다
    } , [ sent ] );

    // 1단계로 돌아가기 ( 비번부터 다시 해야 서버1 이 문자를 보낸다 )
    const goFirst = ( message ) => {
        setSent( null );
        setPassword( "" );
        setCode( "" );
        setError( message );
    }

    // 1단계 : 팀장 사번 · 비번 확인 → 문자
    const onSendCode = async ( e ) => {
        e.preventDefault( );
        if( employeeNo === "" || password === "" ){ setError( "사번과 비밀번호를 입력하세요." ); return; }
        setSending( true );
        try {
            const response = await sendPcCode( employeeNo , password );
            setLeft( response.seconds );
            setSent( response );
            setPassword( "" );   // 다 쓴 비밀번호는 화면에 남기지 않는다
            setError( "" );
        } catch( err ){
            setError( errorText( err ) );
        } finally {
            setSending( false );
        }
    }

    // 2단계 : 인증번호 확인 → 이 PC 등록
    const onAdd = async ( e ) => {
        e.preventDefault( );
        if( left === 0 ){ setError( "시간이 지났습니다. 다시 받기를 누르세요." ); return; }
        if( code.length !== 6 ){ setError( "인증번호 6자리를 입력하세요." ); return; }
        setSending( true );
        try {
            const added = await addPc( employeeNo , code );   // { name , state : "등록" }
            navigate( "/login" , { replace : true , state : { done : added.name + " 등록을 마쳤습니다. 이제 로그인할 수 있습니다." } } );
        } catch( err ){
            const what = errorCode( err );
            // 번호만 틀렸거나 서버가 답하지 않았으면 이 단계에서 다시 , 나머지( 팀장 아님 , 이미 등록 , 5번 틀림 ... )는 번호가 사라져서 처음부터
            if( what === "CODE_WRONG" || what === "" ){
                setCode( "" );
                setError( errorText( err ) );
            } else {
                goFirst( errorText( err ) );
            }
        } finally {
            setSending( false );
        }
    }

    const canAdd = pc.state === "미등록" || pc.state === "해지";
    const note = <>PC 등록은 팀장만 할 수 있고, 누가 등록했는지 감사 로그에 남습니다.<br />등록한 뒤에는 로그인 화면에서 따로 로그인합니다.</>;

    // 2단계 화면
    if( sent !== null ){
        return (
            <LoginFrame note={note} onSubmit={onAdd}>
                <span className="step">2단계 · 문자 본인인증</span>
                <h1>이 PC 등록</h1>
                <InfoList rows={ [ [ "등록할 PC" , pc.name ] , [ "팀장 사번" , employeeNo ] , [ "받는 번호" , sent.phone ] ] }></InfoList>
                <label className="field"><span>인증번호 6자리</span>
                    <input className="input num code" value={code} inputMode="numeric" maxLength="6" autoComplete="one-time-code"
                        onChange={ ( e ) => { setCode( e.target.value.replace( /\D/g , "" ) ); } } /></label>
                <div className="row left"><b className="num">{toMinute( left )} 남음</b>
                    <button type="button" onClick={ ( ) => { goFirst( "비밀번호를 다시 입력하면 새 인증번호를 보냅니다." ); } }>다시 받기</button></div>
                { error ? <p className="error">{error}</p> : null }
                <button type="submit" className="btn" disabled={sending}>{ sending ? "등록 중…" : "인증하고 이 PC 등록" }</button>
                <Link className="again" to="/login">로그인 화면으로</Link>
            </LoginFrame>
        );
    }

    // 1단계 화면
    return (
        <LoginFrame note={note} onSubmit={onSendCode}>
            <span className="step">1단계 · 팀장 확인</span>
            <h1>이 PC 등록</h1>
            <PcState pc={pc}></PcState>
            { pc.state === "인증서 없음" ? <p className="gray pc-help">이 PC에 회사 인증서를 먼저 설치한 뒤 브라우저를 다시 여세요.</p> : null }
            <label className="field"><span>팀장 사번</span>
                <input className="input num" value={employeeNo} inputMode="numeric" autoComplete="off" disabled={!canAdd}
                    onChange={ ( e ) => { setEmployeeNo( e.target.value ); } } /></label>
            <label className="field"><span>비밀번호</span>
                <input className="input" type="password" value={password} autoComplete="off" disabled={!canAdd}
                    onChange={ ( e ) => { setPassword( e.target.value ); } } /></label>
            { error ? <p className="error">{error}</p> : null }
            <button type="submit" className="btn next" disabled={ sending || !canAdd }>{ sending ? "확인 중…" : "다음 · 문자 인증" }</button>
            <Link className="again" to="/login">로그인 화면으로</Link>
        </LoginFrame>
    );
}
