import { useState } from "react";
import client, { errorText } from "../../../api/client";
import SignBox from "../../../components/staff/SignBox";
import "./reviewPanel.css";

export default function ReviewPanel({ review, leader, path, hasFiles, done }) {
    const { eventId, stage, report, leaders } = review;
    const [busy, setBusy] = useState(false);
    const [error, setError] = useState("");
    const [findings, setFindings] = useState([]);
    const [signature, setSignature] = useState("");
    const [opinion, setOpinion] = useState(leader ? "" : report?.opinion ?? "");
    const [leaderId, setLeaderId] = useState("");
    const [action, setAction] = useState("");
    const [verdict, setVerdict] = useState("");
    const editable = !leader && hasFiles && ["소명도착", "검토중", "반려"].includes(stage);
    const canRequest = !leader && ["탐지", "검토중", "동결", "소명도착", "반려", "기한초과"].includes(stage);
    const canDecide = leader && report?.status === "대기" && stage === "상신";
    const pendingRelease = report?.status === "승인" && report.action === "해제" && stage === "상신";

    async function send(route, body) {
        if (busy) return;
        setBusy(true);
        setError("");
        try {
            const { data } = await client.post(path + "/" + route, body, { params: { eventId } });
            if (route === "compare") setFindings(data.findings);
            else done();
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
        <h2>{pendingRelease ? "해제 승인 · 원장 처리 대기" : stage} · {review.risk}</h2>
        <p>{review.requestedAt.replace("T", " ")} · {review.trade} {Number(review.amount).toLocaleString("ko-KR")}원</p>
        {report && <article>
            <h3>{report.number} · {report.version}차 · {report.status} · {report.action}</h3>
            <p>{report.author} → {report.leader}</p>
            {report.verdict && <p>담당자 판정 · {report.verdict}</p>}
            <p>{report.opinion}</p>
            {report.comment && <p>결재 의견 · {report.comment}</p>}
        </article>}
        <fieldset disabled={busy}>
            {canRequest && <button className="btn-line" onClick={() => {
                if (window.confirm("회원에게 서류 제출을 요청하고 기한을 지금부터 72시간으로 설정할까요?")) send("request");
            }}>{hasFiles ? "재소명 요청" : "소명 요청"}</button>}
            {editable && <>
                <button className="btn-line" onClick={() => send("compare")}>최신 소명 AI 대조</button>
                {findings.map((f, index) => <article key={index}>
                    <strong>{f.item} · {f.verdict}</strong>
                    <p>{f.reason}</p>
                    {f.evidence.map((e, i) => <p key={i}>#{e.fileId} · {e.page}쪽 “{e.quote}”</p>)}
                </article>)}
                <h3>담당자 검토 의견</h3>
                <p>AI 결과는 참고용입니다. 원본과 거래 내용을 확인하고 직접 판정해 주세요.</p>
                <select aria-label="종합 판정" value={verdict} onChange={e => setVerdict(e.target.value)}>
                    <option value="">종합 판정 선택</option>
                    <option>일치</option><option>불일치</option><option>확인불가</option>
                </select>
                <select aria-label="조치" value={action} onChange={e => setAction(e.target.value)}>
                    <option value="">조치 선택</option><option>해제</option><option>동결유지</option>
                </select>
                <select aria-label="결재자" value={leaderId} onChange={e => setLeaderId(e.target.value)}>
                    <option value="">결재 팀장 선택</option>
                    {leaders.map(l => <option key={l.id} value={l.id}>{l.name} · {l.id}</option>)}
                </select>
            </>}
            {(editable || canDecide) && <>
                <textarea rows={4} maxLength={4000} value={opinion} onChange={e => setOpinion(e.target.value)}
                    placeholder={leader ? "결재 의견 (반려 시 필수)" : "판정 근거 및 조치 사유 (필수)"} />
                <label>마우스로 서명해 주세요</label>
                <SignBox onChange={setSignature} />
                {editable && <button className="btn" disabled={!action || !leaderId || !verdict || !opinion.trim() || !signature}
                    onClick={() => send("reports", { eventId, leaderId: Number(leaderId), action, verdict, opinion, signature })}>
                    {report ? "수정 후 재상신" : "결재 상신"}</button>}
                {canDecide && <>
                    <button className="btn-red" disabled={!opinion.trim() || !signature} onClick={() => decide(false)}>반려</button>
                    <button className="btn" disabled={!signature} onClick={() => decide(true)}>승인</button>
                </>}
            </>}
        </fieldset>
        {busy && <p role="status">처리 중입니다.</p>}
        {error && <p role="alert">{error}</p>}
    </section>;
}
