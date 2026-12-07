import { useEffect , useState } from "react";
import { Link } from "react-router-dom";
import { read } from "../../api/staffApi";
import { EXAMPLE } from "../../api/client";
import Tag from "../../components/Tag";
import EvidenceState from "../../components/staff/EvidenceState";

// 결재 상태에 쓰는 색
const colors = { "결재 대기" : "or" , "승인" : "gr" , "거절" : "rd" };

// S8 상신된 서류 알림 로그 ( 팀장 )
export default function SubmitList( props ){

    const [ data , setData ] = useState( null );
    const [ message , setMessage ] = useState( "" );

    useEffect( ( ) => {
        const 조회 = async ( ) => {
            const response = await read( "submits" );
            setData( response );
        };
        조회( );
    } , [ ] );

    // 조회가 끝나기 전에는 그리지 않는다 ( 아래 함수들이 data 를 쓰므로 먼저 확인 )
    if( data === null ){ return null; }

    // 이전 알림 더 보기
    const onMore = async ( ) => {
        if( EXAMPLE ){ setMessage( "예시 알림은 여기까지입니다." ); return; }
        const last = data.rows[ data.rows.length - 1 ];
        const response = await read( "submits" , { before : last.reportNo } );
        setData( { ...data , rows : [ ...data.rows , ...response.rows ] } );
    }

    return (
        <>
            <div className="title-line"><h1>상신된 서류 알림 로그</h1><span className="num">{data.now} · 새 상신이 위에 쌓입니다</span></div>
            <section className="box">
                <table className="table">
                    <thead><tr><th>상신 시각</th><th>보고서</th><th>회원 · 사건</th><th>기안자</th><th>조치 의견</th><th>소명서류</th><th>결재자</th><th>상태</th><th></th></tr></thead>
                    <tbody>
                        { data.rows.map( ( row ) => {
                            // 내가 결재할 보고서는 바탕색과 결재하기 버튼
                            const todo = row.state === "결재 대기" && row.approver === props.user.name;
                            return (
                                <tr key={row.reportNo + row.version} className={ todo ? "on" : "" }>
                                    <td className="num">{row.time}</td>
                                    <td className="num">{row.reportNo} {row.version}</td>
                                    <td>{row.member}<small className="num">{row.caseNo}</small></td>
                                    <td>{row.writer}</td>
                                    <td><b>{row.action}</b></td>
                                    <td><EvidenceState state={row.evidence} files={row.files} caseNo={row.caseNo}></EvidenceState></td>
                                    <td>{row.approver}</td>
                                    <td><Tag color={colors[row.state]}>{ row.decidedAt ? row.state + " · " + row.decidedAt : row.state }</Tag></td>
                                    <td className="right">
                                        { todo ? <Link className="btn sm" to={ "/approvals/" + row.reportNo }>결재하기</Link>
                                            : <Link className="link" to={ "/approvals/" + row.reportNo }>보기</Link> }
                                    </td>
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
