import { useEffect, useState } from "react";
import { Link, useLocation, useNavigate, useParams } from "react-router-dom";
import { errorText } from "../../api/client";
import { requestCustomerEvidence, reviewReport, reviewReports, SERVER_EVIDENCE } from "../../api/staffApi";
import Tag from "../../components/Tag";
import ReviewPanel from "./explanation/ReviewPanel";
import { loadExampleReportHistory, resubmitExampleReport } from "./reportHistoryExample";
import "./reportHistory.css";

const statuses = {
    대기: { label: "결재 대기", color: "or" },
    승인: { label: "승인", color: "gr" },
    반려: { label: "반려", color: "rd" },
};

function Status({ value }) {
    const status = statuses[value];
    return <Tag color={status?.color}>{status?.label ?? value}</Tag>;
}

function ReportTime({ value }) {
    return value ? <time className="num" dateTime={value}>{value.slice(0, 16).replace("T", " ")}</time> : "—";
}

function HistoryList({ reports, base, leader, initialStatus }) {
    const [filter, setFilter] = useState(initialStatus);
    const visible = filter ? reports.filter(report => report.status === filter) : reports;
    return (
        <section className="box report-history-list">
            <div className="box-head">
                <span>전체 {reports.length}건</span>
                <select className="input report-status-filter" aria-label="결재 상태" value={filter}
                    onChange={event => setFilter(event.target.value)}>
                    <option value="">전체 상태</option>
                    {Object.entries(statuses).map(([value, status]) =>
                        <option key={value} value={value}>{status.label}</option>)}
                </select>
            </div>
            <table className="table" aria-label={leader ? "받은 결재 내역" : "내 상신 내역"}>
                <thead><tr>
                    <th scope="col">보고서 · 사건</th><th scope="col">조치 의견</th>
                    <th scope="col">{leader ? "기안자" : "결재자"}</th><th scope="col">상신 일시</th>
                    <th scope="col">결재 상태</th><th scope="col">결재 일시</th><th scope="col" className="right">상세</th>
                </tr></thead>
                <tbody>
                    {visible.map(report => <tr key={report.id}>
                        <td><b className="num">{report.number} · {report.version}차</b>
                            <small className="num">{report.caseNo}</small></td>
                        <td>{report.action}</td>
                        <td>{leader ? report.author : report.leader}</td>
                        <td><ReportTime value={report.draftedAt} /></td>
                        <td><Status value={report.status} /></td>
                        <td><ReportTime value={report.decidedAt} /></td>
                        <td className="right"><Link className="link" to={base + "/" + report.id}
                            aria-label={report.number + " " + report.version + "차 결재 상세"}>상세 보기</Link></td>
                    </tr>)}
                    {visible.length === 0 && <tr><td colSpan={7}>
                        {filter ? "해당 상태의 보고서가 없습니다." : leader ? "받은 보고서가 없습니다." : "상신한 보고서가 없습니다."}
                    </td></tr>}
                </tbody>
            </table>
        </section>
    );
}

function HistoryDetail({ detail }) {
    const { report, authorNo, leaderNo, opinion, comment } = detail;
    return (
        <div className="report-history-detail">
            <article className="box paper">
                <div className="report-history-heading">
                    <h2>이상거래 처리 보고서</h2>
                    <Status value={report.status} />
                </div>
                <dl className="kv3 report-history-meta">
                    <div><dt>보고서 번호</dt><dd className="num">{report.number} · {report.version}차</dd></div>
                    <div><dt>사건 번호</dt><dd className="num">{report.caseNo}</dd></div>
                    <div><dt>조치 의견</dt><dd>{report.action}</dd></div>
                </dl>
                <section className="report-history-section">
                    <h3>기안 의견</h3>
                    <p>{opinion?.trim() || "기안 의견이 없습니다."}</p>
                </section>
            </article>
            <aside className="box paper">
                <h2>결재 내역</h2>
                <ol className="report-history-line">
                    <li>
                        <div><Tag color="bl">상신</Tag><b>{report.author}</b><small className="num">{authorNo}</small></div>
                        <ReportTime value={report.draftedAt} />
                    </li>
                    <li>
                        <div><Status value={report.status} /><b>{report.leader}</b><small className="num">{leaderNo}</small></div>
                        {report.decidedAt && <ReportTime value={report.decidedAt} />}
                    </li>
                </ol>
                <section className="report-history-section">
                    <h3>결재 의견</h3>
                    <p>{report.status === "대기" ? "결재 대기 중입니다." : comment?.trim() || "등록된 결재 의견이 없습니다."}</p>
                </section>
            </aside>
        </div>
    );
}

