"""Charts of the earlier policy study. Its TX05 conclusion was withdrawn, so these are records, not results.

final_charts.py makes the slide images. This one: python -m customer_log_engine.policy_study.charts <results> <output>
"""
import argparse
from pathlib import Path

import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
from matplotlib.patches import FancyArrowPatch, FancyBboxPatch
import pandas as pd

BLUE, ORANGE, AQUA = "#257de0", "#f47230", "#00b894"
INK, MUTED, GRID = "#191919", "#666666", "#e6e6e6"
NAMES = {"DEV-202": "DEV-202 (탐색)", "DEV-411": "DEV-411 (재검증)", "NOVEL-613": "NOVEL-613 (재검증)"}
SOURCE = "합성 자료. 실제 고객 성능이 아님"
WITHDRAWN = "이전 결과. 자료의 시간 편향이 확인되어 추천을 철회했다. 개선 성과로 쓰지 말 것"
plt.rcParams.update({"font.family": "Malgun Gothic", "axes.unicode_minus": False, "font.size": 13, "text.color": INK,
                     "axes.labelcolor": MUTED, "xtick.color": MUTED, "ytick.color": INK, "axes.edgecolor": GRID,
                     "axes.spines.top": False, "axes.spines.right": False, "axes.spines.left": False,
                     "axes.grid": True, "axes.axisbelow": True, "grid.color": GRID, "grid.linewidth": 0.8,
                     "ytick.major.size": 0, "xtick.major.size": 0, "savefig.facecolor": "white"})


def canvas(title, subtitle, columns=1, height=6.75, **options):
    figure, axes = plt.subplots(1, columns, figsize=(12, height), **options)
    figure.text(0.04, 0.945, title, fontsize=20, fontweight="bold")
    figure.text(0.04, 0.895, subtitle, fontsize=13, color=MUTED)
    return figure, axes


def save(figure, folder, name, note=SOURCE):
    figure.text(0.04, 0.025, note, fontsize=11, color=MUTED)
    figure.savefig(folder / name, dpi=160)
    plt.close(figure)


def bars(axis, table, series, title, digits=1):
    """table[dataset][series] in percent. One bar group per dataset."""
    height = 0.8 / len(series)
    for i, (key, _, color) in enumerate(series):
        spots = [row + (i - (len(series) - 1) / 2) * height for row in range(len(NAMES))]
        values = [table[d][key] for d in NAMES]
        axis.barh(spots, values, height * 0.86, color=color)
        for y, v in zip(spots, values):
            axis.text(v, y, f" {v:.{digits}f}%", va="center", fontsize=12)
    axis.set_yticks(range(len(NAMES)), NAMES.values())
    axis.set_ylim(len(NAMES) - 0.5, -0.5)
    axis.grid(axis="y", visible=False)
    axis.set_title(title, loc="left", fontsize=14, color=INK)
    axis.set_xlim(0, axis.get_xlim()[1] * 1.15)
    axis.xaxis.set_major_formatter(lambda x, _: f"{x:g}%")


def legend(figure, series):
    handles = [plt.Rectangle((0, 0), 1, 1, color=c) for _, _, c in series]
    figure.legend(handles, [s[1] for s in series], loc="upper left", bbox_to_anchor=(0.033, 0.875), ncols=len(series),
                  frameon=False, handlelength=1, handleheight=1, columnspacing=1.6)


def policy_chart(critical, folder):
    series = [("P0", "V2 단독", BLUE), ("P2", "V2 + 원인 2종 조합", ORANGE), ("P3_CHECK_TX05", "V2 + 조합 + 시간대 추가 확인", AQUA)]
    figure, axes = canvas("[이전 결과] 규칙을 더하면 더 찾지만 정상거래 표시도 늘어난다", "전체 거래 대비가 아니라 이상거래·정상거래 각각을 분모로 한 비율", 2, sharey=True)
    get = critical.set_index(["dataset", "policy"])
    for axis, column, title in zip(axes, ("recall", "fpr"), ("찾은 이상거래 비율(재현율)", "표시된 정상거래 비율(오경보율)")):
        bars(axis, {d: {k: 100 * get.at[(d, k), column] for k, *_ in series} for d in NAMES}, series, title)
    legend(figure, series)
    figure.subplots_adjust(left=0.19, right=0.97, top=0.74, bottom=0.12, wspace=0.12)
    save(figure, folder, "01_v2_and_rules.png", WITHDRAWN)


