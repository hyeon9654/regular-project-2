"""The five fictitious cases of slide 4-5, run by the real engine: python -m customer_log_engine.examples.slide_cases"""
from .run_demo import NOW, example, history, iso
from .. import RuleEngine


def cases():
    usual = example()
    yield "13,000원, 늘 보내던 상대", usual
    jump = example()
    jump["request"]["amount"] = 52000
    yield "52,000원(평소의 4배), 늘 보내던 상대", jump
    burst = example()
    burst["request"].update(amount=160000, recipient_key="cp_000000000000000b")
    burst["history"]["events"].extend(history(50 + i, 10 + i * 15, 160000, 3 + i) for i in range(4))
    yield "160,000원, 새 수취인, 직전 1분에 이체 4건", burst
    few = example()
    few["request"]["amount"] = 52000
    del few["history"]["events"][9:]
    yield "52,000원, 과거 거래 9건", few
    future = example()
    future["history"]["events"][0].update(created_at=iso(-60), processed_at=iso(-61), available_at=iso(-62))
    yield "13,000원, 미래 시각 로그 1건 포함", future


def rows(engine=None):
    engine = engine or RuleEngine()
    for name, payload in cases():
        report = engine.inspect(payload, now=NOW)
        if report["validation"]["status"] != "PASS":
            result = "입력 전체 거부 (" + report["validation"]["issues"][0]["code"] + ")"
        elif report["profile"]["state"] != "ESTABLISHED":
            result = "개인 기준 판정 보류 (" + report["profile"]["state"] + ")"
        else:
            fired = [r["rule_id"] for r in report["rules"] if r["signal"]]
            groups = [g["group"] for g in report["signals"]]
            result = f"{'·'.join(fired)} 신호, 그룹 {len(groups)}개 ({', '.join(groups)})" if fired else "신호 없음"
        yield name, result


if __name__ == "__main__":
    for row in rows():
        print(" | ".join(row))
