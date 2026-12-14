import { useEffect, useState } from "react";
import { Link, useParams } from "react-router-dom";
import { downloadEvidence, reviewCases, reviewFiles } from "../../api/staffApi";

export default function SubmittedEvidence() {
    const { caseNo } = useParams();
    const [result, setResult] = useState(null);
    const [downloadError, setDownloadError] = useState("");

    useEffect(() => {
        let active = true;
        const request = caseNo ? reviewFiles(caseNo) : reviewCases();
        request.then((rows) => {
            if (active) setResult({ caseNo, rows });
        }).catch((error) => {
            if (active) setResult({ caseNo, error: errorMessage(error) });
        });
        return () => { active = false; };
    }, [caseNo]);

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
            <div className="title-line"><h1>소명서류 확인</h1>{caseNo && <span className="num">{caseNo}</span>}</div>
            <section className="box pad">
                {caseNo && <Link to="/evidence">담당 사건 목록</Link>}
                {!current && <p>소명서류를 불러오는 중입니다.</p>}
                {current?.error && <p role="alert">{current.error}</p>}
                {current?.rows?.length === 0 && <p>조회할 수 있는 제출 서류가 없습니다.</p>}
                {!caseNo && current?.rows?.length > 0 && (
                    <ul>{current.rows.map((row) => (
                        <li key={row.caseNo}>
                            <Link to={"/evidence/" + encodeURIComponent(row.caseNo)}>{row.caseNo}</Link>
                            {" · "}{row.submittedAt.replace("T", " ")}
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
                                {file.fileName} 다운로드
                            </button></li>
                        ))}</ul>
                    </section>
                ))}
                {downloadError && <p role="alert">{downloadError}</p>}
            </section>
        </>
    );
}

function errorMessage(error) {
    if ([401, 403].includes(error.response?.status)) return "서버 직원 로그인이 필요하거나 조회 권한이 없습니다.";
    return "서류를 불러오지 못했습니다. 잠시 뒤 다시 시도해 주세요.";
}
