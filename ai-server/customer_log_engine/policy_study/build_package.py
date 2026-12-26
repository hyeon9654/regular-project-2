"""Slide material as one folder and ZIP, taken from the stored results so that no number is typed by hand.

python -m customer_log_engine.policy_study.build_package <new output folder> <folder with test logs>
"""
import argparse
import csv
import hashlib
import json
import shutil
from pathlib import Path

import pandas as pd

from ..examples.slide_cases import rows as engine_cases

ENGINE = Path(__file__).resolve().parents[1]
SHADOW = ENGINE.parent / "hybrid_fds"
RESULTS = ENGINE / "results"
WITHDRAWN = "90_WITHDRAWN_DO_NOT_USE"
CODE = {"customer_log_engine": [
    "validators.py", "customer_profile.py", "rule_engine.py", "rules/transactions.py", "policy_study/policies.py",
    "policy_study/bias.py", "policy_study/worlds.py", "policy_study/worlds.json", "policy_study/evaluate_worlds.py",
    "personal_study/features.py", "personal_study/train.py", "personal_study/final.py", "personal_study/plan.json",
    "examples/slide_cases.py"],
    "hybrid_fds": ["shadow_queue.py", "shadow_worker.py", "runtime.py", "context_adapter.py", "report.py"],
    "": ["start.py", "worker_supervisor.py"]}
REPOSITORY = ENGINE.parents[1]
JAVA = "external-server/src/main/java/external/transfer"


