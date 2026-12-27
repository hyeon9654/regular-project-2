const author = "김하늘";
const leader = "박지훈";

export const exampleReportHistory = [
    {
        report: {
            id: 103, number: "RP-20261227-015", version: 1, caseNo: "CA-20261227-015",
            status: "대기", action: "해제", author, leader,
            draftedAt: "2026-12-27T14:35:00", decidedAt: null,
        },
        authorNo: "20190412", leaderNo: "20120301",
        opinion: "거래 신청 금액과 제출 증빙 금액이 일치하여 거래 보류 해제를 요청합니다.",
        comment: null,
    },
    {
        report: {
            id: 102, number: "RP-20261227-014", version: 1, caseNo: "CA-20261227-014",
            status: "반려", action: "해제", author, leader,
            draftedAt: "2026-12-27T10:10:00", decidedAt: "2026-12-27T11:20:00",
        },
        authorNo: "20190412", leaderNo: "20120301",
        opinion: "제출된 거래 내역을 확인했으며 거래 보류 해제를 요청합니다.",
        comment: "거래 목적을 확인할 수 있는 추가 증빙을 검토한 뒤 다시 상신해 주세요.",
    },
    {
        report: {
            id: 101, number: "RP-20261226-008", version: 1, caseNo: "CA-20261226-008",
            status: "승인", action: "동결유지", author, leader,
            draftedAt: "2026-12-26T13:05:00", decidedAt: "2026-12-26T16:48:00",
        },
        authorNo: "20190412", leaderNo: "20120301",
        opinion: "제출 자료에서 거래 목적을 확인하기 어려워 계좌 동결 유지를 요청합니다.",
        comment: "검토 의견을 승인합니다. 추가 소명 자료 접수 시 재검토해 주세요.",
    },
];

const historyKey = "example.reportHistory.revisions";

export function loadExampleReportHistory() {
    const revisions = JSON.parse(sessionStorage.getItem(historyKey) ?? "[]");
    return [...revisions, ...exampleReportHistory];
}

export function resubmitExampleReport(detail, { action, opinion }) {
    const history = loadExampleReportHistory();
    const revisions = history.slice(0, history.length - exampleReportHistory.length);
    const submitted = {
        ...detail,
        report: {
            ...detail.report,
            id: Math.max(...history.map(item => item.report.id)) + 1,
            version: detail.report.version + 1,
            status: "대기",
            action,
            draftedAt: new Date().toLocaleString("sv-SE", { timeZone: "Asia/Seoul" }).replace(" ", "T"),
            decidedAt: null,
        },
        opinion,
        comment: null,
    };
    sessionStorage.setItem(historyKey, JSON.stringify([submitted, ...revisions]));
}