def gain_chart(critical, folder):
    rows = [("P2", "원인 2종 조합", ORANGE), ("P3_CHECK_TX05", "조합 + 시간대 확인", AQUA)]
    figure, axis = canvas("[이전 결과] 편향된 자료에서 본 시간대 확인의 이득",
                          "같은 수의 거래를 표시할 때, V2 임계값만 낮춘 경우보다 더 찾은 이상거래 수. 선은 95% 구간")
    get, ticks, y = critical.set_index(["dataset", "policy"]), [], 0
    for d in NAMES:
        for key, name, color in rows:
            r = get.loc[(d, key)]
            axis.plot([r.gain_95_low, r.gain_95_high], [y, y], color=color, linewidth=2, solid_capstyle="round")
            axis.plot(r.tp - r.same_alerts_tp, y, "o", color=color, markersize=11, markeredgecolor="white", markeredgewidth=2)
            axis.text(r.gain_95_high + 1.5, y, f"{r.tp - r.same_alerts_tp:+.0f}건", va="center")
            ticks.append((y, f"{NAMES[d]}\n{name}"))
            y += 1
        y += 0.5
    axis.axvline(0, color=MUTED, linewidth=1.5, linestyle=(0, (6, 4)))
    axis.text(0, -0.75, "차이 없음 ", ha="right", color=MUTED)
    axis.set_yticks(*zip(*ticks))
    axis.set_ylim(y - 0.6, -1)
    axis.set_xlim(right=112)
    axis.grid(axis="y", visible=False)
    axis.set_xlabel("더 찾은 이상거래(건)")
    figure.subplots_adjust(left=0.21, right=0.96, top=0.84, bottom=0.15)
    save(figure, folder, "02_gain_over_lowered_v2.png", WITHDRAWN)


def tx06_chart(tx06, folder):
    series = [("A", "A: 신규 수취인 단독도 경보", BLUE), ("C", "C: 단독은 참고 기록", ORANGE)]
    figure, axes = canvas("[이전 결과] 신규 수취인 단독 경보를 빼면 오경보가 크게 줄지만 미탐도 는다", "V2 경보와 TX 규칙을 합친 결과", 2, sharey=True)
    get = tx06[tx06.with_v2.astype(str) == "True"].set_index(["dataset", "policy"])
    for axis, column, title in zip(axes, ("recall", "fpr"), ("찾은 이상거래 비율(재현율)", "표시된 정상거래 비율(오경보율)")):
        bars(axis, {d: {k: 100 * get.at[(d, k), column] for k, *_ in series} for d in NAMES}, series, title)
    legend(figure, series)
    figure.subplots_adjust(left=0.19, right=0.97, top=0.74, bottom=0.12, wspace=0.12)
    save(figure, folder, "03_tx06.png", WITHDRAWN)


def rule_chart(rules, folder):
    names = {"TX05": "평소와 다른 시간대", "TX01": "개인 금액 급증", "TX06": "신규 수취인", "TX09": "최근 금액 분포 변화",
             "TX07": "기존 상대 금액 급증", "CD01": "개인 최대 금액 초과", "CD02": "하루 누적 금액 급증", "CD04": "장기 미사용 후 거래",
             "CD05": "신규 수취인 고액", "CD06": "입금 직후 자금 이동"}
    figure, axis = canvas("[이전 결과] 편향된 자료에서 본 규칙별 정밀도", "규칙 단독 정밀도가 이상거래 비율의 몇 배인지. 1배면 무작위로 고른 것과 같다")
    for y, rule in enumerate(names):
        part = rules[(rules.rule == rule) & (rules.tp + rules.fp >= 20)]
        axis.plot([part.lift.min(), part.lift.max()], [y, y], color="#cfcfcf", linewidth=2, zorder=1)
        for phase, color in (("explore", BLUE), ("confirm", ORANGE)):
            some = part[part.dataset.isin(["DEV-202", "V8-fit"]) == (phase == "explore")]
            axis.plot(some.lift, [y] * len(some), "o", color=color, markersize=11, markeredgecolor="white", markeredgewidth=2)
    for x, text in ((1, "무작위 1배"), (2, "선택 기준 2배")):
        axis.axvline(x, color=MUTED, linewidth=1.5, linestyle=(0, (6, 4)), zorder=0)
        axis.text(x, -0.72, text, ha="center", color=MUTED, fontsize=12, backgroundcolor="white")
    axis.set_yticks(range(len(names)), [f"{k} {v}" for k, v in names.items()])
    axis.set_ylim(len(names) - 0.5, -1)
    axis.set_xlim(left=-0.1)
    axis.grid(visible=False)
    axis.set_xlabel("정밀도 ÷ 이상거래 비율(배)")
    legend(figure, [("", "탐색 자료", BLUE), ("", "재검증 자료", ORANGE)])
    figure.subplots_adjust(left=0.25, right=0.96, top=0.8, bottom=0.14)
    save(figure, folder, "04_rules.png", WITHDRAWN + ". 20건 미만인 점은 뺐다")


