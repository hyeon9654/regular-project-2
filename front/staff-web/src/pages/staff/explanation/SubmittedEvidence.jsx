import { useEffect, useState } from "react";
import { Link, useLocation, useParams, useNavigate } from "react-router-dom";
import client, { errorText } from "../../../api/client";
import ReviewPanel from "./ReviewPanel";
import { downloadEvidence, reviewFiles } from "../../../api/staffApi";

export default function SubmittedEvidence({ leader = false }) {
    const { caseNo } = useParams();
    const base = leader ? "/approvals" : "/evidence";
    const navigate = useNavigate();
    const { state } = useLocation();
    const [revision, refresh] = useState(0);
    const [claiming, setClaiming] = useState(null);
    const path = "/api/staff/reviews" + (caseNo ? "/" + encodeURIComponent(caseNo) : "");
    const claim = async (no) => {
        setClaiming(no);
        setDownloadError("");
        try {
            await client.post(path + "/" + encodeURIComponent(no) + "/claim");
            navigate(base + "/" + encodeURIComponent(no));
        } catch (error) {
            setDownloadError(errorText(error));
            refresh(value => value + 1);
        } finally {
            setClaiming(null);
        }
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
        <div className="title-line"><h1>{leader ? "소명 보고서 결재" : "이상거래 사건 및 소명 검토"}</h1>{caseNo && <span className="num">{caseNo}</span>}</div>
            <section className="box pad">
                {caseNo && <Link to={base}>목록으로</Link>}
                {!caseNo && state?.message && <p role="status">{state.message}</p>}
                {!current && <p>{caseNo ? "사건 상세를 불러오는 중입니다." : "사건 목록을 불러오는 중입니다."}</p>}
                {current?.error && <><p role="alert">{current.error}</p>
                    <button className="btn-line" onClick={() => refresh(value => value + 1)}>다시 조회</button></>}
                {current?.rows?.length === 0 && <p>{caseNo ? "제출된 소명서류가 없습니다."
                    : leader ? "결재 대기 중인 보고서가 없습니다." : "조회할 수 있는 사건이 없습니다."}</p>}
                {!caseNo && current?.rows?.length > 0 && (
                    <ul>{current.rows.map((row) => (
                        <li key={row.caseNo}>
                            {row.stage === "미배정"
                                ? <button className="btn-line" disabled={claiming !== null}
                                    onClick={() => claim(row.caseNo)}>{row.caseNo} 담당하기</button>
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
                done={(message) => {
                    if (leader) navigate(base, { replace: true, state: { message } });
                    else { setResult(null); refresh(revision + 1); }
                }} />}
        </>
    );
}

function errorMessage(error) {
    if ([401, 403].includes(error.response?.status)) return "서버 직원 로그인이 필요하거나 조회 권한이 없습니다.";
    if (error.response?.status === 404) return "사건을 조회할 수 없습니다. 담당 여부 또는 결재 상태를 확인해 주세요.";
    return errorText(error);
}
