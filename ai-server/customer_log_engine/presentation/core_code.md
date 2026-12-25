# 핵심 검사 코드

저장소의 실제 코드를 그대로 옮겼다. 발표에는 필요한 것만 골라 쓰면 된다.

## 평소와 다른 시간대(TX05)

현재 시각의 앞뒤 1시간을 합친 과거 거래 비중이 5% 이하이면 신호를 낸다. 이력이 부족하면 판정하지 않는다. 원본은 `rules/transactions.py`에 있다.

```python
def unusual_hour(ctx, max_share):
    gap = ctx.established()
    if gap:
        return gap
    hour = ctx.current.at.astimezone(KST).hour
    count = sum(ctx.profile["hour_counts_kst"][(hour+i) % 24] for i in (-1, 0, 1))
    share = count / ctx.profile["support"]
    return outcome(share <= max_share, "한국 시각 기준 현재 시간대와 양옆 시간대의 과거 비중 비교",
                   share, max_share, "SHARE", sense="AT_MOST")
```

## 개인 금액 급증(TX01)

같은 유형 거래의 중앙값 4배와, 중앙값에 흩어진 정도(MAD)의 6배를 더한 값 중 큰 쪽과 비교한다. 원본은 `rules/transactions.py`에 있다.

```python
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
```

## 신규 수취인(TX06)

관측 기간에 이체한 적 없는 상대인지 본다. 추천안에서는 단독이면 참고로만 남긴다. 원본은 `rules/transactions.py`에 있다.

```python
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
```

## 독립 원인 묶기와 분류

같은 원인의 규칙은 하나로 세고, V2 경보는 그대로 통과시킨다. 이 함수는 거래를 막지 않는다. 원본은 `policy_study/policies.py`에 있다.

```python
def classify(fired, v2_alert, policy):
    """fired: rule ids with a signal. Several rules with one cause count once."""
    causes = sorted({policy["causes"][rule] for rule in fired})
    if v2_alert:
        tier = "V2_ALERT"  # the existing result, passed through unchanged
    elif len(causes) >= policy["min_causes"]:
        tier = "CRITICAL_CANDIDATE"
    elif fired & set(policy["review_rules"]):
        tier = "REVIEW"
    elif fired:
        tier = "REFERENCE"
    else:
        tier = "NONE"
    return {"tier": tier, "causes": causes, "newPeer": "RAISED" if "TX06" in fired and len(causes) > 1
            else "REFERENCE" if "TX06" in fired else None}
```
