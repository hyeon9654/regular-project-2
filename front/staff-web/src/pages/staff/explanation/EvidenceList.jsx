import { useEffect, useState } from "react";
import { Link } from "react-router-dom";
import { errorText } from "../../../api/client";
import { reviewCases, SERVER_EVIDENCE } from "../../../api/staffApi";
import { evidence } from "../../../data/staffData";

const exampleRows = [{ caseNo: evidence.caseNo, submittedAt: evidence.receivedAt }];

export default function EvidenceList() {
    const [result, setResult] = useState(null);
    const [attempt, setAttempt] = useState(0);

    useEffect(() => {
        if (!SERVER_EVIDENCE) return;
        let active = true;
        reviewCases().then(rows => {
            if (active) setResult({ rows });
        }).catch(error => {
            if (active) setResult({ error: errorText(error) });
        });
        return () => { active = false; };
    }, [attempt]);

    const current = SERVER_EVIDENCE ? result : { rows: exampleRows };

    return (
        <>
            <div className="title-box"><h1>제출된 소명서류</h1></div>
            {!current && <p className="box pad" role="status">소명서류 목록을 불러오는 중입니다.</p>}
            {current?.error && <section className="box pad">
                <p className="error" role="alert">{current.error}</p>
                <button className="btn-line sm" type="button" onClick={() => {
                    setResult(null);
                    setAttempt(value => value + 1);
                }}>다시 조회</button>
            </section>}
            {current?.rows && <section className="box">
                <div className="box-head"><span>총 {current.rows.length}건</span></div>
                <table className="table">
                    <thead><tr>
                        <th scope="col">사건번호</th>
                        <th scope="col">최근 제출 일시</th>
                        <th scope="col" className="right">서류 확인</th>
                    </tr></thead>
                    <tbody>
                        {current.rows.map(row => <tr key={row.caseNo}>
                            <td className="num">{row.caseNo}</td>
                            <td className="num">{row.submittedAt?.slice(0, 16).replace("T", " ") || "—"}</td>
                            <td className="right"><Link className="link"
                                to={"/evidence/" + encodeURIComponent(row.caseNo)}
                                aria-label={row.caseNo + " 소명서류 확인"}>소명서류 확인</Link></td>
                        </tr>)}
                        {current.rows.length === 0 && <tr><td colSpan={3}>제출된 소명서류가 없습니다.</td></tr>}
                    </tbody>
                </table>
            </section>}
        </>
    );
}