def slide_numbers():
    """slide, item, value, 95 percent interval, unit, source file, row in that file"""
    out = []

    def add(slide, item, value, unit, source, row, low=None, high=None):
        out.append({"slide": slide, "item": item, "value": value, "low_95": low, "high_95": high, "unit": unit,
                    "source": source, "row": row})

    name = "bias_study/tx05_by_time.csv"
    table = pd.read_csv(RESULTS / name).set_index(["dataset", "scope", "anomalies"])
    for data, group, item in (("DEV-411", "ALL_ANOMALIES", "TX05 신호 배수: 원본"),
                              ("DEV-411-NOSHIFT", "ALL_ANOMALIES", "TX05 신호 배수: 정상거래의 이동 제거"),
                              ("DEV-411-EQUAL", "ALL_ANOMALIES", "TX05 신호 배수: 정상과 이상을 똑같이 이동"),
                              ("NOVEL-613", "TIME_UNCHANGED", "TX05 신호 배수: NOVEL 시각 불변 이상거래"),
                              ("V8-fit", "TIME_UNCHANGED", "TX05 신호 배수: V8 시각 불변 이상거래")):
        r = table.loc[(data, "TRANSFER", group)]
        add("4-4", item, round(r.rate_ratio, 2), "배", name, f"{data} TRANSFER {group}", round(r.rate_ratio_95_low, 2), round(r.rate_ratio_95_high, 2))
    name = "bias_study/independent_policies.csv"
    table = pd.read_csv(RESULTS / name).set_index(["dataset", "policy"])
    for data, share in (("T00", "0%"), ("T10", "10%"), ("T25", "25%, 판정 기준"), ("T50", "50%"),
                        ("T25_ROUTINE_CHANGE", "25%, 정상 고객 15%의 생활 시간 변화")):
        r = table.loc[(data, "V2_TX05")]
        add("4-4", f"독립 자료, 시간 이상 {share}: V2 기준만 낮춘 것보다 더 찾은 이상거래", round(r.gain_tp_same_alerts), "건", name,
            f"{data} V2_TX05", round(r.gain_tp_same_alerts_95_low), round(r.gain_tp_same_alerts_95_high))
    r = table.loc[("T25", "V2_TX05")]
    add("4-4", "독립 자료의 이체", int(r.n), "건", name, "T25 V2_TX05")
    add("4-4", "독립 자료의 이상거래", int(r.positives), "건", name, "T25 V2_TX05")
    name = "bias_study/v2_reproduction.json"
    for key, values in json.loads((RESULTS / name).read_text(encoding="utf-8")).items():
        if isinstance(values, dict):
            for cell, value in values.items():
                add("4-6", f"V2 재현 {key.replace('threshold_', '임계값 ')} {cell.upper()}", value, "건", name, key)
    name = "personal_study/personal_pairs.csv"
    table = pd.read_csv(RESULTS / name).set_index(["set", "slice", "a", "b"])
    neutral = "FINAL_T10_PEER_NEUTRAL"
    for a, b, data, part, item in (
            ("M2", "M1", "FINAL_T10", "ALL", "H1 M2−M1: 기본 자료"),
            ("M2", "M1", "FINAL_T00", "ALL", "H1 M2−M1: 시간 이상 없음"),
            ("M2", "M1", "FINAL_T10", "TRAINED_WITHOUT_PERSONAL_JUMP", "H1 M2−M1: 개인 금액 급증 유형 제외"),
            ("M2", "M1", neutral, "TRAINED_WITHOUT_LINK", "H1 M2−M1: 수취인 중립에서 학습하고 평가"),
            ("M2", "M1", neutral, "ALL", "일반화 실패 M2−M1: 기본 자료로 학습하고 수취인 중립에서 평가"),
            ("M2", "M3", "FINAL_T10", "ALL", "H2 M2−M3: 기본 자료"),
            ("M2", "M3", neutral, "TRAINED_WITHOUT_LINK", "H2 참고 M2−M3: 수취인 중립"),
            ("M2", "M1", "FINAL_T10", "HISTORY_UNDER_10", "H3 M2−M1: 이력 10건 미만"),
            ("M2", "M2_NO_confidence", "FINAL_T10", "HISTORY_UNDER_10", "H3 신뢰도 피처의 몫: 이력 10건 미만")):
        r = table.loc[(data, part, a, b)]
        add("4-6", item, round(r.more_tp), "건", name, f"{data} {part} {a} {b}", round(r.more_tp_low), round(r.more_tp_high))
    name = "personal_study/personal_models.csv"
    table = pd.read_csv(RESULTS / name).set_index(["set", "slice", "model"])
    for data, part, label in (("FINAL_T10", "ALL", "기본 자료"), (neutral, "TRAINED_WITHOUT_LINK", "수취인 중립")):
        for model in ("M0", "M1", "M2", "M3", "M4", "M5"):
            r, where = table.loc[(data, part, model)], f"{data} {part} {model}"
            add("부록", f"{label} {model}: 찾은 이상거래", round(r.tp_at_alerts), "건", name, where)
            add("부록", f"{label} {model}: 재현율", round(100 * r.recall_at_alerts, 1), "%", name, where,
                round(100 * r.recall_at_alerts_low, 1), round(100 * r.recall_at_alerts_high, 1))
            add("부록", f"{label} {model}: 정밀도", round(100 * r.precision_at_alerts, 1), "%", name, where)
            add("부록", f"{label} {model}: PR-AUC", round(r.ap, 3), "", name, where)
    name = "service/requests.csv"
    table = pd.read_csv(SHADOW / "results" / "detected_only" / "requests.csv")
    modes = (("off", "검사 끔"), ("before", "변경 전"), ("after", "변경 후"))
    for parallel, way in ((1, "하나씩"), (8, "동시 8건")):
        for mode, state in modes:
            reply = table[(table.parallel == parallel) & (table["mode"] == mode)].reply_ms
            for value, label in ((reply.mean(), "평균"), (reply.quantile(.95), "95백분위")):
                add("4-6", f"이체 응답 {way}, {state}, {label}", float(f"{value:.1f}"), "ms", name,
                    f"mode={mode} parallel={parallel} reply_ms")
    name = "service/summary.csv"
    table = pd.read_csv(SHADOW / "results" / "detected_only" / "summary.csv").groupby(["large_share", "mode"]).sum(numeric_only=True)
    for share, what in ((0, "정상 이체만 600건"), (10, "600건 중 큰 금액 10%"), (100, "모두 큰 금액 600건")):
        for mode, state in modes[1:]:
            r, where = table.loc[(share, mode)], f"large_share={share} mode={mode} (두 줄의 합)"
            add("4-6", f"{what}, {state}: 고객 이력 조회", int(r.history_queries), "건", name, where)
            add("4-6", f"{what}, {state}: V2가 탐지한 거래", int(r.v2_detected), "건", name, where)
            add("4-6", f"{what}, {state}: 탐지된 거래 중 검사 기록", int(r.checks_done - r.checks_of_normal), "건", name, where)
            add("4-6", f"{what}, {state}: 요청당 Redis 명령", float(f"{r.redis_commands / r.requests:.1f}"), "회", name, where)
    return out


