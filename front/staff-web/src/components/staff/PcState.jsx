// 이 PC 상태마다 보여 줄 글 ( 서버1 GET /api/auth/staff/pc 의 state , 화면에서 정한 "확인 중" · "확인 실패" )
const texts = {
    "등록" : "등록된 회사 PC 확인됨" ,
    "미등록" : "아직 등록하지 않은 PC입니다" ,
    "해지" : "해지된 PC입니다" ,
    "인증서 없음" : "회사 PC 인증서가 없습니다" ,
    "확인 중" : "PC 확인 중…" ,
    "확인 실패" : "PC 상태를 확인하지 못했습니다"
};

// 로그인 화면의 PC 상태 줄 ( pc : { name , state } )
export default function PcState( props ){
    const { name , state } = props.pc;
    const good = state === "등록" || state === "확인 중";
    // 새 PC 는 팀장이 "등록 PC" 화면에서 등록하고 인증서 파일을 준다
    const needAdd = state === "미등록" || state === "해지" || state === "인증서 없음";
    return (
        <div className={ good ? "row pc" : "row pc bad" }>
            <b>{ texts[state] || state }{ name ? <span className="num"> · {name}</span> : null }</b>
            { needAdd ? <span>팀장에게 PC 등록을 요청하세요</span> : null }
        </div>
    );
}
