import { useEffect , useState } from "react";
import { Link , useSearchParams } from "react-router-dom";
import { read } from "../../api/staffApi";
import { EXAMPLE } from "../../api/client";
import Tag from "../../components/Tag";
import RiskScore from "../../components/staff/RiskScore";
import EvidenceState from "../../components/staff/EvidenceState";
import { exampleRiskReview } from "../../utils/riskReview";

// S4 이상거래 탐지 알림 로그
export default function AlertList( props ){

    // 몇 쪽까지 보는지는 주소에 담는다 ( /alerts?page=2 , 없으면 1쪽 )
    // 새로고침하거나 상세에서 뒤로 가기로 돌아와도 보던 데까지 다시 받는다
    const [ searchParams , setSearchParams ] = useSearchParams( );
    const page = Number( searchParams.get( "page" ) ) || 1;
    const [ data , setData ] = useState( null );
    const [ message , setMessage ] = useState( "" );

    useEffect( ( ) => {
        const 조회 = async ( ) => {
            // 1. 첫 쪽
            const response = await read( "alerts" );
            let rows = response.rows;
            // 2. 주소의 쪽 수만큼 마지막 사건 다음부터 받아서 뒤에 붙인다 ( 예시 값에는 다음 쪽이 없다 )
            for( let i = 1 ; i < page && !EXAMPLE && rows.length > 0 ; i++ ){
                const more = await read( "alerts" , { before : rows[ rows.length - 1 ].caseNo } );
                if( more.rows.length === 0 ){ break; }
                rows = [ ...rows , ...more.rows ];
            }
            setData( { ...response , rows } );
        };
        조회( );
    } , [ page ] );

    // 조회가 끝나기 전에는 그리지 않는다 ( 아래 함수들이 data 를 쓰므로 먼저 확인 )
    if( data === null ){ return null; }
    const rows = data.rows.filter(row => row.stage !== "홀딩해제" &&
        (!props.riskGroup || exampleRiskReview(row, props.riskGroup)));

    // 이전 알림 더 보기 : 주소의 쪽 수를 하나 올리면 위 useEffect 가 그 쪽까지 받는다
    // replace : 뒤로 가기 기록은 늘리지 않는다 ( 뒤로 가기를 누르면 이 화면 전으로 간다 )
    const onMore = ( ) => {
        if( EXAMPLE ){ setMessage( "예시 알림은 여기까지입니다." ); return; }
        setSearchParams( { page : String( page + 1 ) } , { replace : true } );
    }

    return (
        <>
            <div className="title-line"><h1>{props.riskGroup ? props.riskGroup.label + " 검토" : "이상거래 탐지 알림 로그"}</h1><span className="num">{data.now} · 새 알림이 위에 쌓입니다</span></div>
            <section className="box">
                <table className="table">
                    <thead><tr><th>탐지 시각</th><th>사건번호</th><th>회원 · 계좌</th><th>탐지 내용</th><th>위험</th><th>처리 단계</th><th>담당</th><th>소명서류</th><th></th></tr></thead>
                    <tbody>
                        { props.riskGroup && rows.length === 0 && <tr><td colSpan={9}>검토할 사건이 없습니다.</td></tr> }
                        { rows.map( ( row ) => {
                            // 내가 담당하고 소명서류가 도착한 사건은 바탕색을 넣는다
                            const todo = row.stage === "소명도착" && row.assignee === props.user.name;
                            return (
                                <tr key={row.caseNo} className={ todo ? "on" : "" }>
                                    <td className="num">{row.time}</td>
                                    <td className="num">{row.caseNo}</td>
                                    <td>{row.member}<small className="num">{row.accountNo}</small></td>
                                    <td>{row.rule}</td>
                                    <td><RiskScore score={row.risk}></RiskScore></td>
                                    <td><Tag>{row.stage}</Tag></td>
                                    <td>{row.assignee}</td>
                                    <td><EvidenceState state={row.evidence} files={row.files} caseNo={row.caseNo}></EvidenceState></td>
                                    <td className="right"><Link className="link" to={ "/alerts/" + row.caseNo }>상세 보고</Link></td>
                                </tr>
                            );
                        } ) }
                    </tbody>
                </table>
                <button type="button" className="more" onClick={onMore}>{ message || "이전 알림 더 보기" }</button>
            </section>
        </>
    );
}
