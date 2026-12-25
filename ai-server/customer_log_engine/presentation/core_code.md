# 핵심 검사 코드

저장소의 실제 코드를 옮겼다. 긴 함수는 필요한 부분만 잘랐다. 발표에는 필요한 것만 골라 쓰면 된다.

## 평소와 다른 시간대(TX05)

**추천을 철회한 규칙이다.** 시간 이상을 설명하는 참고 기록으로만 쓴다. 현재 시각의 앞뒤 1시간을 합친 과거 거래 비중이 5% 이하이면 신호를 낸다. 이력이 부족하면 판정하지 않는다. 원본은 `rules/transactions.py`에 있다.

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

관측 기간에 이체한 적 없는 상대인지 본다. 단독이면 참고로만 남긴다. 원본은 `rules/transactions.py`에 있다.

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

같은 원인의 규칙은 하나로 세고, V2 경보는 그대로 통과시킨다. 이 함수는 거래를 막지 않는다. 비교 실험에 썼으며 채택하지 않았다. 원본은 `policy_study/policies.py`에 있다.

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

## 정상과 이상거래의 시각을 같은 습관에서 뽑기

편향을 막은 부분이다. 시각은 먼저 그 고객의 습관에서 뽑고, 정한 비율만 드문 시각으로 바꾼다. 수취인 중립이면 신규 수취인 비율도 정상거래와 같게 한다. 원본은 `policy_study/worlds.py`에 있다.

```python
    if peer_neutral:
        # New recipients become as common as in normal behaviour, so their label link disappears.
        fresh = new_peer
        new_peer = lambda: fresh() if rng.random() < .10 else rng.choice(len(c.peers), p=c.weight)
    day = int(rng.integers(max(SETTINGS["anomalies_from_day"], int(np.ceil(c.joined))), days))
    usual, rare, unusual = c.moment(rng, day), c.rare_moment(rng, day), rng.random() < time_share
    at = rare if unusual else usual
```

## V2 임계값만 낮춘 경우와 비교하기

규칙이 표시한 수만큼 V2 임계값을 낮췄을 때보다 더 찾았는지 센다. 고객 단위로 다시 뽑아 95% 구간을 구한다. 원본은 `policy_study/evaluate_worlds.py`에 있다.

```python
def compare(d, flag):
    """The policy against the same model with a lower cut-off, at equal alerts and at equal recall."""
    _, block = np.unique(-d.frame.v2.to_numpy(), return_inverse=True)

    def once(w):
        size, tp = (np.r_[0, np.cumsum(np.bincount(block, x))] for x in (w, w * d.y))
        alerts, found = (w * flag).sum(), (w * flag * d.y).sum()
        reached, first = np.unique(tp, return_index=True)
        return found - np.interp(alerts, size, tp), np.interp(found, reached, size[first]) - alerts

    point = once(np.ones(len(d.y)))
    draws = np.array([once(w[d.account]) for w in d.weights])
    return {"gain_tp_same_alerts": point[0], "gain_tp_same_alerts_95": list(np.quantile(draws[:, 0], (.025, .975))),
            "saved_fp_same_recall": point[1], "saved_fp_same_recall_95": list(np.quantile(draws[:, 1], (.025, .975)))}
```

## 개인화 피처

엔진이 검증한 입력과 고객 프로필에서 계산하므로 학습과 추론의 정의가 같다. 이력이 적으면 시간 비중을 고른 분포 쪽으로 당긴다. 20개 중 일부만 옮겼다. 원본은 `personal_study/features.py`에 있다.

```python
def ratio_log(a, b):
    return log(a / b) if a and b else nan

# behaviour() 안에서 시간 비중을 구하는 부분
    near = sum(hours[(now + i) % 24] for i in (-1, 0, 1))
    # Pulled towards an even spread while there is little history, so a new customer never looks extreme.
    share = (near + PRIOR * 3 / 24) / (support + PRIOR)

# behaviour() 결과의 일부
        "amount_to_median_log": ratio_log(current.amount, same["median"]) if same else nan,
        "count_24h_to_usual_log": log((day + 1) / (profile["transactions_per_day"] + 1)) if support else nan,
        "gap_to_usual_log": ratio_log(cadence.get("since_last_s"), cadence.get("median_gap_s")),
        "pair_count_log": log(1 + pair["count"]) if pair else nan,
        "amount_to_pair_log": ratio_log(current.amount, pair["amount"]["median"]) if pair and pair["amount"] else nan,
        "profile_confidence": support / (support + PRIOR),
```

## 모델 비교와 학습

비교하는 모델은 입력만 다르다. 나무 구조의 한도는 V2와 같고 나무 수만 개발 고객에서 정한다. 원본은 `personal_study/train.py`에 있다.

```python
INPUTS = {"M1": BASE, "M2": BASE + BEHAVIOUR, "M3": BASE + RULE_INPUTS, "M4": BASE + BEHAVIOUR + RULE_INPUTS}


def fit(train, dev, columns, seed, rounds=600):
    data = lgb.Dataset(train[columns], train.y)
    return lgb.train({**PARAMS, "seed": seed}, data, rounds, [lgb.Dataset(dev[columns], dev.y, reference=data)],
                     callbacks=[lgb.early_stopping(60, verbose=False)])
```

# 서비스 연결

이체 요청에서 검사 기록까지 이어지는 코드다. **V2가 이상(LOW, HIGH)으로 판정한 거래만 검사한다.** 구현했고 가상 데이터로 시험했다. 기본은 꺼짐이다.

