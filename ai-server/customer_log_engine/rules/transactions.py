"""Payment behaviour signals. Thresholds apply to the past plus the stated request only."""
from ..schemas import KST, Rule
from .common import missing, outcome, unknown


def amount_jump(ctx, min_count, ratio, mad_multiple):
    gap = ctx.established()
    if gap:
        return gap
    group = ctx.profile["same_kind"]
    if ctx.profile["same_kind_count"] < min_count:
        return unknown("FEW_SAME_KIND")
    limit = max(group["median"] * ratio, group["median"] + mad_multiple * group["mad"])
    return outcome(ctx.current.amount >= limit, "동일 유형 중앙값 배수와 MAD 가산 기준 중 큰 값과 비교",
                   ctx.current.amount, limit, "KRW", group["median"])


def frequency(ctx, window_s, min_count, ratio):
    gap = ctx.established()
    if gap:
        return gap
    recent = len(ctx.recent("history", window_s))
    prior = ctx.profile["support"] - recent
    seconds = (ctx.current.at - ctx.data.windows["history"].since).total_seconds() - window_s
    if prior <= 0 or seconds <= 0:
        return unknown("NO_OLDER_BASELINE")
    baseline = prior * window_s / seconds
    limit = max(min_count, baseline * ratio)
    return outcome(recent + 1 >= limit,
                   f"최근 {window_s}초 요청 포함 {recent+1}건을 앞선 기간의 환산 빈도와 비교",
                   recent + 1, limit, "COUNT", baseline)


def burst(ctx, window_s, min_count):
    gap = ctx.coverage("history", window_s)
    if gap:
        return gap
    n = len(ctx.recent("history", window_s)) + 1
    return outcome(n >= min_count, f"직전 완료 이력과 현재 요청을 합쳐 {window_s}초간 {n}건", n, min_count, "COUNT")


def identical(ctx, window_s, min_count):
    if ctx.current.request_type != "이체":
        return missing("NON_TRANSFER")
    gap = ctx.coverage("history", window_s)
    if gap:
        return gap
    n = 1 + sum(e.transaction.request_type == "이체" and e.transaction.amount == ctx.current.amount
                for e in ctx.recent("history", window_s))
    return outcome(n >= min_count, f"현재 요청 포함 {window_s}초간 동일액 이체 {n}건", n, min_count, "COUNT")


def unusual_hour(ctx, max_share):
    gap = ctx.established()
    if gap:
        return gap
    hour = ctx.current.at.astimezone(KST).hour
    count = sum(ctx.profile["hour_counts_kst"][(hour+i) % 24] for i in (-1, 0, 1))
    share = count / ctx.profile["support"]
    return outcome(share <= max_share, "한국 시각 기준 현재 시간대와 양옆 시간대의 과거 비중 비교",
                   share, max_share, "SHARE", sense="AT_MOST")


def new_peer(ctx, min_peers):
    if ctx.current.request_type != "이체":
        return missing("NON_TRANSFER")
    gap = ctx.established()
    if gap:
        return gap
    if ctx.profile["recipients"] < min_peers:
        return unknown("FEW_TRANSFER_PEERS")
    count = ctx.profile["current_pair"]["count"]
    return outcome(count == 0, "관측 기간 내 고객의 완료 이체 상대와 대조", count, 0, "COUNT", sense="AT_MOST")


def changed_pair(ctx, min_count, ratio):
    if ctx.current.request_type != "이체":
        return missing("NON_TRANSFER")
    gap = ctx.established()
    if gap:
        return gap
    pair = ctx.profile["current_pair"]
    if pair["count"] < min_count:
        return unknown("FEW_PAIR_TRANSFERS")
    usual = pair["amount"]["median"]
    return outcome(ctx.current.amount >= usual * ratio,
                   f"동일 수취인 과거 {pair['count']}건의 중앙값 대비 금액 변화",
                   ctx.current.amount, usual * ratio, "KRW", usual)


def fanout(ctx, window_s, min_peers):
    if ctx.current.request_type != "이체":
        return missing("NON_TRANSFER")
    gap = ctx.coverage("history", window_s)
    if gap:
        return gap
    keys = {e.transaction.recipient_key for e in ctx.recent("history", window_s)
            if e.transaction.request_type == "이체"}
    keys.add(ctx.current.recipient_key)
    return outcome(len(keys) >= min_peers, f"현재 요청 포함 {window_s}초간 서로 다른 수취 계좌 {len(keys)}개",
                   len(keys), min_peers, "COUNT")


def drift(ctx, min_recent, min_older, ratio):
    gap = ctx.established()
    if gap:
        return gap
    p = ctx.profile
    if p["older_count"] < min_older or p["recent_count"] < min_recent:
        return unknown("FEW_PERIOD_SAMPLES")
    return outcome(p["recent"]["median"] >= ratio * p["older"]["median"],
                   f"현재 거래를 뺀 최근 {p['recent_days']}일 중앙값과 앞선 기간 비교",
                   p["recent"]["median"], ratio * p["older"]["median"], "KRW", p["older"]["median"])


TIME = ("request.requested_at", "history.created_at")
VALUE = ("request.amount", "history.amount", "request.request_type", "history.request_type")
PEER = ("request.recipient_key", "history.recipient_key")
RULES = (
    Rule("TX01", "개인 금액 급증", "transaction", "amount", VALUE, amount_jump),
    Rule("TX02", "개인 빈도 급증", "transaction", "velocity", TIME, frequency),
    Rule("TX03", "단시간 반복 거래", "transaction", "velocity", TIME, burst),
    Rule("TX04", "동일액 반복 송금", "transaction", "velocity", TIME + VALUE, identical),
    Rule("TX05", "평소와 다른 시간대", "behavior", "clock", TIME, unusual_hour),
    Rule("TX06", "관측 기간 신규 수취인", "relationship", "relationship", PEER, new_peer),
    Rule("TX07", "기존 상대 금액 급증", "relationship", "amount", PEER + VALUE, changed_pair),
    Rule("TX08", "단시간 다수 수취인", "relationship", "velocity", PEER + TIME, fanout),
    Rule("TX09", "최근 금액 분포 변화", "behavior", "amount", TIME + ("history.amount",), drift),
)
