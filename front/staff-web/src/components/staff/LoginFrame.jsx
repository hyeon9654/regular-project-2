import Wave from "../Wave";

// 로그인 화면 두 개( S1 , S2 )가 함께 쓰는 바탕 ( children : 가운데 상자 안 내용 , side : 옆 여백에 둘 것 , 없어도 된다 )
export default function LoginFrame( props ){
    return (
        <div className="login">
            <span className="won" aria-hidden="true">₩</span>
            <div className="wave-box"><Wave color="#0C6B5E" opacity="0.1"></Wave></div>
            <div className="brand">
                <div><img src="/fink-logo.png" alt="Fink!" /><b>업무포털</b></div>
                <span className="server-tag">직원 웹 · 서버1</span>
            </div>
            <form onSubmit={props.onSubmit}>{props.children}</form>
            <p className="guide">{props.note}</p>
            {props.side}
        </div>
    );
}
