import { useEffect , useState } from "react";
import { Link } from "react-router-dom";
import { read } from "../../api/staffApi";
import Tag from "../../components/Tag";
import { alerts } from "../../data/staffData";
import { exampleRiskReview, riskReviewGroups } from "../../utils/riskReview";

// S3 내 업무 대시보드 ( 사원 )
export default function Dashboard( ){

    // 1. 화면에 보여 줄 값
    const [ data , setData ] = useState( null );

    // 2. 화면이 처음 열릴 때 한 번 조회
    useEffect( ( ) => {
        const 조회 = async ( ) => {
            const response = await read( "dashboard" );
            setData( response );
        };
        조회( );
    } , [ ] );

    // 3. 조회가 끝나기 전에는 그리지 않는다
    if( data === null ){ return null; }
    const statusCounts = data.counts.filter(row => ["소명서류 도착", "결재 진행 중"].includes(row.name));

    return (
        <>
            <div className="title-line"><h1>내 업무</h1><span className="num">{data.now}</span></div>
            <div className="kpi">
                {riskReviewGroups.map(group => (
                    <Link key={group.path} to={group.path}>
                        <span>{group.label}</span>
                        <b className="num">{alerts.rows.filter(row => exampleRiskReview(row, group)).length}건</b>
                    </Link>
                ))}
                { data.counts.map( ( row ) => {
                    return <Link key={row.name} to={row.to}><span>{row.name}</span><b className="num">{row.value}</b><small>{row.note}</small></Link>;
                } ) }
            </div>
            <div className="cols">
                <section className="box w3">
                    <div className="box-head"><h2>처리할 사건</h2><span>기한 순</span></div>
                    <table className="table">
                        <thead><tr><th>사건번호</th><th>회원</th><th>단계</th><th>기한</th><th className="right">다음 할 일</th></tr></thead>
                        <tbody>
                            { data.cases.map( ( row ) => {
                                return (
                                    <tr key={row.caseNo}>
                                        <td className="num">{row.caseNo}</td>
                                        <td>{row.member}</td>
                                        <td><Tag>{row.stage}</Tag></td>
                                        <td className="num">{row.deadline}</td>
                                        <td className="right"><Link className="link" to={row.to}>{row.next}</Link></td>
                                    </tr>
                                );
                            } ) }
                        </tbody>
                    </table>
                </section>
                <section className="box w2">
                    <div className="box-head"><h2>처리 현황</h2></div>
                    <dl className="kv job-list">
                        {statusCounts.map(row => <div key={row.name}>
                            <dt><Link className="link" to={row.name === "소명서류 도착" ? "/evidence"
                                : "/my-submissions?status=" + encodeURIComponent("대기")}>{row.name}</Link></dt>
                            <dd className="num">{row.value}</dd>
                        </div>)}
                    </dl>
                </section>
            </div>
        </>
    );
}