def amount_chart(folder):
    from fds.schemas import PredictionRequest
    from fds.service import predict_transfer
    row = lambda i, at, won, **k: {**dict(request_id=i, account_id=1, request_type="이체", amount=won, to_account_no="r",
                                          created_at=at, processed_at=None, status="처리중"), **k}
    past = [row(i, f"2026-11-{i:02d}T12:00:00", 50000 + i, status="완료", processed_at=f"2026-11-{i:02d}T12:00:05") for i in range(1, 29)]
    won = [int(10 ** (4 + i * 0.05)) for i in range(121)]
    score = [predict_transfer(PredictionRequest(requestNo="a", current=row(99, "2026-11-29T12:00:00", w), history=past)).riskScore for w in won]
    figure, axis = canvas("V2 점수는 약 302만 원을 넘으면 금액이 커져도 그대로다", "평소 5만 원씩 이체하던 가상 고객의 금액만 바꿔 저장된 V2 모델로 계산한 점수")
    axis.plot(won, score, color=BLUE, linewidth=2)
    axis.axvline(3_025_000, color=MUTED, linewidth=1.5, linestyle=(0, (6, 4)))
    axis.text(3_300_000, 0.05, "마지막 금액 분기 3,025,000원", color=MUTED)
    axis.axhline(0.6974496, color=MUTED, linewidth=1.5, linestyle=(0, (6, 4)))
    axis.text(10_500, 0.715, "V2 경보 기준 0.697", color=MUTED)
    for w, name in ((6_000_000, "600만 원"), (6_000_000_000, "60억 원")):
        s = score[min(range(len(won)), key=lambda i: abs(won[i] - w))]
        axis.plot(w, s, "o", color=BLUE, markersize=11, markeredgecolor="white", markeredgewidth=2)
        axis.annotate(f"{name}\n{s:.3f}", (w, s), (0, -44), textcoords="offset points", ha="center")
    axis.set(xscale="log", ylim=(0, 1))
    axis.set_xticks([1e4, 1e5, 1e6, 1e7, 1e8, 1e9, 1e10], ["1만", "10만", "100만", "1천만", "1억", "10억", "100억"])
    axis.minorticks_off()
    axis.set_xlabel("거래 금액(원)")
    axis.set_ylabel("V2 점수")
    figure.subplots_adjust(left=0.08, right=0.96, top=0.85, bottom=0.15)
    save(figure, folder, "05_v2_amount.png", "가상 입력 한 조건의 결과. 다른 조건에서는 점수 수준이 다르다")


def flow_chart(folder):
    figure, axis = canvas("[이전 안] 연구용 분류 흐름", "실제 거래의 승인·보류·거절은 기존 V2 정책만 결정한다. 아래 분류는 기록이다")
    axis.set(xlim=(0, 12), ylim=(0, 6))
    axis.axis("off")

    def box(x, y, text, width=2.5, color="#f3f3f3", height=0.95):
        axis.add_patch(FancyBboxPatch((x, y), width, height, boxstyle="round,pad=0,rounding_size=0.08", facecolor=color, edgecolor="none"))
        axis.text(x + width / 2, y + height / 2, text, ha="center", va="center", fontsize=12, linespacing=1.4)

    def arrow(a, b, text="", offset=(0, 0.14)):
        axis.add_patch(FancyArrowPatch(a, b, arrowstyle="-|>", mutation_scale=14, color=MUTED, linewidth=1.5, shrinkA=2, shrinkB=2))
        if text:
            axis.text((a[0] + b[0]) / 2 + offset[0], (a[1] + b[1]) / 2 + offset[1], text, ha="center", color=MUTED, fontsize=11)

    box(0.1, 4.6, "거래 요청과\n과거 완료 거래")
    box(3.6, 4.6, "고객별 규칙 검사\n(TX01~TX10)")
    box(7.1, 4.6, "같은 원인끼리 묶기\n금액·시간·수취인·빈도", 2.7)
    arrow((2.6, 5.07), (3.6, 5.07))
    arrow((6.1, 5.07), (7.1, 5.07))
    steps = [("V2가 이미\n경보했나?", "V2 경보\n기존 판정 그대로", "#d7e8fb"), ("서로 다른 원인이\n2종 이상인가?", "CRITICAL 후보\n연구 기록", "#fde0d0"),
             ("평소와 다른\n시간대인가?", "추가 확인 대상\n연구 기록", "#cdf1e9"), ("다른 신호가\n하나 있나?", "참고 기록\n신규 수취인 단독 포함", "#ececec")]
    for i, (question, answer, color) in enumerate(steps):
        x = 0.1 + i * 3.0
        box(x, 2.6, question)
        box(x, 0.5, answer, color=color)
        arrow((x + 1.25, 2.6), (x + 1.25, 1.45), "예", (0.22, -0.05))
        if i:
            arrow((x - 0.5, 3.07), (x, 3.07), "아니요")
    axis.plot([8.45, 8.45, 1.35], [4.6, 4.08, 4.08], color=MUTED, linewidth=1.5)
    arrow((1.35, 4.08), (1.35, 3.55))
    figure.subplots_adjust(left=0.035, right=0.975, top=0.86, bottom=0.08)
    save(figure, folder, "06_flow.png", "채택하지 않은 안이다. 시간대 규칙의 추가 확인 추천은 철회했다")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("results", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    args.output.mkdir(parents=True, exist_ok=True)
    critical, tx06, rules = (pd.read_csv(args.results / f"{n}.csv") for n in ("critical", "tx06", "rules"))
    policy_chart(critical, args.output)
    gain_chart(critical, args.output)
    tx06_chart(tx06, args.output)
    rule_chart(rules, args.output)
    flow_chart(args.output)


if __name__ == "__main__":
    main()
