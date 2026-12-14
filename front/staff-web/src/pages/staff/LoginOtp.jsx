import { useEffect , useState } from "react";
import { Link , Navigate , useLocation , useNavigate } from "react-router-dom";
import { checkOtp } from "../../api/staffApi";
import { errorCode , errorText } from "../../api/client";
import LoginFrame from "../../components/staff/LoginFrame";
import { InfoList } from "../../components/staff/Info";
import { pc } from "../../data/staffData";
import { toMinute } from "../../utils/time";

const TRY = 5;       // 5번까지 입력 ( 서버1 도 5번째에 인증번호를 지운다 )

// 이 에러가 오면 인증번호를 더 넣어도 소용없다 → 사번 · 비번부터 다시
//   TOO_MANY_FAILS : 5번 틀림 , CODE_NOT_FOUND : 3분 지남 , PASSWORD_NOT_DONE : 비번 통과 5분 지남
const START_AGAIN = [ "TOO_MANY_FAILS" , "CODE_NOT_FOUND" , "PASSWORD_NOT_DONE" ];

// S2 본인인증 ( 로그인 2단계 )
export default function LoginOtp( props ){

    const location = useLocation( );
    const navigate = useNavigate( );
    const [ code , setCode ] = useState( "" );
    const [ left , setLeft ] = useState( location.state?.seconds || 180 );   // 서버1 이 알려 준 남은 시간
    const [ tries , setTries ] = useState( TRY );
    const [ error , setError ] = useState( "" );
    const [ sending , setSending ] = useState( false );                      // 서버에 묻는 중 ( 버튼 연타 막기 )

    // 1초마다 남은 시간 줄이기
    useEffect( ( ) => {
        const timer = setInterval( ( ) => { setLeft( ( old ) => { return old > 0 ? old - 1 : 0; } ); } , 1000 );
        return ( ) => { clearInterval( timer ); }   // 화면이 사라지면 멈춘다
    } , [ ] );

    // 사번 확인을 거치지 않고 들어왔으면 처음으로
    if( !location.state ){ return <Navigate to="/login" replace></Navigate>; }
    const { employeeNo , phone , from } = location.state;

    // 사번 · 비번 화면으로 돌아가기 ( 다시 받기도 비번 확인부터 해야 서버1 이 문자를 보낸다 )
    const goBack = ( message ) => {
        navigate( "/login" , { replace : true , state : { from , message } } );
    }

    // 인증하고 로그인
    const onSubmit = async ( e ) => {
        e.preventDefault( );
        // 1. 시간과 자릿수 확인
        if( left === 0 ){ setError( "시간이 지났습니다. 다시 받기를 누르세요." ); return; }
        if( tries === 0 ){ setError( "5번 모두 틀렸습니다. 다시 받기를 누르세요." ); return; }
        if( code.length !== 6 ){ setError( "인증번호 6자리를 입력하세요." ); return; }
        // 2. 서버1 에 확인 ( 맞으면 accessToken 쿠키가 브라우저에 저장된다 )
        setSending( true );
        try {
            const me = await checkOtp( employeeNo , code );   // { name , role }
            // 3. 로그인 끝 ( 비밀 값은 기억하지 않는다 , 토큰은 HttpOnly 쿠키에만 있다 )
            props.onLogin( { employeeNo , ...me } );
        } catch( err ){
            const what = errorCode( err );
            if( START_AGAIN.includes( what ) ){
                goBack( errorText( err ) );   // 인증번호가 사라졌으니 처음부터
                return;
            }
            if( what === "CODE_WRONG" ){ setTries( tries - 1 ); }
            setCode( "" );
            setError( errorText( err ) );
        } finally {
            setSending( false );
        }
    }

    return (
        <LoginFrame note="인증번호는 3분 동안 쓸 수 있고, 인증 요청과 결과는 접속 기록에 남습니다." onSubmit={onSubmit}>
            <span className="step">2단계 · 문자 본인인증</span>
            <h1>본인인증</h1>
            <InfoList rows={ [ [ "사번" , employeeNo ] , [ "등록 PC" , pc ] , [ "받는 번호" , phone ] ] }></InfoList>
            <label className="field"><span>인증번호 6자리</span>
                <input className="input num code" value={code} inputMode="numeric" maxLength="6" autoComplete="one-time-code"
                    onChange={ ( e ) => { setCode( e.target.value.replace( /\D/g , "" ) ); } } /></label>
            <div className="row left"><b className="num">{toMinute( left )} 남음 · {tries}번까지 입력</b>
                <button type="button" onClick={ ( ) => { goBack( "비밀번호를 다시 입력하면 새 인증번호를 보냅니다." ); } }>다시 받기</button></div>
            { error ? <p className="error">{error}</p> : null }
            <button type="submit" className="btn" disabled={sending}>{ sending ? "확인 중…" : "인증하고 로그인" }</button>
            <Link className="again" to="/login" state={ { from } }>사번 다시 입력</Link>
        </LoginFrame>
    );
}
