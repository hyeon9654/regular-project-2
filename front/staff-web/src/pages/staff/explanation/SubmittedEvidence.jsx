import { useEffect, useState } from "react";
import { Link, useLocation, useParams, useNavigate, useOutletContext } from "react-router-dom";
import client, { errorText } from "../../../api/client";
import ReviewPanel from "./ReviewPanel";
import { downloadEvidence, reviewFiles, staffReviewQueue } from "../../../api/staffApi";
import Tag from "../../../components/Tag";
import { needsRiskReview, riskReviewGroups } from "../../../utils/riskReview";

const dashboardCards = [
    { label: "소명서류 도착", stage: "소명도착", href: "/evidence" },
    { label: "결재 진행 중", stage: "상신", href: "/alerts" },
];
const closedStages = new Set(["홀딩해제", "동결해제", "동결유지", "오탐종결"]);
const dayMillis = 24 * 60 * 60 * 1000;

export default function SubmittedEvidence({ leader = false, view = "evidence", riskGroup }) {
    const { caseNo } = useParams();
    const dashboard = view === "dashboard";
    const base = riskGroup?.path ?? (leader ? "/approvals" : view === "alerts" || dashboard ? "/alerts" : "/evidence");
    const { refreshRiskCount } = useOutletContext();
    const navigate = useNavigate();
    const { state, search } = useLocation();
    const params = new URLSearchParams(search);
    const deadlineFreezeOnly = !leader && view === "alerts" && params.get("freeze") === "deadline";
    const revisionReport = !leader && caseNo && !riskGroup && view === "evidence" ? params.get("revise") : null;
    const revisionSource = "/my-submissions/" + encodeURIComponent(revisionReport ?? "");
    const [revision, refresh] = useState(0);
    const [claiming, setClaiming] = useState(null);
    const [visibleCount, setVisibleCount] = useState(12);
    const [stageFilter, setStageFilter] = useState("");
    const [riskFilter, setRiskFilter] = useState("");
    const [period, setPeriod] = useState("7");
    const path = "/api/staff/reviews" + (caseNo ? "/" + encodeURIComponent(caseNo) : "");
    const claim = async (no) => {
        setClaiming(no);
        setDownloadError("");
        try {
            await client.post(path + "/" + encodeURIComponent(no) + "/claim");
            navigate(base + "/" + encodeURIComponent(no) + search);
        } catch (error) {
            setDownloadError(errorText(error));
            refresh(value => value + 1);
        } finally {
            setClaiming(null);
        }
    };
    const [result, setResult] = useState(null);
    const [downloadError, setDownloadError] = useState("");
    const [actionMessage, setActionMessage] = useState(null);

    useEffect(() => {
        let active = true;
        const request = !caseNo && !leader ? staffReviewQueue()
            : client.get(path, { params: { leader } }).then(response => response.data);
        request.then(async data => {
            const rows = caseNo ? await reviewFiles(caseNo) : data;
            if (active) setResult({ caseNo, rows, review: caseNo && data, fetchedAt: Date.now() });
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
    const alerts = !caseNo && view === "alerts";
    const evidence = !caseNo && !leader && !riskGroup && view === "evidence";
    const now = current?.fetchedAt;
    const rows = (current?.rows ?? []).filter(row => {
        if (!caseNo && riskGroup) return needsRiskReview(row, riskGroup);
        if (evidence) return row.progressStage === "소명도착";
        if (!alerts) return true;
        if (deadlineFreezeOnly && !row.deadlineFreeze) return false;
        if (riskFilter && row.riskLevel !== riskFilter) return false;
        if (deadlineFreezeOnly || period === "all") return true;
        const detectedAt = Date.parse(row.detectedAt);
        return detectedAt >= now - Number(period) * dayMillis && detectedAt <= now;
    });
    const stageCounts = new Map();
    for (const row of rows) {
        stageCounts.set(row.stage, (stageCounts.get(row.stage) ?? 0) + 1);
    }
    const activeRows = rows.filter(row => row.needsRevision || !closedStages.has(row.stage));
    const listRows = !evidence && stageFilter ? rows.filter(row => row.stage === stageFilter)
        : [...activeRows, ...rows.filter(row => !row.needsRevision && closedStages.has(row.stage))];
    const submissions = new Map();
    if (caseNo && current?.rows) {
        for (const row of rows) {
            if (!submissions.has(row.explanationNo)) submissions.set(row.explanationNo, []);
            submissions.get(row.explanationNo).push(row);
        }
    }
    const report = current?.review?.report;
    const staleRevision = revisionReport && current?.review &&
        (String(report?.id) !== revisionReport || report?.status !== "반려");
    const title = caseNo ? revisionReport ? "보고서 재상신" : leader ? "최종 결재" : view === "alerts" || riskGroup ? "이상거래 상세 보고" : "소명서류 확인"
        : riskGroup ? riskGroup.label + " 검토" : dashboard ? "내 업무" : leader ? "상신된 서류 알림 로그"
            : deadlineFreezeOnly ? "기한상실 동결 사건"
                : view === "alerts" ? "이상거래 탐지 알림 로그" : "소명서류";
    const empty = leader ? "결재 대기 중인 보고서가 없습니다." : "조회할 수 있는 사건이 없습니다.";

    return (
        <>
            <div className="title-box">
                <div className="left">{caseNo && <span className="num">{caseNo}</span>}<h1>{title}</h1></div>
                {caseNo && (revisionReport
                    ? <Link className="btn-line sm" to={revisionSource}>결재 상세로</Link>
                    : <Link className="btn-line sm" to={base + search}>목록으로</Link>)}
                {alerts && <Link className="btn-line sm" to={deadlineFreezeOnly ? base : base + "?freeze=deadline"}
                    onClick={() => { setStageFilter(""); setRiskFilter(""); setVisibleCount(12); }}>
                    {deadlineFreezeOnly ? "전체 이상거래 목록" : "기한상실 동결 사건"}
                </Link>}
            </div>
            {!caseNo && state?.message && <p className="box pad" role="status">{state.message}</p>}
            {caseNo && actionMessage?.caseNo === caseNo &&
                <p className="box pad" role="status">{actionMessage.message}</p>}
            {!current && <p className="box pad" role="status">사건을 불러오는 중입니다.</p>}
            {current?.error && <section className="box pad">
                <p className="error" role="alert">{current.error}</p>
                <div><button className="btn-line sm" onClick={() => refresh(value => value + 1)}>다시 조회</button></div>
            </section>}
            {downloadError && <p className="box pad error" role="alert">{downloadError}</p>}
            {dashboard && current?.rows && <div className="kpi">
                {riskReviewGroups.map(group => <Link key={group.path} to={group.path}>
                    <span>{group.label}</span><b className="num">{rows.filter(row => needsRiskReview(row, group)).length}건</b>
                </Link>)}
                {dashboardCards.map(({ label, href, stage }) => <Link key={label} to={href}>
                    <span>{label}</span><b className="num">{rows.filter(row => row.stage === stage).length}건</b>
                </Link>)}
            </div>}
            {!caseNo && current?.rows && <div className="cols">
              <section className="box w3">
                {dashboard
                    ? <div className="box-head"><h2>진행 중인 사건</h2><Link className="link" to="/alerts">전체 보기</Link></div>
                    : <div className="box-head">
                        <span>총 {rows.length}건</span>
                        {!evidence && <div className="review-filters">
                        {alerts && <select className="input review-stage-filter" aria-label="위험군"
                            value={riskFilter} onChange={event => {
                                setRiskFilter(event.target.value);
                                setVisibleCount(12);
                            }}>
                            <option value="">전체 위험군</option>
                            <option value="저위험">저위험</option>
                            <option value="고위험">고위험</option>
                        </select>}
                        {alerts && !deadlineFreezeOnly && <select className="input review-stage-filter" aria-label="탐지 기간"
                            value={period} onChange={event => {
                                setPeriod(event.target.value);
                                setVisibleCount(12);
                            }}>
                            <option value="7">최근 7일</option>
                            <option value="30">최근 30일</option>
                            <option value="90">최근 90일</option>
                            <option value="all">전체 기간</option>
                        </select>}
                        <select className="input review-stage-filter" aria-label="처리 단계"
                            value={stageFilter} onChange={event => {
                                setStageFilter(event.target.value);
                                setVisibleCount(12);
                            }}>
                            <option value="">전체 단계</option>
                            {stageFilter && !stageCounts.has(stageFilter) &&
                                <option value={stageFilter}>{stageFilter} (0건)</option>}
                            {[...stageCounts].map(([stage, count]) =>
                                <option key={stage} value={stage}>{stage} ({count}건)</option>)}
                        </select>
                        </div>}
                    </div>}
                <div className={dashboard ? "review-queue-scroll" : undefined}
                    role={dashboard ? "region" : undefined} aria-label={dashboard ? "진행 중인 사건 목록" : undefined}
                    tabIndex={dashboard ? 0 : undefined}>
                <table className="table review-queue">
                    <thead><tr><th scope="col">사건번호</th><th scope="col">위험군</th><th scope="col">처리 단계</th><th scope="col" className="right">다음 할 일</th></tr></thead>
                    <tbody>
                        {(dashboard ? activeRows : listRows).length === 0 && <tr><td colSpan={4}>
                            {dashboard ? "진행 중인 사건이 없습니다." : stageFilter ? "해당 단계의 사건이 없습니다." : empty}
                        </td></tr>}
                        {(dashboard ? activeRows : listRows.slice(0, visibleCount)).map(row => <tr key={row.caseNo}
                            className={["상신", "소명도착"].includes(row.stage) ? "on" : undefined}>
                            <td className="num">{row.caseNo}</td>
                            <td>{row.riskLevel ?? "—"}</td>
                            <td><Tag color={leader && row.stage === "상신" ? "or" : undefined}>
                                {leader && row.stage === "상신" ? "결재 대기" : row.stage}
                                {row.deadlineFreeze && " · 기한상실"}
                            </Tag></td>
                            <td className="right">{row.stage === "미배정"
                                ? <button className="link" disabled={claiming !== null} onClick={() => claim(row.caseNo)}>
                                    {claiming === row.caseNo ? "배정 중" : "담당하기"}
                                </button>
                                : <Link className="link" to={base + "/" + encodeURIComponent(row.caseNo) + search}>
                                    {leader ? "결재하기" : !riskGroup && view === "evidence" ? "소명서류 확인" : "상세 보기"}
                                </Link>}</td>
                        </tr>)}
                    </tbody>
                </table>
                </div>
                {!dashboard && visibleCount < listRows.length && <button type="button" className="more"
                    onClick={() => setVisibleCount(count => count + 12)}>사건 더 보기</button>}
              </section>
              {dashboard && <section className="box w2">
                  <div className="box-head"><h2>처리 현황</h2></div>
                  <dl className="kv job-list">
                      {dashboardCards.filter(card => card.stage).map(({ label, stage }) => <div key={stage}>
                          <dt><Link className="link" to={stage === "상신" ? "/my-submissions?status=" + encodeURIComponent("대기")
                              : "/evidence"}>{label}</Link></dt>
                          <dd className="num">{rows.filter(row => row.stage === stage).length}건</dd>
                      </div>)}
                  </dl>
              </section>}
            </div>}
            {staleRevision && <p className="box pad" role="status">보고서 상태가 변경되었습니다. 내 상신 내역에서 최신 보고서를 확인해 주세요.</p>}
            {revisionReport && current?.review && !staleRevision &&
                !current.review.reviewable && !current.review.resubmissionRequested &&
                <p className="box pad" role="status">재소명 서류가 접수되면 보고서를 수정해 다시 상신할 수 있습니다.</p>}
            {current?.review && !staleRevision && <div className={leader ? "review-columns review-columns-leader" : "review-columns"}>
                <section className="box pad review-submissions">
                    <h2>회원 제출 내용</h2>
                    {submissions.size === 0 && <p className="gray">제출된 소명서류가 없습니다.</p>}
                {[...submissions].map(([number, files]) => (
                    <section className="review-submission" key={number}>
                        <h3 className="num">{number}</h3>
                        <div className="say"><small>거래 상대와의 관계</small><b>{files[0].relationship}</b></div>
                        <div className="say"><small>거래 경위</small><span style={{ whiteSpace: "pre-wrap" }}>{files[0].narrative}</span></div>
                        <ul className="file-list">{files.map((file) => (
                            <li key={file.fileId}><button type="button" className="btn-line" onClick={() => save(file)}>
                                #{file.fileId} {file.fileName} 다운로드
                            </button></li>
                        ))}</ul>
                    </section>
                ))}
                </section>
                <ReviewPanel key={caseNo + ":" + revision} leader={leader}
                    review={current.review} path={path} hasFiles={submissions.size > 0}
                    done={(message, operation) => {
                        if (!leader) refreshRiskCount();
                        if (leader) navigate(base, { replace: true, state: { message } });
                        else if (revisionReport && operation === "reports") {
                            navigate("/my-submissions", { replace: true, state: { resubmitted: true } });
                        }
                        else {
                            setActionMessage(message ? { caseNo, message } : null);
                            setResult(null);
                            refresh(revision + 1);
                        }
                    }} />
            </div>}
        </>
    );
}

function errorMessage(error) {
    if ([401, 403].includes(error.response?.status)) return "서버 직원 로그인이 필요하거나 조회 권한이 없습니다.";
    if (error.response?.status === 404) return "사건을 조회할 수 없습니다. 담당 여부 또는 결재 상태를 확인해 주세요.";
    return errorText(error);
}
