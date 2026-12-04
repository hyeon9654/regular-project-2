import { useEffect , useState } from "react";
import { Link } from "react-router-dom";
import { read } from "../../api/staffApi";
import { EXAMPLE } from "../../api/client";
import Tag from "../../components/Tag";
import RiskScore from "../../components/staff/RiskScore";
import EvidenceState from "../../components/staff/EvidenceState";

// S4 이상거래 탐지 알림 로그
export default function AlertList( props ){

    const [ data , setData ] = useState( null );
    const [ message , setMessage ] = useState( "" );

    useEffect( ( ) => {
        const 조회 = async ( ) => {
            const response = await read( "alerts" );
            setData( response );
        };
        조회( );
    } , [ ] );

    // 조회가 끝나기 전에는 그리지 않는다 ( 아래 함수들이 data 를 쓰므로 먼저 확인 )
    if( data === null ){ return null; }

    // 이전 알림 더 보기 : 지금 목록의 마지막 사건 다음부터 받아서 뒤에 붙인다
    const onMore = async ( ) => {
        if( EXAMPLE ){ setMessage( "예시 알림은 여기까지입니다." ); return; }
        const last = data.rows[ data.rows.length - 1 ];
        const response = await read( "alerts" , { before : last.caseNo } );
        setData( { ...data , rows : [ ...data.rows , ...response.rows ] } );
    }

    return (
        <>
            <div className="title-line"><h1>이상거래 탐지 알림 로그</h1><span className="num">{data.now} · 새 알림이 위에 쌓입니다</span></div>
            <section className="box">
                <table className="table">
                    <thead><tr><th>탐지 시각</th><th>사건번호</th><th>회원 · 계좌</th><th>탐지 내용</th><th>위험</th><th>처리 단계</th><th>담당</th><th>소명서류</th><th></th></tr></thead>
                    <tbody>
                        { data.rows.map( ( row ) => {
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
