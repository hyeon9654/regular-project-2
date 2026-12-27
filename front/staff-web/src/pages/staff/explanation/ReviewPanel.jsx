import { useEffect, useState } from "react";
import client, { errorText } from "../../../api/client";
import SignBox from "../../../components/staff/SignBox";
import Tag from "../../../components/Tag";
import "./reviewPanel.css";

export default function ReviewPanel({ review, leader, path, hasFiles, done, submitDraft }) {
    const { eventId, stage, report, leaders, hadFreeze } = review;
    const [busy, setBusy] = useState(false);
    const [error, setError] = useState("");
    const [analysis, setAnalysis] = useState(review.analysis);
    const [signature, setSignature] = useState("");
    const [opinion, setOpinion] = useState(leader ? "" : report?.opinion ?? "");
    const [leaderId, setLeaderId] = useState("");
    const [action, setAction] = useState("");
    const [verdict, setVerdict] = useState("");
    const analysisUnavailable = analysis?.status === "UNAVAILABLE";
    const analyzing = ["QUEUED", "RUNNING"].includes(analysis?.status);
    const reviewable = !leader && hasFiles && review.reviewable;
    const editable = reviewable && !analyzing && !analysisUnavailable && !review.resubmissionRequested;
    const canRequest = !leader && !analyzing && review.canRequest;
    const canDecide = leader && report?.status === "대기" && stage === "상신";
    const pendingRelease = report?.status === "승인" && report.action === "해제" && stage === "상신";
    const stageLabel = pendingRelease ? "해제 승인 · 처리 대기" : stage;

    useEffect(() => {
        if (!analyzing && !analysisUnavailable) return;
        let active = true;
        let timer;
        async function refresh() {
            try {
                const { data } = await client.get(path, { params: { leader } });
                if (!active) return;
                if (data.eventId !== eventId) {
                    done();
                    return;
                }
                setAnalysis(data.analysis);
                if (!["QUEUED", "RUNNING", "UNAVAILABLE"].includes(data.analysis?.status)) return;
            } catch {
                if (!active) return;
            }
            timer = setTimeout(refresh, 3000);
        }
        timer = setTimeout(refresh, 3000);
        return () => { active = false; clearTimeout(timer); };
    }, [analysisUnavailable, analyzing, done, eventId, leader, path]);

    async function send(route, body) {
        if (busy) return;
        setBusy(true);
        setError("");
        try {
            if (route === "reports" && submitDraft) await submitDraft(body);
            else await client.post(path + "/" + route, body, { params: { eventId } });
            if (route === "compare") setAnalysis({ status: "QUEUED" });
            else if (route === "request") done(hadFreeze || hasFiles ? "재소명 요청을 보냈습니다." : "소명 요청을 보냈습니다.");
            else done(leader ? body.approve
                ? report.action === "해제" ? "해제 보고서를 승인했습니다." : "동결유지 보고서를 승인했습니다."
                : "보고서를 반려했습니다." : undefined, route);
        } catch (e) {
            setError(errorText(e));
        } finally {
            setBusy(false);
        }
    }

    function decide(approve) {
        if (window.confirm(approve ? report.action + " 의견을 승인하시겠습니까?" : "작성자에게 반려하시겠습니까?")) {
            send("reports/" + report.id + "/decision", { approve, comment: opinion, signature });
        }
    }

    return <section className="box pad review-panel">
        <div className="row review-heading">
            <h2>{leader ? "이상거래 처리 보고서" : "판정 및 조치"}</h2>
            <Tag>{stageLabel}</Tag>
        </div>
        <dl className="kv3 review-facts">
            <div><dt>위험 수준</dt><dd>{review.risk}</dd></div>
            <div><dt>출금 계좌 상태</dt><dd>{review.frozen == null ? "미확인" : review.frozen ? "동결" : "동결 없음"}</dd></div>
            <div><dt>거래</dt><dd>{review.trade} {review.amount.replace(/\B(?=(\d{3})+(?:\.|$))/g, ",")}원</dd></div>
        </dl>
        <p className="num gray">요청 {review.requestedAt.replace("T", " ")}</p>
        {review.deadlineFreeze && <p>동결 사유 · 소명 제출 기한 상실{review.deadline && (
            <> · 제출 기한 <time dateTime={review.deadline}>{review.deadline.replace("T", " ")}</time></>
        )}</p>}
        <dl className="kv3 review-facts">
            <div><dt>검토 직원</dt><dd>{report ? `${report.author} (${report.authorNo})` : "검토 기록 없음"}
                {report?.draftedAt && <><br /><time dateTime={report.draftedAt}>{report.draftedAt.replace("T", " ")}</time></>}
            </dd></div>
            <div><dt>{report?.decidedAt ? "결재 직원" : "지정 결재자"}</dt>
                <dd>{report ? `${report.leader} (${report.leaderNo})` : "미지정"}
                    {report?.decidedAt && <><br /><time dateTime={report.decidedAt}>{report.decidedAt.replace("T", " ")}</time></>}
                </dd>
            </div>
        </dl>
        {report && <article>
            <h3>{report.number} · {report.version}차 · {report.status} · {report.action}</h3>
            {report.verdict && <p>담당자 판정 · {report.verdict}</p>}
            <p>{report.opinion}</p>
            {report.comment && <p>결재 의견 · {report.comment}</p>}
        </article>}
        {review.resubmissionRequested && !leader && <p>동결유지 보고서가 반려됐습니다. 재소명을 요청해 주세요.</p>}
        {analyzing && <p role="status">제출한 서류를 분석 중입니다.</p>}
        {analysis?.status === "FAILED" && <p>서류 분석에 실패했습니다. 다시 분석하거나 원본을 직접 검토해 주세요.</p>}
        {analysisUnavailable && <p>분석 상태를 조회할 수 없습니다. 원본은 열람할 수 있으며, 보고서 상신은 분석 상태 확인 후 가능합니다.</p>}
        {analysis?.result && <section className="review-findings" aria-label="AI 소명 분석">
            <h3>항목별 판정</h3>
            <p>{analysis.result.documentSummary}</p>
            <table className="table">
                <thead><tr><th scope="col">항목</th><th scope="col">판정 근거</th><th scope="col">판정</th></tr></thead>
                <tbody>{analysis.result.findings.map((finding, index) => <tr key={index}>
                    <td>{finding.item}</td>
                    <td>{finding.reason}{finding.evidence.map((e, i) =>
                        <small key={i}>#{e.fileId} · {e.page}쪽 “{e.quote}”</small>)}</td>
                    <td><Tag>{finding.verdict}</Tag></td>
                </tr>)}</tbody>
            </table>
        </section>}
        <fieldset disabled={busy}>
            {review.risk === "저위험" && review.canCloseFalsePositive && <button className="btn-line" onClick={() => {
                if (window.confirm("오탐으로 종결하고 거래 보류를 해제할까요?")) send("false-positive");
            }}>오탐종결</button>}
            {canRequest && <button className="btn-line" onClick={() => {
                if (window.confirm("회원에게 서류 제출을 요청하고 기한을 지금부터 72시간으로 설정할까요?")) send("request");
            }}>{hadFreeze || hasFiles ? "재소명 요청" : "소명 요청"}</button>}
            {reviewable && !review.resubmissionRequested && (!analysis || analysis.status === "FAILED") &&
                <button className="btn-line" onClick={() => send("compare")}>서류 분석 재요청</button>}
            {editable && <>
                <h3>담당자 검토 의견</h3>
                <p>AI 결과는 참고용입니다. 원본과 거래 내용을 확인하고 직접 판정해 주세요.</p>
                <select aria-label="종합 판정" value={verdict} onChange={e => setVerdict(e.target.value)}>
                    <option value="">종합 판정 선택</option>
                    <option>일치</option><option>불일치</option><option>확인불가</option>
                </select>
                <select aria-label="조치" value={action} onChange={e => setAction(e.target.value)}>
                    <option value="">조치 선택</option><option value="해제">{hadFreeze ? "동결해제" : "해제"}</option><option>동결유지</option>
                </select>
                <select aria-label="결재자" value={leaderId} onChange={e => setLeaderId(e.target.value)}>
                    <option value="">결재 팀장 선택</option>
                    {leaders.map(l => <option key={l.id} value={l.id}>{l.name} · {l.id}</option>)}
                </select>
            </>}
            {(editable || canDecide) && <>
                <label htmlFor="review-opinion">{leader ? "결재 의견" : "판정 근거 및 조치 사유"}</label>
                <textarea id="review-opinion" className="textarea" rows={4} maxLength={4000} value={opinion} onChange={e => setOpinion(e.target.value)}
                    placeholder={leader ? "결재 의견 (반려 시 필수)" : "판정 근거 및 조치 사유 (필수)"} />
                <p>{leader ? "결재자 서명" : "기안자 서명"}</p>
                <SignBox onChange={setSignature} />
                <div className="btns review-actions">
                {editable && <button className="btn" disabled={!action || !leaderId || !verdict || !opinion.trim() || !signature}
                    onClick={() => send("reports", { eventId, leaderId: Number(leaderId), action, verdict, opinion, signature })}>
                    {report?.status === "반려" ? "수정 후 재상신" : "결재 상신"}</button>}
                {canDecide && <>
                    <button className="btn-red" disabled={!opinion.trim() || !signature} onClick={() => decide(false)}>반려</button>
                    <button className="btn" disabled={!signature} onClick={() => decide(true)}>승인</button>
                </>}
                </div>
            </>}
        </fieldset>
        {busy && <p role="status">처리 중입니다.</p>}
        {error && <p role="alert">{error}</p>}
    </section>;
}
