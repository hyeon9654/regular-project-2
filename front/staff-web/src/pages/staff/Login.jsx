import { useState } from "react";
import { useLocation , useNavigate } from "react-router-dom";
import { login } from "../../api/staffApi";
import LoginFrame from "../../components/staff/LoginFrame";
import { pc } from "../../data/staffData";

// S1 직원 로그인 ( 등록 PC )
export default function Login( ){

    const navigate = useNavigate( );
    const location = useLocation( );
    const [ employeeNo , setEmployeeNo ] = useState( "" );
    const [ password , setPassword ] = useState( "" );
    const [ error , setError ] = useState( "" );

    // 다음 · 문자 인증
    const onSubmit = async ( e ) => {
        e.preventDefault( );   // form 이 화면을 새로 여는 것을 막는다
        // 1. 빈칸 확인
        if( employeeNo === "" || password === "" ){
            setError( "사번과 비밀번호를 입력하세요." );
            return;
        }
        // 2. 서버1 에 확인
        const employee = await login( employeeNo , password );
        if( employee === null ){
            setError( "사번 또는 비밀번호가 맞지 않습니다." );
            return;
        }
        // 3. 맞으면 문자 인증 화면으로 ( 직원과 가려던 주소를 넘긴다 )
        navigate( "/login/otp" , { state : { employee , from : location.state?.from } } );
    }

    return (
        <LoginFrame note={ <>등록된 회사 PC에서만 로그인할 수 있습니다.<br />로그인할 때마다 문자 본인인증을 하고, 접속 기록을 남깁니다.</> } onSubmit={onSubmit}>
            <h1 className="first">직원 로그인</h1>
            <div className="row pc"><b>등록된 회사 PC 확인됨</b><span className="num">{pc}</span></div>
            <label className="field"><span>사번</span>
                <input className="input num" value={employeeNo} inputMode="numeric" autoComplete="username"
                    onChange={ ( e ) => { setEmployeeNo( e.target.value ); } } /></label>
            <label className="field"><span>비밀번호</span>
                <input className="input" type="password" value={password} autoComplete="current-password"
                    onChange={ ( e ) => { setPassword( e.target.value ); } } /></label>
            { error ? <p className="error">{error}</p> : null }
            <button type="submit" className="btn next">다음 · 문자 인증</button>
        </LoginFrame>
    );
}
