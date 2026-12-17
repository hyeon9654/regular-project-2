"""Independent synthetic development generator and training-only profile smoothing."""
import numpy as np
import pandas as pd

from fds_model.features import COMPLETED, DEPOSIT, TRANSFER, WITHDRAWAL
from fds_model.synthetic_v4 import SCHEMA

NOVEL_SEED = 613


def novel_events(seed=NOVEL_SEED, accounts=1400):
    rng = np.random.default_rng(seed)
    origin = pd.Timestamp("2027-05-01")
    boundary = origin + pd.Timedelta(days=30)
    records, metadata = [], []
    for i in range(accounts):
        key = f"PH2-{seed}-A{i:05d}"
        birth = 30 if i % 5 == 0 else 0
        mean = rng.lognormal(11.1, .72)
        n = int(np.clip(rng.lognormal(3.1, .65), 5, 90))
        # Shared normal calendar with weekly regularity and clustered sessions across both labels.
        days = np.sort(rng.uniform(birth, 64, n))
        daily = np.where(days > 43, (16+i%9)%24, (8+i%13)%24)
        dates = origin + pd.to_timedelta(np.floor(days), unit="D") + pd.to_timedelta(
            np.clip(daily + rng.normal(0, 2.9, n), 0, 23.95), unit="h")
        dates = dates.sort_values()
        eligible = np.flatnonzero(dates >= boundary)
        assigned = rng.choice(eligible) if len(eligible) and rng.random() < .34 else -1
        family = rng.choice(["counterparty_rotation", "overnight_activity", "amount_step_change"])
        for j, when in enumerate(dates):
            y = int(j == assigned)
            amount = mean * rng.lognormal(.13 if when.day > 19 else 0, .8)
            kind = rng.choice([DEPOSIT, WITHDRAWAL, TRANSFER], p=[.27,.33,.40])
            peer = f"PH2-{seed}-P{(i*13 + rng.integers(8 if j<12 else 18)) % 2500:04d}"
            if y and family == "counterparty_rotation":
                kind = TRANSFER
                peer = f"PH2-{seed}-P{rng.integers(2500):04d}"
            if y and family == "overnight_activity":
                when = when.normalize() + pd.Timedelta(hours=float(rng.uniform(.2, 6.5)))
                if rng.random()<.65:
                    kind = WITHDRAWAL
            if y and family == "amount_step_change":
                amount *= rng.lognormal(.50, .50)
            row_id = f"{key}-R{j:03d}"
            split = "warmup" if when<boundary else "validation"
            records.append((row_id,row_id,split,key,kind,max(100,int(amount)),peer if kind==TRANSFER else None,
                            when,when+pd.Timedelta(seconds=int(rng.integers(1,1200))),COMPLETED,y))
            metadata.append((row_id,family if y else "normal"))
    frame = pd.DataFrame(records,columns=SCHEMA).set_index("request_id")
    if frame.loc[frame.split.eq("warmup"),"target"].any() or not frame.index.is_unique:
        raise ValueError("Invalid novel synthetic cohort")
    return frame, pd.DataFrame(metadata,columns=["request_id","scenario"]).set_index("request_id")


SMOOTH = ["smoothed_amount_ratio","smoothed_hour_rarity","profile_confidence"]
PERSONAL = ["account_amount_percentile","amount_ratio_median","time_rarity","recipient_familiarity"]


def fit_priors(train, typed):
    labels = train.request_type if typed else pd.Series("ALL",index=train.index)
    amount = train.amount.groupby(labels,observed=True).median().to_dict()
    hours = train.created_at.dt.hour
    weights = pd.crosstab(labels,hours).reindex(columns=range(24),fill_value=0)+1
    probability = weights.div(weights.sum(axis=1),axis=0)
    return {"typed":typed,"amount":amount,"hour":{key:list(row) for key,row in probability.iterrows()},
            "rows":len(train),"strength":8}


def smooth(frame, priors):
    kind = frame.request_type.astype(object) if priors["typed"] else pd.Series("ALL",index=frame.index)
    amount_prior = kind.map(priors["amount"]).astype(float)
    clock_prior = np.array([priors["hour"][key][hour] for key,hour in zip(kind,frame.created_at.dt.hour)])
    # Identical-type completed count is consistent with the V2 three-calendar-month amount mean.
    count = frame.count_3m.fillna(0).clip(lower=0)
    strength = priors["strength"]
    denominator = count+strength
    blended_amount = (count*frame.avg_amount_3m.fillna(0)+strength*amount_prior)/denominator
    recent_n = frame.history_count.clip(0,64)
    frequency = frame.hour_frequency.clip(lower=0)
    probability = (frequency + strength*clock_prior)/(recent_n+strength)
    return frame.assign(smoothed_amount_ratio=frame.amount/blended_amount,
                        smoothed_hour_rarity=-np.log(probability.clip(lower=1e-12)),
                        profile_confidence=count/denominator)
