"""Slide images of the final results: python -m customer_log_engine.policy_study.final_charts <results root> <output>"""
import argparse
from pathlib import Path

import pandas as pd

from .charts import AQUA, BLUE, INK, MUTED, ORANGE, amount_chart, canvas, legend, save
from matplotlib.patches import FancyArrowPatch, FancyBboxPatch

SERVICE = Path(__file__).resolve().parents[2] / "hybrid_fds" / "results"
RULE = dict(color=MUTED, linewidth=1.5, linestyle=(0, (6, 4)))


def read(root, name):
    return pd.read_csv(root / f"{name}.csv")


def interval(axis, y, low, value, high, color, text):
    axis.plot([low, high], [y, y], color=color, linewidth=2, solid_capstyle="round")
    axis.plot(value, y, "o", color=color, markersize=11, markeredgecolor="white", markeredgewidth=2)
    axis.annotate(text, (high, y), (9, 0), textcoords="offset points", va="center")


def bias_chart(root, folder):
    table = read(root, "bias_study/tx05_by_time")
    get = table[table.scope == "TRANSFER"].set_index(["dataset", "anomalies"])
    rows = [("DEV-411", "ALL_ANOMALIES", "DEV-411 원본\n정상거래만 선호 시간대로 이동", ORANGE),
            ("DEV-411-NOSHIFT", "ALL_ANOMALIES", "DEV-411\n정상거래의 이동을 제거", BLUE),
            ("DEV-411-EQUAL", "ALL_ANOMALIES", "DEV-411\n정상과 이상을 똑같이 이동", BLUE),
            ("NOVEL-613", "TIME_UNCHANGED", "NOVEL-613\n시각을 바꾸지 않은 이상거래", BLUE),
            ("V8-fit", "TIME_UNCHANGED", "V8\n시각을 바꾸지 않은 이상거래", BLUE)]
    figure, axis = canvas("시간대 규칙의 효과는 자료를 만든 방식에서 나왔다",
                          "이상거래의 신호 비율이 정상거래의 몇 배인지. 1배면 구분하지 못한다. 이체 기준, 선은 95% 구간")
    for y, (data, group, _, color) in enumerate(rows):
        r = get.loc[(data, group)]
        interval(axis, y, r.rate_ratio_95_low, r.rate_ratio, r.rate_ratio_95_high, color, f"{r.rate_ratio:.1f}배")
    axis.axvline(1, **RULE)
    axis.text(1, -0.62, "구분하지 못함", ha="center", color=MUTED, backgroundcolor="white")
    axis.set_yticks(range(len(rows)), [r[2] for r in rows])
    axis.set(ylim=(len(rows) - .5, -.9), xlim=(0, 4.6), xlabel="신호 비율의 배수")
    axis.grid(axis="y", visible=False)
    figure.subplots_adjust(left=.27, right=.96, top=.85, bottom=.15)
    save(figure, folder, "01_label_bias.png")


def share_chart(root, folder):
    table = read(root, "bias_study/independent_policies").set_index(["dataset", "policy"])
    names = [("T00", "0%"), ("T10", "10%"), ("T25", "25% (판정 기준)"), ("T50", "50%"), ("T25_ROUTINE_CHANGE", "25%, 정상 고객 15%의\n생활 시간도 변화")]
    figure, axis = canvas("시간 이상이 절반은 되어야 시간대 규칙이 이득이었다",
                          "같은 경보 수에서 V2 임계값만 낮춘 것보다 더 찾은 이상거래 수. 독립 합성 자료의 이상거래 1,251건, 선은 95% 구간")
    for y, (key, _) in enumerate(names):
        r = table.loc[(key, "V2_TX05")]
        interval(axis, y, r.gain_tp_same_alerts_95_low, r.gain_tp_same_alerts, r.gain_tp_same_alerts_95_high,
                 BLUE if r.gain_tp_same_alerts_95_low > 0 else ORANGE, f"{r.gain_tp_same_alerts:+.0f}건")
    axis.axvline(0, **RULE)
    axis.text(0, -.62, "차이 없음", ha="center", color=MUTED, backgroundcolor="white")
    axis.set_yticks(range(len(names)), [n for _, n in names])
    axis.set(ylim=(len(names) - .5, -.9), xlim=(-330, 200), xlabel="더 찾은 이상거래(건)", ylabel="이상거래 중 시간 이상의 비율")
    axis.grid(axis="y", visible=False)
    figure.subplots_adjust(left=.24, right=.96, top=.85, bottom=.15)
    save(figure, folder, "02_time_share.png", "합성 자료. 비율은 연구용 가정이며 금융사에서 관측한 값이 아니다")


