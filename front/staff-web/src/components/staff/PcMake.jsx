import { useState } from "react";
import { makePc } from "../../api/staffApi";
import { errorText , EXAMPLE_TEXT , SERVER_LOGIN } from "../../api/client";

// 인증서 파일( Base64 글자 )을 pfx 파일로 내려받기
const saveFile = ( made ) => {
    const bytes = Uint8Array.from( atob( made.file ) , ( letter ) => { return letter.charCodeAt( 0 ); } );   // 글자 → 파일 내용
    const url = URL.createObjectURL( new Blob( [ bytes ] , { type : "application/x-pkcs12" } ) );
    const link = document.createElement( "a" );
    link.href = url;
    link.download = made.name + ".pfx";
    link.click( );
    setTimeout( ( ) => { URL.revokeObjectURL( url ); } , 1000 );   // 다 쓴 주소 지우기
}

// 새 PC 등록 ( 팀장 , onMade : 등록한 뒤 목록을 다시 받는 함수 )
export default function PcMake( props ){

    const [ name , setName ] = useState( "" );            // 새 PC 이름
    const [ made , setMade ] = useState( null );          // 만든 결과 { name , password , file } , 아직이면 null
    const [ error , setError ] = useState( "" );
    const [ sending , setSending ] = useState( false );   // 서버에 묻는 중 ( 버튼 연타 막기 )
    const [ copied , setCopied ] = useState( false );     // 비밀번호를 복사했는지

    // 등록하고 파일 받기
    const onMake = async ( e ) => {
        e.preventDefault( );
        if( name === "" ){ setError( "새 PC 이름을 입력하세요." ); return; }
        if( !/^[A-Z0-9-]+$/.test( name ) ){ setError( "영어 대문자, 숫자, 하이픈만 쓸 수 있습니다. 빈칸도 빼 주세요." ); return; }
        if( !SERVER_LOGIN ){ setError( EXAMPLE_TEXT ); return; }
        setSending( true );
        setError( "" );
        try {
            const response = await makePc( name );
            setMade( response );      // 비밀번호는 다시 받을 수 없으니 먼저 화면에 담는다
            setCopied( false );
            setName( "" );
            saveFile( response );
            props.onMade( );
        } catch( err ){
            setError( errorText( err ) );
        } finally {
            setSending( false );
        }
    }

    // 비밀번호 복사
    const onCopy = async ( ) => {
        try {
            await navigator.clipboard.writeText( made.password );
            setCopied( true );
        } catch { setError( "복사하지 못했습니다. 비밀번호를 직접 적어 두세요." ); }
    }

    // 결과 화면 : 닫으면 비밀번호를 다시 볼 수 없다
    if( made !== null ){
        return (
            <div className="pc-make" role="status">
                <b><span className="num">{made.name}</span> 등록을 마쳤습니다</b>
                <p>받은 <span className="num">{made.name}.pfx</span> 파일을 새 PC로 옮겨 더블클릭하고, 아래 비밀번호를 넣어 설치하세요.</p>
                <div className="pc-password"><span>파일 비밀번호</span><code>{made.password}</code>
                    <button type="button" onClick={onCopy}>{ copied ? "복사됨" : "복사" }</button></div>
                <p className="red">비밀번호는 지금만 볼 수 있습니다. 설치가 끝나면 파일을 지우세요.</p>
                { error ? <p className="error">{error}</p> : null }
                <div className="pc-buttons">
                    <button type="button" className="btn-line sm" onClick={ ( ) => { saveFile( made ); } }>파일 다시 받기</button>
                    <button type="button" className="btn-line sm" onClick={ ( ) => { setMade( null ); setError( "" ); } }>적어 두었습니다 · 닫기</button>
                </div>
            </div>
        );
    }

    return (
        <form className="pc-make" onSubmit={onMake}>
            <label className="field"><span>새 PC 이름</span>
                <input className="input num" value={name} maxLength="30" autoComplete="off" placeholder="BANK-PC-004"
                    onChange={ ( e ) => { setName( e.target.value.toUpperCase( ) ); } } /></label>
            { error ? <p className="error">{error}</p> : <p className="gray">영어 대문자, 숫자, 하이픈만 쓸 수 있습니다.</p> }
            <button type="submit" className="btn" disabled={sending}>{ sending ? "만드는 중…" : "등록하고 인증서 파일 받기" }</button>
        </form>
    );
}
