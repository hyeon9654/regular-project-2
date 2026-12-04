import { useEffect , useState } from "react";
import { Link , Navigate , useLocation } from "react-router-dom";
import { checkOtp } from "../../api/staffApi";
import { EXAMPLE_TEXT } from "../../api/client";
import LoginFrame from "../../components/staff/LoginFrame";
import { InfoList } from "../../components/staff/Info";
import { pc } from "../../data/staffData";
import { toMinute } from "../../utils/time";

const LIMIT = 180;   // 인증번호는 3분
const TRY = 5;       // 5번까지 입력

// S2 본인인증 ( 로그인 2단계 )
export default function LoginOtp( props ){

    const location = useLocation( );
    const [ code , setCode ] = useState( "" );
    const [ left , setLeft ] = useState( LIMIT );
    const [ tries , setTries ] = useState( TRY );
    const [ error , setError ] = useState( "" );

    // 1초마다 남은 시간 줄이기
    useEffect( ( ) => {
        const timer = setInterval( ( ) => { setLeft( ( old ) => { return old > 0 ? old - 1 : 0; } ); } , 1000 );
        return ( ) => { clearInterval( timer ); }   // 화면이 사라지면 멈춘다
    } , [ ] );

    // 사번 확인을 거치지 않고 들어왔으면 처음으로
    if( !location.state ){ return <Navigate to="/login" replace></Navigate>; }
    const { employee } = location.state;

    // 인증하고 로그인
    const onSubmit = async ( e ) => {
        e.preventDefault( );
        // 1. 시간과 자릿수 확인
        if( left === 0 ){ setError( "시간이 지났습니다. 다시 받기를 누르세요." ); return; }
        if( tries === 0 ){ setError( "5번 모두 틀렸습니다. 다시 받기를 누르세요." ); return; }
        if( code.length !== 6 ){ setError( "인증번호 6자리를 입력하세요." ); return; }
        // 2. 서버1 에 확인
        const user = await checkOtp( employee.employeeNo , code );
        if( user === null ){
            setTries( tries - 1 );
            setError( "인증번호가 맞지 않습니다." );
            return;
        }
        // 3. 로그인 끝
        props.onLogin( user );
    }

    // 다시 받기 : 시간과 횟수를 처음으로
    const onResend = ( ) => {
        setLeft( LIMIT );
        setTries( TRY );
        setCode( "" );
        setError( EXAMPLE_TEXT );
    }

    return (
        <LoginFrame note="인증번호는 3분 동안 쓸 수 있고, 인증 요청과 결과는 접속 기록에 남습니다." onSubmit={onSubmit}>
            <span className="step">2단계 · 문자 본인인증</span>
            <h1>본인인증</h1>
            <InfoList rows={ [ [ "사번" , employee.employeeNo + " · " + employee.name ] , [ "등록 PC" , pc ] , [ "받는 번호" , employee.phone ] ] }></InfoList>
            <label className="field"><span>인증번호 6자리</span>
                <input className="input num code" value={code} inputMode="numeric" maxLength="6" autoComplete="one-time-code"
                    onChange={ ( e ) => { setCode( e.target.value.replace( /\D/g , "" ) ); } } /></label>
            <div className="row left"><b className="num">{toMinute( left )} 남음 · {tries}번까지 입력</b><button type="button" onClick={onResend}>다시 받기</button></div>
            { error ? <p className="error">{error}</p> : null }
            <button type="submit" className="btn">인증하고 로그인</button>
            <Link className="again" to="/login">사번 다시 입력</Link>
        </LoginFrame>
    );
}
