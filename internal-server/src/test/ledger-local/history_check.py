"""DB1 팀 스키마를 재현한 별도 DB에서 새 읽기 API를 HTTP로 확인한다."""
from urllib.parse import urlencode


def exercise_history(port, customer, sql, http):
    checks = 0
    root = "/api/customer/transfers/accounts"

    def expect(actual, expected, label):
        nonlocal checks
        if actual != expected:
            raise AssertionError(f"{label}: expected {expected!r}, got {actual!r}")
        checks += 1

    def get(path, headers=customer):
        return http(port, "GET", path, headers=headers)

    def url(account=1, **query):
        path = f"{root}/{account}/history"
        return path + ("?" + urlencode(query) if query else "")

    def identifiers(rows):
        return [row["txNo"] or row["requestNo"] for row in rows]

    def rows(**query):
        status, body = get(url(**query))
        expect(status, 200, f"list {query}")
        return body

    def expect_error(path, status, code):
        actual, body = get(path)
        expect((actual, body.get("code")), (status, code), path)

    before = sql("SELECT (SELECT count(*) FROM ledger), (SELECT count(*) FROM transfer)")
    ordered = ["TX-OUT", "TX-IN", "RQ-REJECTED", "RQ-PENDING", "RQ-DEPOSIT", "TX-WITHDRAW", "TX-DEPOSIT"]
    expect(identifiers(rows()), ordered[:5], "default page size and all filter")
    all_rows = rows(type="전체", size=100)
    expect(identifiers(all_rows), ordered, "stable same-time order and exact-link-only union")
    expect([row["status"] for row in all_rows], ["완료", "완료", "거절", "처리중", "처리중", "완료", "완료"],
           "completed, pending and rejected")
    expect(identifiers(rows(type="입금")), ["RQ-DEPOSIT", "TX-DEPOSIT"], "deposit filter")
    expect(identifiers(rows(type="출금")), ["RQ-REJECTED", "TX-WITHDRAW"], "withdrawal filter")
    expect(identifiers(rows(type="이체입금")), ["TX-IN"], "incoming filter")
    expect(identifiers(rows(type="이체출금")), ["TX-OUT", "RQ-PENDING"], "outgoing filter")
    expect(identifiers(rows(page=1, size=2)), ordered[2:4], "offset page")
    expect(identifiers(rows(page=3, size=2)), ordered[6:], "last page")
    expect(rows(page=4, size=2), [], "page past end")

    outgoing, incoming, rejected, pending, _, withdrawal, deposit = all_rows
    expect((outgoing["requestNo"], outgoing["after"], outgoing["amount"]), ("RQ-POSTED", 90, -50), "linked posting")
    expect((incoming["requestNo"], incoming["after"], incoming["amount"]), (None, 140, 70), "unlinked incoming")
    expect((withdrawal["requestNo"], withdrawal["amount"], deposit["requestNo"], deposit["amount"]),
           (None, -30, None, 100), "unlinked historical cash entries and signs")
    expect((outgoing["fromAccountNo"], outgoing["toAccountNo"], incoming["fromAccountNo"], incoming["toAccountNo"]),
           ("111-001", "222-002", "222-002", "111-001"), "transfer direction")
    expect((outgoing["at"], outgoing["processedAt"]), ("2026-12-09T10:04:00", "2026-12-09T10:04:01"),
           "original posted time and separate completion time")
    expect((pending["at"], pending["processedAt"], rejected["at"], rejected["processedAt"]),
           ("2026-12-09T10:04:00", None, "2026-12-09T10:04:00", "2026-12-09T10:06:00"), "request times")
    expect([(row["txNo"], row["after"], row["reason"]) for row in (pending, rejected)],
           [(None, None, None), (None, None, None)], "no invented posting or rejection data")
    expect((deposit["name"], incoming["name"]), ("입금 메모", "이체입금"), "memo and type fallback")
    for tx_no, listing in (("TX-OUT", outgoing), ("TX-IN", incoming)):
        expect(get(f"{url()}/entries/{tx_no}"), (200, listing), f"detail {tx_no}")

    expect(get(url(3)), (200, []), "owned empty account")
    for path in (url(2), url(999), f"{url(2)}/entries/TX-OTHER", f"{url()}/entries/TX-OTHER",
                 f"{url(3)}/entries/TX-OUT", f"{url()}/entries/RQ-PENDING"):
        expect_error(path, 404, "RESOURCE_NOT_FOUND")
    expect_error(url(type="이자"), 400, "INVALID_HISTORY_TYPE")
    expect_error(url(size=101), 400, "INVALID_PAGE")
    expect_error(url(page=-1), 400, "INVALID_PAGE")
    expect_error(f"{url()}/entries/" + "X" * 31, 400, "INVALID_TRANSACTION_NO")
    expect(get(url(), headers={})[0], 401, "customer JWT required")
    expect(sql("SELECT (SELECT count(*) FROM ledger), (SELECT count(*) FROM transfer)"), before, "no trade writes")

    sql("REVOKE SELECT ON ledger FROM fink_transfer_app")
    expect_error(url(), 503, "HISTORY_UNAVAILABLE")
    expect_error(f"{url()}/entries/TX-OUT", 503, "HISTORY_UNAVAILABLE")
    sql("GRANT SELECT ON ledger TO fink_transfer_app; ALTER TABLE ledger DROP COLUMN memo")
    expect_error(url(3), 503, "HISTORY_UNAVAILABLE")
    return checks