def write_rows(path, rows, names):
    with path.open("w", encoding="utf-8-sig", newline="") as file:
        writer = csv.writer(file)
        writer.writerow(names)
        writer.writerows(rows)


def copy(source, target):
    target.parent.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(source, target)


def build(output, logs):
    output.mkdir(parents=True)  # refuses an existing folder instead of mixing versions
    slides = ENGINE / "presentation"
    copy(slides / "PACKAGE_README.md", output / "00_README.md")
    copy(slides / "SLIDE_GUIDE.md", output / "01_SLIDE_GUIDE.md")
    copy(ENGINE / "RESULTS.md", output / "02_FINAL_RESULTS.md")
    copy(ENGINE / "RESEARCH_RECORD.md", output / "03_RESEARCH_RECORD.md")
    copy(SHADOW / "INTEGRATION_PLAN.md", output / "04_INTEGRATION_PLAN.md")
    copy(SHADOW / "results" / "README.md", output / "05_SERVICE_RESULTS.md")
    copy(REPOSITORY / "docs" / "fds-shadow-guide.md", output / "06_RUN_GUIDE.md")
    numbers = slide_numbers()
    write_rows(output / "slide_numbers.csv", [r.values() for r in numbers], numbers[0].keys())
    write_rows(output / "engine_cases.csv", engine_cases(), ["입력", "엔진 결과"])
    for image in sorted(slides.glob("*.png")):
        copy(image, output / "graphs" / image.name)
    for script in ("final_charts.py", "charts.py", "build_package.py"):
        copy(ENGINE / "policy_study" / script, output / "graph_code" / script)
    for part in ("bias_study", "personal_study"):
        for file in sorted((RESULTS / part).iterdir()):
            copy(file, output / "data" / part / file.name)
    for file in sorted((SHADOW / "results" / "detected_only").glob("*.csv")):
        copy(file, output / "data" / "service" / file.name)
    for file in sorted((SHADOW / "results" / "first_connection").iterdir()) + sorted((slides / "first_connection").iterdir()):
        copy(file, output / "before_change" / file.name)
    copy(slides / "core_code.md", output / "code" / "core_code.md")
    for file in ("FdsClient.java", "fds/ShadowJobs.java", "fds/ShadowHistory.java"):
        copy(REPOSITORY / JAVA / file, output / "code" / "java" / Path(file).name)
    for package, files in CODE.items():
        for file in files:
            copy(ENGINE.parent / package / file, output / "code" / package / file)
    for log in sorted(logs.glob("*.md")) + sorted(logs.glob("test_*.txt")):
        copy(log, output / "tests" / log.name)
    copy(ENGINE / "policy_study" / "EARLIER_RESULTS.md", output / WITHDRAWN / "WITHDRAWN_EARLIER_RESULTS.md")
    copy(slides / "cases.md", output / WITHDRAWN / "WITHDRAWN_cases.md")
    for image in sorted((slides / "earlier").glob("*.png")):
        copy(image, output / WITHDRAWN / ("WITHDRAWN_" + image.name))
    files = sorted(p for p in output.rglob("*") if p.is_file())
    lines = [f"{hashlib.sha256(p.read_bytes()).hexdigest()}  {p.relative_to(output).as_posix()}" for p in files]
    (output / "SHA256SUMS.txt").write_text("\n".join(lines) + "\n", encoding="utf-8", newline="\n")
    return shutil.make_archive(str(output), "zip", output.parent, output.name), len(files) + 1


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("output", type=Path)
    parser.add_argument("logs", type=Path)
    args = parser.parse_args()
    print(*build(args.output, args.logs))


if __name__ == "__main__":
    main()
