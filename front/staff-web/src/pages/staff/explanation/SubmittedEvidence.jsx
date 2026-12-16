import { useEffect, useState } from "react";
import { Link, useParams, useNavigate } from "react-router-dom";
import client, { errorText } from "../../../api/client";
import ReviewPanel from "./ReviewPanel";
import { downloadEvidence, reviewFiles } from "../../../api/staffApi";

export default function SubmittedEvidence({ leader = false }) {
    const params = useParams();
    const caseNo = leader ? params.reportNo : params.caseNo;
    const base = leader ? "/approvals" : "/evidence";
    const navigate = useNavigate();
    const [revision, refresh] = useState(0);
    const path = "/api/staff/reviews" + (caseNo ? "/" + encodeURIComponent(caseNo) : "");
    const claim = async (no) => {
        try {
            await client.post(path + "/" + encodeURIComponent(no) + "/claim");
            navigate(base + "/" + encodeURIComponent(no));
        } catch (error) { setDownloadError(errorText(error)); }
    };
    const [result, setResult] = useState(null);
    const [downloadError, setDownloadError] = useState("");

    useEffect(() => {
        let active = true;
        const request = client.get(path, { params: { leader } });
        request.then(async ({ data }) => {
            const rows = caseNo ? await reviewFiles(caseNo) : data;
            if (active) setResult({ caseNo, rows, review: caseNo && data });
        }).catch((error) => {
            if (active) setResult({ caseNo, error: errorMessage(error) });
        });
        return () => { active = false; };
    }, [caseNo, path, leader, revision]);

    const save = async (file) => {
        setDownloadError("");
        try {
            const blob = await downloadEvidence(caseNo, file.fileId);
            const url = URL.createObjectURL(blob);
            const link = document.createElement("a");
            link.href = url;
            link.download = file.fileName;
            document.body.appendChild(link);
            link.click();
            link.remove();
            window.setTimeout(() => URL.revokeObjectURL(url), 1000);
        } catch (error) {
            setDownloadError(errorMessage(error));
        }
    };

    const current = result?.caseNo === caseNo ? result : null;
    const submissions = new Map();
    if (caseNo && current?.rows) {
        for (const row of current.rows) {
            if (!submissions.has(row.explanationNo)) submissions.set(row.explanationNo, []);
            submissions.get(row.explanationNo).push(row);
        }
    }

    return (
        <>
            <div className="title-line"><h1>{leader ? "소명 보고서 결재" : "소명 검토 및 상신"}</h1>{caseNo && <span className="num">{caseNo}</span>}</div>
            <section className="box pad">
                {caseNo && <Link to={base}>목록으로</Link>}
                {!current && <p>소명서류를 불러오는 중입니다.</p>}
                {current?.error && <p role="alert">{current.error}</p>}
                {current?.rows?.length === 0 && <p>조회할 수 있는 제출 서류가 없습니다.</p>}
                {!caseNo && current?.rows?.length > 0 && (
                    <ul>{current.rows.map((row) => (
                        <li key={row.caseNo}>
                            {row.stage === "미배정"
                                ? <button className="btn-line" onClick={() => claim(row.caseNo)}>{row.caseNo} 담당하기</button>
                                : <Link to={base + "/" + encodeURIComponent(row.caseNo)}>{row.caseNo}</Link>}
                            {" · "}{row.stage}
                        </li>
                    ))}</ul>
                )}
                {[...submissions].map(([number, files]) => (
                    <section key={number}>
                        <h2>{number}</h2>
                        <div className="say"><small>거래 상대와의 관계</small><b>{files[0].relationship}</b></div>
                        <div className="say"><small>거래 경위</small><span style={{ whiteSpace: "pre-wrap" }}>{files[0].narrative}</span></div>
                        <ul>{files.map((file) => (
                            <li key={file.fileId}><button type="button" className="btn-line" onClick={() => save(file)}>
                                #{file.fileId} {file.fileName} 다운로드
                            </button></li>
                        ))}</ul>
                    </section>
                ))}
                {downloadError && <p role="alert">{downloadError}</p>}
            </section>
            {current?.review && <ReviewPanel key={caseNo + ":" + revision} leader={leader}
                review={current.review} path={path} hasFiles={submissions.size > 0}
                done={() => {
                    if (leader) navigate(base, { replace: true });
                    else { setResult(null); refresh(revision + 1); }
                }} />}
        </>
    );
}

function errorMessage(error) {
    if ([401, 403].includes(error.response?.status)) return "서버 직원 로그인이 필요하거나 조회 권한이 없습니다.";
    return "서류를 불러오지 못했습니다. 잠시 뒤 다시 시도해 주세요.";
}