function HistoryView({ leader, reportId }) {
    const [result, setResult] = useState(null);
    const [attempt, setAttempt] = useState(0);
    const [evidenceRequest, setEvidenceRequest] = useState(null);
    const { state, search } = useLocation();
    const navigate = useNavigate();
    const statusParam = new URLSearchParams(search).get("status");
    const initialStatus = statusParam && Object.hasOwn(statuses, statusParam) ? statusParam : "";
    const base = leader ? "/received-submissions" : "/my-submissions";

    useEffect(() => {
        if (!SERVER_EVIDENCE) return;
        let active = true;
        const request = reportId ? reviewReport(reportId, leader) : reviewReports(leader);
        request.then(data => {
            if (active) setResult({ data });
        }).catch(error => {
            if (active) setResult({ error: error.response?.status === 404
                ? "조회할 수 있는 보고서가 없습니다." : errorText(error) });
        });
        return () => { active = false; };
    }, [leader, reportId, attempt]);

    const exampleHistory = SERVER_EVIDENCE ? [] : loadExampleReportHistory();
    const preview = reportId
        ? exampleHistory.find(item => String(item.report.id) === reportId)
        : exampleHistory.map(item => item.report);
    const current = SERVER_EVIDENCE ? result
        : preview ? { data: preview } : { error: "조회할 수 있는 보고서가 없습니다." };
    const detail = reportId && current?.data;
    const report = detail?.report;
    const revisionAvailable = !leader && report?.status === "반려" && (SERVER_EVIDENCE
        ? detail.revisionAvailable
        : !exampleHistory.some(item => item.report.caseNo === report.caseNo && item.report.version > report.version));
    const editing = !SERVER_EVIDENCE && Boolean(revisionAvailable) && new URLSearchParams(search).has("edit");
    const detailPath = base + "/" + reportId;
    const revisionPath = SERVER_EVIDENCE && report
        ? "/evidence/" + encodeURIComponent(report.caseNo) + "?revise=" + report.id : detailPath + "?edit=1";
    const canRequestEvidence = revisionAvailable && report.action === "해제" && !editing
        && (!SERVER_EVIDENCE || detail.resubmissionEventId != null) && !evidenceRequest?.sent;

    async function requestEvidence() {
        if (evidenceRequest?.pending
            || !window.confirm("고객에게 소명서류를 다시 요청하시겠습니까? 제출 기한은 요청 시점부터 72시간입니다.")) return;
        setEvidenceRequest({ pending: true });
        try {
            if (SERVER_EVIDENCE) await requestCustomerEvidence(report.caseNo, detail.resubmissionEventId);
            setEvidenceRequest({ sent: true });
        } catch (error) {
            setEvidenceRequest({ error: errorText(error) });
            if (error.response?.status === 409) setAttempt(value => value + 1);
        }
    }

    return (
        <>
            <div className="title-box">
                <div className="left">
                    {!SERVER_EVIDENCE && <span>예시 데이터</span>}
                    <h1>{editing ? "재상신 보고서 작성" : reportId ? "결재 상세" : leader ? "받은 결재 내역" : "내 상신 내역"}</h1>
                </div>
                {reportId && <div className="report-detail-actions">
                    <Link className="btn-line sm" to={editing ? detailPath : base}>{editing ? "결재 상세로" : "목록으로"}</Link>
                    {canRequestEvidence && <button className="btn-line sm" type="button" onClick={requestEvidence}
                        disabled={evidenceRequest?.pending}>
                        {evidenceRequest?.pending ? "요청 중…" : "고객 재소명 요청"}
                    </button>}
                    {revisionAvailable && !editing && <Link className="btn report-revise" to={revisionPath}>재상신 보고서 작성</Link>}
                </div>}
            </div>
            {!reportId && state?.resubmitted && <p className="box pad" role="status">보고서를 재상신했습니다.</p>}
            {evidenceRequest?.sent && <p className="box pad" role="status">{SERVER_EVIDENCE
                ? "고객에게 재소명 요청을 보냈습니다." : "예시 화면에서 재소명 요청을 확인했습니다."}</p>}
            {evidenceRequest?.error && <p className="box pad error" role="alert">{evidenceRequest.error}</p>}
            {!current && <p className="box pad" role="status">결재 내역을 불러오는 중입니다.</p>}
            {current?.error && <section className="box pad report-history-error">
                <p className="error" role="alert">{current.error}</p>
                {SERVER_EVIDENCE && <button className="btn-line sm" type="button" onClick={() => {
                    setResult(null);
                    setAttempt(value => value + 1);
                }}>다시 조회</button>}
            </section>}
            {editing && <ReviewPanel
                review={{
                    eventId: report.id, stage: "반려", report: { ...report, opinion: detail.opinion, comment: detail.comment },
                    leaders: [{ id: 1, name: report.leader }], reviewable: true, analysis: { status: "COMPLETE" },
                    requestedAt: report.draftedAt, risk: "고위험", trade: "이체", amount: "150000",
                }}
                hasFiles
                submitDraft={draft => resubmitExampleReport(detail, draft)}
                done={() => navigate(base, { replace: true, state: { resubmitted: true } })}
            />}
            {current?.data && (reportId ? <HistoryDetail detail={current.data} />
                : <HistoryList key={initialStatus} initialStatus={initialStatus} reports={current.data} base={base} leader={leader} />)}
        </>
    );
}

export default function ReportHistory({ leader = false }) {
    const { reportId } = useParams();
    return <HistoryView key={reportId ?? "list"} reportId={reportId} leader={leader} />;
}