def model_chart(root, folder):
    table = read(root, "personal_study/personal_models").set_index(["set", "slice", "model"])
    names = {"M0": "M0 기존 V2", "M5": "M5 V2 + 규칙 조합", "M1": "M1 기존 피처로 재학습", "M3": "M3 + 규칙 결과", "M2": "M2 + 연속형 행동 피처", "M4": "M4 + 연속형 + 규칙"}
    views = [("FINAL_T10", "ALL", "신규 수취인에 몰린 이상거래"), ("FINAL_T10_PEER_NEUTRAL", "TRAINED_WITHOUT_LINK", "수취인 중립 (편향 통제)")]
    figure, axes = canvas("행동 피처의 이득은 편향을 통제하면 줄어든다", "이체의 2%를 경보로 표시할 때 찾은 이상거래 비율. 학습에 없던 새 고객", 2, sharey=True, sharex=True)
    for axis, (data, view, title) in zip(axes, views):
        for y, m in enumerate(names):
            r = table.loc[(data, view, m)]
            value = 100 * r.recall_at_alerts
            axis.barh(y, value, .62, color=BLUE if m in ("M2", "M4") else "#b9c4d0")
            axis.plot([100 * r.recall_at_alerts_low, 100 * r.recall_at_alerts_high], [y, y], color=INK, linewidth=1.5)
            axis.text(100 * r.recall_at_alerts_high + 1.2, y, f"{value:.1f}%", va="center")
        axis.set_title(title, loc="left", fontsize=14, color=INK)
        axis.grid(axis="y", visible=False)
        axis.set_xlim(0, 80)
        axis.xaxis.set_major_formatter("{x:.0f}%")
    axes[0].set_yticks(range(len(names)), names.values())
    axes[0].invert_yaxis()
    figure.subplots_adjust(left=.21, right=.97, top=.79, bottom=.12, wspace=.08)
    save(figure, folder, "03_personal_models.png", "합성 자료. 실제 고객 성능이 아님. 검은 선은 고객 단위 95% 구간")


def gain_chart(root, folder):
    table = read(root, "personal_study/personal_pairs").set_index(["set", "slice", "a", "b"])
    rows = [("FINAL_T10", "ALL", "M2", "M1", "기본 조건"), ("FINAL_T00", "ALL", "M2", "M1", "시간 이상 없음"),
            ("FINAL_T10", "TRAINED_WITHOUT_PERSONAL_JUMP", "M2", "M1", "개인 금액 급증 유형 제외"),
            ("FINAL_T10_PEER_NEUTRAL", "TRAINED_WITHOUT_LINK", "M2", "M1", "수취인 중립에서\n학습하고 평가"),
            ("FINAL_T10_PEER_NEUTRAL", "ALL", "M2", "M1", "편향된 자료로 학습하고\n수취인 중립에서 평가"),
            ("FINAL_T10_PEER_NEUTRAL", "TRAINED_WITHOUT_LINK", "M2", "M2_NO_recipient", "수취인 중립에서\n수취인 피처의 몫"),
            ("FINAL_T10_PEER_NEUTRAL", "TRAINED_WITHOUT_LINK", "M2", "M3", "수취인 중립에서\n연속값과 규칙 결과의 차이")]
    figure, axis = canvas("행동 피처가 더 찾은 이상거래는 조건에 따라 크게 달라진다", "같은 경보 수(이체의 2%)에서 더 찾은 이상거래 수. 최종 고객, 선은 95% 구간")
    for y, (*key, _) in enumerate(rows):
        r = table.loc[tuple(key)]
        interval(axis, y, r.more_tp_low, r.more_tp, r.more_tp_high, [BLUE, ORANGE, AQUA][(y > 3) + (y > 4)], f"{r.more_tp:+.0f}건")
    axis.axvline(0, **RULE)
    axis.set_yticks(range(len(rows)), [r[-1] for r in rows])
    axis.set(ylim=(len(rows) - .5, -.6), xlabel="더 찾은 이상거래(건)")
    axis.margins(x=.12)
    axis.grid(axis="y", visible=False)
    legend(figure, [("", "M2가 재학습 모델 M1보다 더 찾은 수", BLUE), ("", "학습과 다른 자료", ORANGE), ("", "이득이 나온 곳", AQUA)])
    figure.subplots_adjust(left=.24, right=.95, top=.8, bottom=.14)
    save(figure, folder, "04_personal_gain.png")


