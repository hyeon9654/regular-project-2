import { useEffect, useState } from "react";
import { Link } from "react-router-dom";
import { errorText } from "../../api/client";
import { read, SERVER_EVIDENCE, staffReviewQueue } from "../../api/staffApi";
import Tag from "../../components/Tag";

async function pendingReviews(name) {
    if (SERVER_EVIDENCE) {
        const rows = await staffReviewQueue(true);
        return rows.map(row => ({
            caseNo: row.caseNo,
            detailId: row.caseNo,
        }));
    }
    const { rows } = await read("submits");
    return rows.filter(row => row.state === "결재 대기" && row.approver === name)
        .map(row => ({ caseNo: row.caseNo, detailId: row.reportNo }));
}

export default function LeaderDashboard({ user }) {
    const [result, setResult] = useState(null);
    const [attempt, setAttempt] = useState(0);

    useEffect(() => {
        let active = true;
        pendingReviews(user.name).then(rows => {
            if (active) setResult({ rows });
        }).catch(error => {
            if (active) setResult({ error: errorText(error) });
        });
        return () => { active = false; };
    }, [user.name, attempt]);

    return (
        <>
            <div className="title-box"><h1>내 업무</h1></div>
            <div className="kpi">
                <Link to="/approvals"><span>결재 대기</span><b className="num">{result?.rows ? result.rows.length + "건" : "—"}</b></Link>
                <Link to="/received-submissions"><span>받은 결재 내역</span><b className="num">{result?.rows ? result.rows.length + "건" : "—"}</b></Link>
            </div>
            <section className="box">
                <div className="box-head"><h2>내 결재 대기 건</h2><Link className="link" to="/approvals">상신 알림 보기</Link></div>
                {!result && <p className="pad" role="status">결재 대기 목록을 불러오는 중입니다.</p>}
                {result?.error && <div className="pad">
                    <p className="error" role="alert">{result.error}</p>
                    <button type="button" className="btn-line sm" onClick={() => {
                        setResult(null);
                        setAttempt(value => value + 1);
                    }}>다시 조회</button>
                </div>}
                {result?.rows && <div className="review-queue-scroll">
                    <table className="table review-queue">
                        <thead><tr><th scope="col">사건번호</th><th scope="col">결재 상태</th><th scope="col" className="right">다음 할 일</th></tr></thead>
                        <tbody>
                            {result.rows.map(row => <tr key={row.detailId} className="on">
                                <td className="num">{row.caseNo}</td>
                                <td><Tag color="or">결재 대기</Tag></td>
                                <td className="right"><Link className="link" to={"/approvals/" + encodeURIComponent(row.detailId)}>
                                    결재하기
                                </Link></td>
                            </tr>)}
                            {result.rows.length === 0 && <tr><td colSpan={3}>결재 대기 중인 보고서가 없습니다.</td></tr>}
                        </tbody>
                    </table>
                </div>}
            </section>
        </>
    );
}
