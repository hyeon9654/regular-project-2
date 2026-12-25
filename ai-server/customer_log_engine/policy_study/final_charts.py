"""Slide images of the final results: python -m customer_log_engine.policy_study.final_charts <results root> <output>"""
import argparse
from pathlib import Path

import pandas as pd

from .charts import AQUA, BLUE, INK, MUTED, ORANGE, amount_chart, canvas, legend, save
from matplotlib.patches import FancyArrowPatch, FancyBboxPatch

GREY = "#8a8a8a"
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
    figure, axis = canvas("거래 판정은 V2가 하고, 고객 로그 검사는 옆에서 기록만 한다", "실선은 구현됨, 점선은 아직 없는 연결")
    axis.set(xlim=(0, 12), ylim=(0, 6))
    axis.axis("off")

    def box(x, y, text, width=2.5, color="#d7e8fb", height=1.05, missing=False):
        axis.add_patch(FancyBboxPatch((x, y), width, height, boxstyle="round,pad=0,rounding_size=0.08", facecolor="white" if missing else color,
                                      edgecolor=GREY if missing else "none", linestyle=(0, (4, 3)), linewidth=1.5))
        axis.text(x + width / 2, y + height / 2, text, ha="center", va="center", fontsize=12, linespacing=1.4)

    def arrow(a, b, text="", missing=False, dy=.16):
        axis.add_patch(FancyArrowPatch(a, b, arrowstyle="-|>", mutation_scale=14, color=MUTED, linewidth=1.5, shrinkA=2, shrinkB=2,
                                       linestyle=(0, (4, 3)) if missing else "-"))
        if text:
            axis.text((a[0] + b[0]) / 2, (a[1] + b[1]) / 2 + dy, text, ha="center", color=MUTED, fontsize=11)

    box(0, 3.9, "Spring\n이체 요청")
    box(3.6, 3.9, "FDS Redis\nList")
    box(7.0, 3.9, "FDS 작업자\nV2 모델")
    box(10.1, 3.9, "거래 판정\n기존 정책", 1.9)
    for a, b in ((2.5, 3.6), (6.1, 7.0), (9.5, 10.1)):
        arrow((a, 4.42), (b, 4.42))
    axis.text(3.05, 4.62, "이체 전", ha="center", color=MUTED, fontsize=11)
    box(0, 1.2, "고객 전체 계좌\n이력 조회·등록", missing=True)
    box(3.6, 1.2, "Shadow Redis\nList", color="#ececec")
    box(7.0, 1.2, "Shadow 작업자\nPython 규칙 엔진", color="#ececec")
    box(10.1, 1.2, "연구 기록\n24시간 보관", 1.9, color="#ececec")
    arrow((1.25, 3.9), (1.25, 2.25), missing=True)
    arrow((2.5, 1.72), (3.6, 1.72), missing=True)
    arrow((6.1, 1.72), (7.0, 1.72))
    arrow((9.5, 1.72), (10.1, 1.72))
    arrow((8.25, 3.9), (8.25, 2.25))
    axis.text(8.4, 3.0, "V2 결과 읽기만", color=MUTED, fontsize=11)
    figure.subplots_adjust(left=.04, right=.97, top=.86, bottom=.08)
    save(figure, folder, "06_structure.png", "Shadow 작업자는 기본 꺼짐. Redis Streams는 서버1과 서버2 사이의 원장 요청에만 쓴다")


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


if __name__ == "__main__":
    main()