def structure_chart(folder):
    figure, axis = canvas("V2가 이상으로 본 거래만 고객 로그를 한 번 더 확인한다",
                          "이체 한 건이 지나가는 길. 회색은 켰을 때만 동작하며 거래 판정으로 돌아가는 길이 없다")
    axis.set(xlim=(0, 12), ylim=(0, 6))
    axis.axis("off")

    def box(x, y, text, width=2.5, color="#d7e8fb", height=1.05):
        axis.add_patch(FancyBboxPatch((x, y), width, height, boxstyle="round,pad=0,rounding_size=0.08",
                                      facecolor=color, edgecolor="none"))
        axis.text(x + width / 2, y + height / 2, text, ha="center", va="center", fontsize=12, linespacing=1.4)

    def arrow(a, b):
        axis.add_patch(FancyArrowPatch(a, b, arrowstyle="-|>", mutation_scale=14, color=MUTED, linewidth=1.5, shrinkA=2, shrinkB=2))

    box(0, 4.5, "서버1 FdsClient\n이체 요청")
    box(3.5, 4.5, "FDS 작업\nRedis List")
    box(6.9, 4.5, "FDS 작업자\nV2 모델")
    box(10.1, 4.5, "거래 판정\n기존 정책", 1.9)
    for a, b in ((2.5, 3.5), (6.0, 6.9), (9.4, 10.1)):
        arrow((a, 5.02), (b, 5.02))
    gray = "#ececec"
    box(6.9, 2.5, "서버1 ShadowJobs\nV2 결과를 0.5초마다 확인", color=gray)
    arrow((8.15, 4.5), (8.15, 3.55))
    box(10.1, 2.5, "여기서 끝\n이력을 읽지 않음", 1.9, color=gray)
    arrow((9.4, 3.02), (10.1, 3.02))
    axis.text(9.75, 3.2, "정상", ha="center", fontsize=12, color=INK)
    box(6.9, .5, "고객 전체 계좌 이력\n조회와 가명 처리", color=gray)
    arrow((8.15, 2.5), (8.15, 1.55))
    axis.text(8.3, 2.02, "이상 (LOW, HIGH)", va="center", fontsize=12, color=INK)
    box(3.5, .5, "검사 작업자\nPython 규칙 엔진", color=gray)
    box(0, .5, "근거 기록\n24시간 보관", color=gray)
    arrow((6.9, 1.02), (6.0, 1.02))
    arrow((3.5, 1.02), (2.5, 1.02))
    axis.text(6.7, 3.02, "고객 앱이 다시 묻지\n않아도 확인한다", ha="right", va="center", color=MUTED, fontsize=11)
    figure.subplots_adjust(left=.04, right=.97, top=.86, bottom=.08)
    save(figure, folder, "06_structure.png",
         "기본 꺼짐. V2가 정상으로 본 거래는 검사하지 않으므로 V2의 미탐을 보완하지 않는다")


MODES = [("off", "검사 끔", "#b9c4d0"), ("before", "변경 전: 모든 이체를 검사", ORANGE), ("after", "변경 후: V2 이상 탐지만 검사", BLUE)]


