import Tag from "../Tag";

// 결재선 한 줄 ( step : 기안 / 승인 , name : 이름 , note : 시각이나 상태 , color : 표시 색 )
export default function ApproverLine( props ){
    return (
        <li className="row approver">
            <Tag color={props.color}>{props.step}</Tag>
            <b>{props.name}</b>
            <small className="num">{props.note}</small>
        </li>
    );
}