## 이체 요청에서 전달하기

V2 작업이 새로 등록됐을 때만 부른다. 반환값은 전과 같다. 원본은 `external/transfer/FdsClient.java`에 있다.

```java
if (submitted > 0) {
    // Record-only. It waits for the V2 result elsewhere and checks detected transfers only.
    shadow.ifPresent(check -> check.offer(id, requestNo, accountId));
    return TransferErrorCode.FDS_PENDING;
}
```

## 기다리지 않고 맡기기

목록에 넣고 바로 돌아온다. 이 시점에는 이력을 읽지도, 검사를 등록하지도 않는다. 원본은 `external/transfer/fds/ShadowJobs.java`에 있다.

```java
public void offer(String jobId, String requestNo, long accountId) {
    if (executor == null || executor.isShutdown()) return;
    if (watching.incrementAndGet() > maxWatched) {
        watching.decrementAndGet();
        skip("WATCH_FULL");
        return;
    }
    arrivals.add(new Check(jobId, requestNo, accountId));
}
```

## V2 결과를 보고 이상 거래만 검사하기

서버1의 전용 스레드가 0.5초마다 V2 결과를 읽는다. 고객 앱이 다시 묻지 않아도 된다. 정상 거래는 여기서 끝난다. `readResults()`의 마지막 부분이다.

```java
if (check.level != null && check.level != FdsPredictionResult.RiskLevel.NORMAL) {
    detected.add(check);
    check.nextTry = System.nanoTime();
} else {
    // A normal transfer ends here: no customer query and no Redis write.
    watching.decrementAndGet();
    if (reason != null) skip(reason);
}
```

## 같은 이체를 두 번 검사하지 않기

이력을 읽기 전에 표시를 잡고, 등록하는 순간 그 표시가 아직 내 것인지 Redis 안에서 다시 확인한다. 서버가 여러 대여도 검사는 한 번이다.

```java
// The reservation is checked again in the same step that registers the job, in case it ran out meanwhile.
static final String REGISTER = "if redis.call('GET', KEYS[6]) ~= ARGV[6] then return -3 end\n"
        + "local function submit()\n" + SUBMIT + "end\n" + """
        local result = submit()
        if result == -1 then
            redis.call('DEL', KEYS[6])
        else
            redis.call('SET', KEYS[6], 'done', 'EX', ARGV[7])
        end
        return result
        """;
```

## 고객 전체 계좌의 이력 조회

회원 번호로 모든 계좌를 묶고, 이번 요청보다 먼저 완료된 거래만 최근 순으로 읽는다. 원본은 `external/transfer/fds/ShadowHistory.java`에 있다.

```sql
SELECT t.account_id, t.request_type, t.amount, t.to_account_no,
       t.created_at::timestamptz AS created_at, t.processed_at::timestamptz AS processed_at
FROM public.transfer t JOIN public.account a ON a.account_id = t.account_id
WHERE a.member_id = ? AND t.request_id <> ? AND t.status = '완료'
  AND t.created_at >= CAST(? AS timestamp) - INTERVAL '90 days'
  AND t.created_at < ? AND t.processed_at < ?
ORDER BY t.created_at DESC, t.request_id DESC
LIMIT ?
```

## 계좌번호를 가명으로 바꾸기

작업마다 새로 만든 난수 키를 쓰고 저장하지 않는다. 그래서 다른 작업의 수취인과 연결할 수 없다. 원본은 같은 파일에 있다.

```java
String recipient(String accountNo) {
    byte[] digest = mac.doFinal(accountNo.getBytes(StandardCharsets.UTF_8));
    StringBuilder key = new StringBuilder("cp_");
    for (int i = 0; i < 16; i++) key.append(String.format("%02x", digest[i]));
    return key.toString();
}
```

## 명령 하나로 작업자까지 켜기

원본은 `start.py`와 `worker_supervisor.py`에 있다. 작업자는 별도 프로세스라서 멈춰도 FastAPI는 계속 동작한다.

```python
if __name__ == "__main__":
    from worker_supervisor import running_workers

    with running_workers():  # job_worker.py, and the FDS shadow worker when it is switched on
        uvicorn.run(
            app,
            host=os.getenv("AI_HOST", "127.0.0.1"),
            port=int(os.getenv("AI_PORT", "8000")),
        )
```

```python
def run_once(self):
    # Ctrl+C must reach start.py only. It then stops the workers in order.
    options = ({"creationflags": subprocess.CREATE_NEW_PROCESS_GROUP} if os.name == "nt"
               else {"start_new_session": True})
    self.process = subprocess.Popen(
        [sys.executable, *self.arguments], cwd=HERE,
        stdin=subprocess.PIPE if self.stop_by_stdin else subprocess.DEVNULL, **options)
    LOG.info("%s started (pid %s)", self.name, self.process.pid)
    try:
        while self.process.poll() is None and not self.stop.wait(0.5):
            pass
    finally:
        self.close()
    return self.process.returncode
```

## 함께 종료하기

`start.py`가 끝나면 연결된 입력이 닫히고, 검사 작업자는 하던 일을 마친 뒤 스스로 끝난다. 강제 종료일 때도 같다. 원본은 `hybrid_fds/shadow_worker.py`에 있다.

```python
def stop_with_parent(stop):
    # start.py holds the other end. It closes on a normal stop and when start.py is killed.
    os.read(sys.stdin.fileno(), 1)
    stop.set()
```
