"""Fictitious customers with expected rules written by hand. This shows behaviour, not accuracy."""
from .. import RuleEngine
from ..config import CANDIDATE
from .run_demo import NOW, example, history, iso

DAY = 86400


def _new_peer(data):
    data["request"]["recipient_key"] = "cp_" + "b" * 16


def large(data):
    data["request"]["amount"] = 100_000


def night(data):
    data["request"]["requested_at"] = data["history"]["as_of"] = iso(9 * 3600)
    _new_peer(data)


def split(data):
    data["history"]["events"] += [history(100 + i, 60 * i, 12_000 + 100 * i) for i in range(1, 5)]


def fanout(data):
    data["history"]["events"] += [history(100 + i, 60 * i, 12_000 + 100 * i, 10 + i) for i in range(1, 5)]
    _new_peer(data)


def pass_through(data):
    deposit = history(100, 600, 1_000_000)
    deposit["request_type"] = "입금"
    del deposit["recipient_key"]
    data["history"]["events"].append(deposit)
    data["request"]["amount"] = 900_000
    _new_peer(data)


def dormant(data):
    data["history"]["events"] = [history(i, (30 + i) * DAY, 12_000 + i % 3 * 1000) for i in range(1, 31)]


def accounts(data):
    data["history"]["events"] += [{**history(100 + i, 600 * i + 300, 5000, 1 + i), "account_id": 8 + i}
                                  for i in (1, 2)]


def unused(data):
    data["request"]["account_id"] = 9


def drift(data):
    for row in data["history"]["events"][:7]:
        row["amount"] *= 5


def always_large(data):
    for row in [data["request"], *data["history"]["events"]]:
        row["amount"] = 100_000_000


def newcomer(data):
    data["history"].update(since=iso(2 * DAY), events=[])


def gaps(data):
    data["history"]["complete"] = False
    data["request"]["amount"] = 100_000


# name, change, state, reviewed rules, research candidates
SCENARIOS = (
    ("평소와 같은 이체", lambda data: None, "ESTABLISHED", "", ""),
    ("기존 수취인에게 평소보다 큰 금액", large, "ESTABLISHED", "TX01 TX07", "CD01 CD02"),
    ("새벽에 처음 보는 수취인", night, "ESTABLISHED", "TX05 TX06", ""),
    ("같은 수취인에게 나누어 송금", split, "ESTABLISHED", "TX02 TX03", "CD02 CD03"),
    ("짧은 시간에 여러 수취인", fanout, "ESTABLISHED", "TX02 TX03 TX06 TX08", "CD02"),
    ("입금 직후 새 수취인에게 이동", pass_through, "ESTABLISHED", "TX01 TX06", "CD01 CD02 CD05 CD06"),
    ("한 달 쉬었다가 평소 금액", dormant, "ESTABLISHED", "", "CD04"),
    ("여러 본인 계좌에서 연속 이체", accounts, "ESTABLISHED", "", "CD07"),
    ("평소 쓰지 않던 계좌", unused, "ESTABLISHED", "", "CD08"),
    ("최근 일주일 금액 수준 상승", drift, "ESTABLISHED", "TX09", ""),
    ("원래 고액을 쓰는 고객", always_large, "ESTABLISHED", "", ""),
    ("이력이 없는 신규 고객", newcomer, "NO_HISTORY", "", ""),
    ("이력이 일부 누락된 고객", gaps, "INCOMPLETE", "", ""),
)


def run():
    engine = RuleEngine(candidate_path=CANDIDATE)
    for name, change, state, rules, candidates in SCENARIOS:
        data = example()
        change(data)
        report = engine.inspect(data, now=NOW)
        fired = [" ".join(r["rule_id"] for r in rows if r["signal"])
                 for rows in (report["rules"], report["candidates"]["rules"])]
        yield name, (state, rules, candidates), (report["profile"] and report["profile"]["state"], *fired)


def main():
    for name, expected, actual in run():
        print(f"{'일치' if expected == actual else '불일치'} | {name} | {actual[0]} | "
              f"규칙 {actual[1] or '-'} | 후보 {actual[2] or '-'}")


if __name__ == "__main__":
    main()
