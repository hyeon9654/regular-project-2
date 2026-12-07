// 작업 결과 표시
const colors = { "성공" : "ok" , "대기" : "wait" , "자료 없음" : "bad" , "실패" : "fail" };

export default function JobState( props ){
    return <span className={ "state " + ( colors[ props.children ] || "ok" ) }>{props.children}</span>;
}
