import { Link } from "react-router-dom";

// 이 PC 상태마다 보여 줄 글 ( 서버1 GET /api/auth/staff/pc 의 state , 화면에서 정한 "확인 중" · "확인 실패" )
const texts = {
    "등록" : "등록된 회사 PC 확인됨" ,
    "미등록" : "아직 등록하지 않은 PC입니다" ,
    "해지" : "해지된 PC입니다" ,
    "인증서 없음" : "회사 PC 인증서가 없습니다" ,
    "확인 중" : "PC 확인 중…" ,
    "확인 실패" : "PC 상태를 확인하지 못했습니다"
};

// 로그인 화면의 PC 상태 줄 ( pc : { name , state } , link : 등록 화면으로 가는 글자를 보일지 )
export default function PcState( props ){
    const { name , state } = props.pc;
    const good = state === "등록" || state === "확인 중";
    // 인증서는 있는데 등록 상태가 아닐 때만 등록할 수 있다
    const canAdd = state === "미등록" || state === "해지";
    return (
        <div className={ good ? "row pc" : "row pc bad" }>
            <b>{ texts[state] || state }{ name ? <span className="num"> · {name}</span> : null }</b>
            { props.link && canAdd ? <Link to="/login/pc">이 PC 등록</Link> : null }
        </div>
    );
}
