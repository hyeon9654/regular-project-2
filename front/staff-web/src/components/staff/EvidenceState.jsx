import { Link } from "react-router-dom";
import Tag from "../Tag";

// 소명서류 상태 ( state : 제출 / 미제출 / 요청 전 / 대상 아님 , files : 파일 수 , caseNo : 사건번호 )
export default function EvidenceState( props ){
    // 1. 냈고 파일이 있으면 보기까지
    if( props.state === "제출" && props.files > 0 ){
        return (
            <span className="evidence">
                <Tag color="gr">{ `제출 · 파일 ${props.files}개` }</Tag>
                <Link className="link" to={ "/evidence/" + props.caseNo }>보기</Link>
            </span>
        );
    }
    // 2. 냈지만 파일이 없을 때
    if( props.state === "제출" ){ return <Tag color="gr">제출 · 파일 없음</Tag>; }
    // 3. 아직 안 냈을 때
    if( props.state === "미제출" ){ return <Tag>미제출</Tag>; }
    // 4. 요청 전 , 대상 아님은 글자만
    return <span className="gray">{props.state}</span>;
}
