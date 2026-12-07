import Tag from "../Tag";

// 위험 점수 : 80 이상 높음 , 60 이상 중간 , 나머지 낮음
export default function RiskScore( props ){
    let color = "gy";
    let text = "낮음";
    if( props.score >= 80 ){ color = "rd"; text = "높음"; }
    else if( props.score >= 60 ){ color = "or"; text = "중간"; }

    return <span className="risk"><b className="num">{props.score}</b><Tag color={color}>{text}</Tag></span>;
}
