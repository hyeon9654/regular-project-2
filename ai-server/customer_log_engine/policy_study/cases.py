"""Write worked examples: python -m customer_log_engine.policy_study.cases <DEV-411.parquet> <measured.parquet> <output.md>

Requests come from a synthetic development stream. No identifiers are written.
"""
import argparse
from pathlib import Path

import pandas as pd

from .. import RuleEngine
from ..examples.run_demo import NOW, example
from ..explain import explain
from .measure import dev, payload
from .policies import classify, fired_rules, load_policy
from .study import V2_THRESHOLD

TIERS = {"V2_ALERT": "V2 경보(기존 판정 그대로)", "CRITICAL_CANDIDATE": "연구용 CRITICAL 후보",
         "REVIEW": "추가 확인 대상", "REFERENCE": "참고 기록", "NONE": "표시 없음"}


def pick(measured, policy):
    rules = [c for c in measured if c.startswith("TX") and "|" not in c]
    tiers = {}
    for row in measured.sort_index().itertuples():
        fired = {r for r in rules if getattr(row, r) == 1}
        tier = classify(fired, row.v2 >= V2_THRESHOLD, policy)["tier"]
        established = row.state == "ESTABLISHED"
        for name, wanted in (("V2가 놓쳤지만 조합으로 표시한 이상거래", tier == "CRITICAL_CANDIDATE" and row.y == 1),
                             ("조합으로 잘못 표시한 정상거래", tier == "CRITICAL_CANDIDATE" and row.y == 0),
                             ("V2가 놓쳤지만 시간대로 추가 확인에 올린 이상거래", tier == "REVIEW" and row.y == 1),
                             ("신규 수취인 하나뿐이라 참고로만 남긴 정상거래", fired == {"TX06"} and tier == "REFERENCE" and row.y == 0),
                             ("V2와 규칙이 모두 놓친 이상거래", tier == "NONE" and row.y == 1 and established)):
            if wanted and name not in tiers:
                tiers[name] = row.Index
    return tiers


def amounts(engine):
    """Fictitious customers that only show how absolute and relative amounts differ. Not a performance result."""
    from hybrid_fds.decision_engine import decide, policy
    prediction = {"riskScore": 0.1, "threshold": V2_THRESHOLD, "isAnomaly": False}
    for name, usual in (("평소 약 1만 3천 원", None), ("평소 2억 원", 200_000_000), ("이력 없음", 0)):
        for won in (6_000_000, 100_000_000, 200_000_000, 1_000_000_000, 5_000_000_000, 6_000_000_000):
            data = example()
            data["request"]["amount"] = won
            if usual == 0:
                data["history"]["events"] = []
            elif usual:
                for row in data["history"]["events"]:
                    row["amount"] = usual
            report = engine.inspect(data, now=NOW)
            result = decide(policy(), prediction, won, report, "NOT_AVAILABLE")
            relative = "예" if {"TX01", "TX07"} & fired_rules(report) else "판단 못 함" if usual == 0 else "아니요"
            yield name, won, result["absoluteAmountLevel"] or "-", relative, result["level"] or "판단 못 함"


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("source")
    parser.add_argument("measured")
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    data, measured = dev(args.source).sort_values(["account", "at"], kind="stable"), pd.read_parquet(args.measured)
    engine, policy = RuleEngine(), load_policy()
    lines = ["# 검사 사례", "", "합성 개발 자료 DEV-411의 거래를 실제 엔진으로 검사한 결과다. 실제 고객 거래가 아니다. "
             "조건에 맞는 첫 거래를 골랐으며 식별자는 뺐다.", "",
             "이 분류는 이전 연구 정책의 결과다. **시간대 규칙(TX05)을 추가 확인에 쓰는 안과 CRITICAL 후보는 채택하지 않았다.** "
             "이 자료에는 시간 편향이 있으므로 사례 4와 5를 성과로 쓰면 안 된다. 규칙이 근거를 어떻게 설명하는지 보여주는 용도다.", ""]
    for i, (title, key) in enumerate(pick(measured, policy).items(), 1):
        items = list(data[data.account == data.at[key, "account"]].itertuples())
        at = [x.Index for x in items].index(key)
        x = items[at]
        report = engine.inspect(payload(items, at, x.opened), now=x.at)
        text, tier = explain(report), classify(fired_rules(report), x.v2 >= V2_THRESHOLD, policy)["tier"]
        lines += [f"## {i}. {title}", "", f"- 거래: {x.kind} {int(x.amount):,}원, {x.at:%H시 %M분}",
                  f"- 자료의 정답: {'이상' if x.y else '정상'}", f"- V2 점수: {x.v2:.3f} (기준 0.697)",
                  f"- 엔진 요약: {text['summary']}", *(f"- 근거: {s}" for s in text["signals"]),
                  f"- 연구용 분류: **{TIERS[tier]}**", ""]
    lines += ["## 절대 금액과 평소 금액의 차이", "", "가상 고객으로 기능만 확인한 표다. 성능 결과가 아니다. "
              "V2 점수는 정상(0.1)으로 고정했다. 마지막 열은 현재 Shadow 정책의 결과다.", "",
              "|고객|거래 금액|절대 금액 단계(연구용)|평소보다 큰 금액인가|Shadow 결과|", "|---|---:|---|---|---|"]
    lines += [f"|{a}|{b:,}원|{c}|{d}|{e}|" for a, b, c, d, e in amounts(engine)]
    args.output.write_text("\n".join(lines) + "\n", encoding="utf-8", newline="\n")


if __name__ == "__main__":
    main()
