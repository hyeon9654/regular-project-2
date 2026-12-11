// 작업 결과 표시 ( 없음 : 예정 시각이 지났는데 회차가 없음 , 휴장 : 토 · 일 · 휴장일이라 돌지 않음 )
const colors = { "성공" : "ok" , "대기" : "wait" , "자료 없음" : "bad" , "실패" : "fail" , "없음" : "wait" , "휴장" : "wait" };

export default function JobState( props ){
    return <span className={ "state " + ( colors[ props.children ] || "ok" ) }>{props.children}</span>;
}