def service_chart(folder):
    table = pd.read_csv(SERVICE / "detected_only" / "summary.csv").set_index(["large_share", "parallel", "mode"])
    figure, axes = canvas("이체 응답 시간은 어느 방식에서나 비슷했다",
                          "이체 검사 요청의 응답 시간. 막대는 평균, 점은 95백분위(밀리초)", 2, sharex=True, sharey=True)
    shares = [(0, "정상 이체만"), (10, "10%가 큰 금액"), (100, "모두 큰 금액")]
    for axis, (parallel, title) in zip(axes, ((1, "하나씩 요청"), (8, "동시 8건 요청"))):
        for y, (share, _) in enumerate(shares):
            for shift, (mode, _, color) in zip((-.27, 0, .27), MODES):
                r = table.loc[(share, parallel, mode)]
                axis.barh(y + shift, r.reply_mean_ms, .24, color=color)
                axis.plot(r.reply_p95_ms, y + shift, "o", color=color, markersize=8, markeredgecolor="white")
                axis.text(r.reply_p95_ms + 1.5, y + shift, f"{r.reply_mean_ms:.1f} / {r.reply_p95_ms:.1f}", va="center", fontsize=11)
        axis.set_yticks(range(len(shares)), [n for _, n in shares])
        axis.set(ylim=(len(shares) - .5, -.5), xlabel="밀리초")
        axis.set_xlim(0, 1.45 * table.reply_p95_ms.max())
        axis.set_title(title, loc="left", fontsize=14)
        axis.grid(axis="y", visible=False)
    legend(figure, MODES)
    figure.subplots_adjust(left=.12, right=.97, top=.76, bottom=.15, wspace=.08)
    n = int(table.requests.iloc[0])
    save(figure, folder, "07_service_performance.png",
         f"개발 PC 한 대, 가상 고객 40명, 막대마다 {n}건. 큰 금액의 비율은 시험용 가정이다. 운영 성능이 아니다")


def workload_chart(folder):
    table = pd.read_csv(SERVICE / "detected_only" / "summary.csv")
    table = table.groupby(["large_share", "mode"]).sum(numeric_only=True)
    figure, axes = canvas("정상 거래의 이력 조회가 없어지고, 탐지된 거래는 모두 기록했다",
                          "왼쪽은 고객 이력 조회 수, 오른쪽은 V2가 이상으로 탐지한 거래 가운데 검사 기록이 남은 비율", 2, sharey=True)
    shares = [(0, "정상 이체만"), (10, "10%가 큰 금액"), (100, "모두 큰 금액")]
    for y, (share, _) in enumerate(shares):
        for shift, (mode, _, color) in zip((-.18, .18), MODES[1:]):
            r = table.loc[(share, mode)]
            axes[0].barh(y + shift, r.history_queries, .32, color=color)
            axes[0].text(r.history_queries + 8, y + shift, f"{r.history_queries:.0f}건", va="center", fontsize=12)
            kept = r.checks_done - r.checks_of_normal
            share_kept = 100 * kept / r.v2_detected if r.v2_detected else 0
            axes[1].barh(y + shift, share_kept, .32, color=color)
            text = f"{share_kept:.0f}%  ({kept:.0f}/{r.v2_detected:.0f}건)" if r.v2_detected else "탐지된 거래 없음"
            axes[1].text(share_kept + 1.5, y + shift, text, va="center", fontsize=12)
    axes[0].set_yticks(range(len(shares)), [n for _, n in shares])
    n = int(table.requests.iloc[0])
    axes[0].set(ylim=(len(shares) - .5, -.5), xlim=(0, 1.2 * n), xlabel=f"건 (이체 요청 {n}건마다)")
    axes[1].set(xlim=(0, 135), xlabel="%", xticks=range(0, 101, 20))
    for axis, title in zip(axes, ("고객 이력 조회", "탐지된 거래의 검사 기록")):
        axis.set_title(title, loc="left", fontsize=14)
        axis.grid(axis="y", visible=False)
    legend(figure, MODES[1:])
    figure.subplots_adjust(left=.12, right=.97, top=.76, bottom=.15, wspace=.08)
    save(figure, folder, "08_before_after.png",
         "개발 PC에서 짧게 몰아 보낸 시험. 변경 전에는 정상 거래도 검사해 대기열이 넘쳤다. 큰 금액의 비율은 시험용 가정이다")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("results", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    args.output.mkdir(parents=True, exist_ok=True)
    for chart in (bias_chart, share_chart, model_chart, gain_chart):
        chart(args.results, args.output)
    amount_chart(args.output)
    structure_chart(args.output)
    service_chart(args.output)
    workload_chart(args.output)


if __name__ == "__main__":
    main()
