export const riskReviewGroups = [
    { riskLevel: "저위험", label: "저위험군", path: "/low-risk-review" },
    { riskLevel: "고위험", label: "고위험군", path: "/high-risk-review" },
];

const reviewStages = new Set(["탐지", "소명도착"]);
const closedExampleStages = new Set(["오탐종결", "승인", "해제", "홀딩해제"]);

export const needsRiskReview = (row, group) =>
    row.riskLevel === group.riskLevel &&
    (group.riskLevel === "고위험" ? row.progressStage === "소명도착" : reviewStages.has(row.progressStage));

export const exampleRiskReview = (row, group) =>
    (row.risk >= 80 ? "고위험" : "저위험") === group.riskLevel &&
    (group.riskLevel === "고위험" ? row.stage === "소명도착" : !closedExampleStages.has(row.stage));
