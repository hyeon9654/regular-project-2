"""Research candidates. Never part of RULES, signals or a shadow decision until approved."""
from ..schemas import Rule
from .common import missing, outcome, unknown
from .transactions import PEER, TIME, VALUE

OUTFLOW = ("출금", "이체")
ACCOUNT = ("request.account_id", "history.account_id")


def above_maximum(ctx, min_count, ratio):
    gap = ctx.established()
    if gap:
        return gap
    if ctx.profile["same_kind_count"] < min_count:
        return unknown("FEW_SAME_KIND")
    top = ctx.profile["same_kind"]["max"]
    return outcome(ctx.current.amount >= top * ratio, "동일 유형의 관측 기간 최대 금액과 비교",
                   ctx.current.amount, top * ratio, "KRW", top)


def daily_total(ctx, min_active_days, ratio):
    if ctx.current.request_type not in OUTFLOW:
        return missing("NOT_OUTFLOW")
    gap = ctx.established()
    if gap:
        return gap
    flow = ctx.profile["outflow"]
    if flow["prior_active_days"] < min_active_days:
        return unknown("FEW_ACTIVE_DAYS")
    limit = flow["prior_daily_max"] * ratio
    return outcome(flow["last_24h_with_current"] >= limit, "요청 포함 24시간 출금·이체 합계를 이전 24시간 구간의 최대 합계와 비교",
                   flow["last_24h_with_current"], limit, "KRW", flow["prior_daily_max"])


def same_peer(ctx, window_s, min_count):
    if ctx.current.request_type != "이체":
        return missing("NON_TRANSFER")
    gap = ctx.coverage("history", window_s)
    if gap:
        return gap
    n = 1 + sum(e.transaction.recipient_key == ctx.current.recipient_key for e in ctx.recent("history", window_s))
    return outcome(n >= min_count, f"현재 요청 포함 {window_s}초간 동일 수취인 이체 {n}건", n, min_count, "COUNT")


def dormant(ctx, min_gap_s, ratio):
    gap = ctx.established()
    if gap:
        return gap
    cadence = ctx.profile["cadence"]
    limit = max(min_gap_s, cadence["median_gap_s"] * ratio)
    return outcome(cadence["since_last_s"] >= limit, "마지막 완료 거래 후 경과 시간을 평소 간격과 비교",
                   cadence["since_last_s"], limit, "SECONDS", cadence["median_gap_s"])


def new_peer_amount(ctx, min_count, ratio):
    if ctx.current.request_type != "이체":
        return missing("NON_TRANSFER")
    gap = ctx.established()
    if gap:
        return gap
    if ctx.profile["same_kind_count"] < min_count:
        return unknown("FEW_SAME_KIND")
    if ctx.profile["current_pair"]["count"]:
        return outcome(False, "관측 기간에 거래한 수취인")
    top = ctx.profile["same_kind"]["p90"]
    return outcome(ctx.current.amount >= top * ratio, "처음 보는 수취인에게 보내는 금액을 평소 이체의 90백분위와 비교",
                   ctx.current.amount, top * ratio, "KRW", top)


def pass_through(ctx, window_s, min_share):
    if ctx.current.request_type not in OUTFLOW:
        return missing("NOT_OUTFLOW")
    gap = ctx.coverage("history", window_s)
    if gap:
        return gap
    rows = [e.transaction for e in ctx.recent("history", window_s)]
    received = sum(x.amount for x in rows if x.request_type == "입금")
    if not received:
        return outcome(False, f"최근 {window_s}초 입금 없음")
    first = min(x.at for x in rows if x.request_type == "입금")
    sent = ctx.current.amount + sum(x.amount for x in rows if x.request_type in OUTFLOW and x.at > first)
    return outcome(sent / received >= min_share, f"최근 {window_s}초 입금액 대비 이후 출금·이체 비율",
                   sent / received, min_share, "SHARE")


def many_accounts(ctx, window_s, min_accounts):
    if ctx.current.request_type not in OUTFLOW:
        return missing("NOT_OUTFLOW")
    gap = ctx.coverage("history", window_s)
    if gap:
        return gap
    n = len({ctx.current.account_id} | {e.transaction.account_id for e in ctx.recent("history", window_s)
                                        if e.transaction.request_type in OUTFLOW})
    return outcome(n >= min_accounts, f"현재 요청 포함 {window_s}초간 출금·이체에 쓴 본인 계좌 {n}개", n, min_accounts, "COUNT")


def unused_account(ctx, min_count):
    gap = ctx.established()
    if gap:
        return gap
    if ctx.profile["support"] < min_count:
        return unknown("FEW_TRANSACTIONS")
    n = ctx.profile["accounts"]["current_count"]
    return outcome(n == 0, "관측 기간 내 현재 계좌의 완료 거래 건수", n, 0, "COUNT", sense="AT_MOST")


CANDIDATES = {r.rule_id: r for r in (
    Rule("CD01", "개인 최대 금액 초과", "transaction", "amount", VALUE, above_maximum),
    Rule("CD02", "하루 누적 금액 급증", "transaction", "amount", TIME + VALUE, daily_total),
    Rule("CD03", "동일 수취인 단기 반복", "relationship", "velocity", PEER + TIME, same_peer),
    Rule("CD04", "장기 미사용 후 거래", "behavior", "clock", TIME, dormant),
    Rule("CD05", "신규 수취인 고액 이체", "relationship", "relationship", PEER + VALUE, new_peer_amount),
    Rule("CD06", "입금 직후 자금 이동", "transaction", "flow", TIME + VALUE, pass_through),
    Rule("CD07", "단시간 다수 계좌 출금", "transaction", "velocity", ACCOUNT + TIME, many_accounts),
    Rule("CD08", "평소 쓰지 않던 계좌", "behavior", "account", ACCOUNT, unused_account),
)}
