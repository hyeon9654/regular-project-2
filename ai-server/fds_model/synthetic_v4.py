"""Offline synthetic overlays with paired class interventions."""
import numpy as np
import pandas as pd

from fds_model.features import COMPLETED, DEPOSIT, TRANSFER, WITHDRAWAL

VERSION = "fink-synthetic-v4.1"
TYPES = [DEPOSIT, WITHDRAWAL, TRANSFER]
SCHEMA = ["request_id", "request_no", "split", "account_id", "request_type", "amount",
          "to_account_no", "created_at", "processed_at", "status", "target"]
FAMILIES = ["relative_amount", "activity_time", "frequency_context", "recipient_change",
            "type_change", "compound", "ambiguous"]
HELD_OUT = "regime_change"
SETTINGS = {"normal_mix": [.29, .33, .38], "amount_range": [500, 30_000_000],
            "active_hours": [2, 8, 12, 16, 21], "min_processing_seconds": 2}


def perturb(source, seed, name, normal=False, anomaly=False, held_out=False):
    """Keep the paired account timeline; alter only designated development rows."""
    frame = source.reset_index()[SCHEMA].copy() if "request_id" not in source else source[SCHEMA].copy()
    frame = frame.sort_values(["account_id", "created_at", "request_id"], kind="stable").reset_index(drop=True)
    rng = np.random.default_rng(seed)
    # Independent streams drawn before applying either factor. The combined arm is exactly their union.
    categories = pd.factorize(frame.account_id, sort=True)[0]
    n_accounts = categories.max() + 1
    prefix = f"{name}-{seed}"
    ids = frame.request_id.astype("string")
    frame["request_id"] = prefix + "-R" + ids
    frame["request_no"] = frame.request_id
    frame["account_id"] = pd.Series(categories, index=frame.index).map(lambda i: f"{prefix}-A{i:06d}")
    namespace = frame.to_account_no.astype("string")
    frame["to_account_no"] = (prefix + "-P" + namespace).where(namespace.notna() & namespace.ne(""))
    scale = rng.lognormal(np.log(90_000), .85, n_accounts)[categories]
    rate = rng.uniform(.08, .48, n_accounts)[categories]
    popularity = rng.integers(2, 18, n_accounts)[categories]
    preferred_hour = rng.choice(SETTINGS["active_hours"], n_accounts)[categories]
    routine = rng.random(len(frame)) < rate
    large = rng.random(len(frame)) < .074
    period = pd.to_datetime(frame.created_at).dt.dayofyear.to_numpy()
    drift = np.exp(.55 * np.sin(period / 31 + categories % 17))
    amount = scale * drift * rng.lognormal(0, .78, len(frame))
    amount *= np.where(routine, 1.25, 1) * np.where(large, rng.uniform(6, 36, len(frame)), 1)
    generated_type = rng.choice(TYPES, p=SETTINGS["normal_mix"], size=len(frame))
    recipient = np.where(routine, 0, rng.integers(0, popularity))
    new_target = pd.Series([f"{prefix}-PNEW{a:06d}-{r}" for a, r in zip(categories, recipient)])
    independent = pd.Series(rng.integers(0, 99999, len(frame))).map(lambda i: f"{prefix}-PALT{i:05d}")
    normal_target = new_target.where(rng.random(len(frame)) >= .20, independent)
    families = rng.choice(FAMILIES + ([HELD_OUT] if held_out else []), len(frame))
    strength = rng.lognormal(.7, .8, len(frame))
    # Some positive interventions intentionally overlap ordinary simulated behavior.
    pos_amount = scale * drift * rng.lognormal(0, .95, len(frame))
    pos_amount *= np.where(np.isin(families, ["relative_amount", "compound", HELD_OUT]), strength, 1)
    changed_type = np.where(np.isin(families, ["type_change", "compound", HELD_OUT]), generated_type,
                            frame.request_type)
    changed_recipient = np.where(np.isin(families, ["recipient_change", "compound", HELD_OUT]),
                                 independent, frame.to_account_no.fillna(new_target))
    enabled = frame.split.ne("warmup") & frame.target.eq(1)
    normals = frame.target.eq(0) & frame.split.ne("warmup")
    edit_normal = normals & normal
    edit_positive = enabled & anomaly
    original_created = frame.created_at.copy()
    previous = original_created.groupby(categories).shift().fillna(original_created)
    following = original_created.groupby(categories).shift(-1).fillna(original_created)
    # Leave a margin so moving multiple nearby events cannot reverse their original ordering.
    before = (original_created - previous).dt.total_seconds().to_numpy() * .45
    after = (following - original_created).dt.total_seconds().to_numpy() * .45
    hour = original_created.dt.hour.to_numpy()
    shift_normal = ((preferred_hour - hour + 12) % 24 - 12) * 3600 + rng.normal(0, 1800, len(frame))
    shift_anomaly = np.where(np.isin(families, ["activity_time", "compound", HELD_OUT]),
                             rng.normal(0, 5*3600, len(frame)),
                             np.where(families == "frequency_context", -before * rng.uniform(.1, .95, len(frame)), 0))
    delta = np.where(edit_normal, shift_normal, np.where(edit_positive, shift_anomaly, 0))
    delta = np.clip(delta, -before, after)
    lower = frame.groupby("split", observed=True).created_at.transform("min")
    upper = frame.groupby("split", observed=True).created_at.transform("max")
    new_time = (original_created + pd.to_timedelta(delta, unit="s")).clip(lower, upper)
    frame["created_at"] = new_time
    frame["processed_at"] = frame.processed_at + (new_time - original_created)
    frame.loc[edit_normal, "request_type"] = generated_type[edit_normal]
    frame.loc[edit_positive, "request_type"] = changed_type[edit_positive]
    low, high = SETTINGS["amount_range"]
    frame.loc[edit_normal, "amount"] = np.rint(amount[edit_normal]).clip(low, high).astype(np.int64)
    frame.loc[edit_positive, "amount"] = np.rint(pos_amount[edit_positive]).clip(low, high).astype(np.int64)
    frame.loc[edit_normal, "to_account_no"] = normal_target[edit_normal]
    frame.loc[edit_positive, "to_account_no"] = changed_recipient[edit_positive]
    edited = edit_normal | edit_positive
    frame.loc[edited & frame.request_type.ne(TRANSFER), "to_account_no"] = pd.NA
    # Seeded account profile attributes overlap rather than partitioning accounts.
    profile = np.full(len(frame), "mixed", dtype=object)
    profile = np.where(rate > .38, "regular", profile)
    profile = np.where(scale > 185000, "large_amount", profile)
    profile = np.where(scale < 45000, "small_amount", profile)
    profile = np.where(preferred_hour == 2, "night_or_mixed", profile)
    profile = np.where(popularity > 13, "many_counterparties", profile)
    meta = pd.DataFrame({
        "request_id": frame.request_id, "event_group_id": frame.account_id,
        "scenario_id": np.where(edit_positive, families, np.where(enabled, "legacy_unmapped", "none")),
        "profile_type": profile, "preferred_hour": preferred_hour, "regular_probability": rate,
        "counterparty_pool_size": popularity, "generator_version": VERSION, "generator_seed": seed,
        "source_dataset_version": "independent-v4" if held_out else "fink-v1-prepared",
        "intervention": np.select([edit_normal, edit_positive], ["normal", "anomaly"], default="retained"),
    })
    result = frame.set_index("request_id")
    validate(result, meta)
    return result, meta


def development(seed, name, accounts=2200, prevalence=.02):
    rng = np.random.default_rng(seed)
    rows = []
    origin = pd.Timestamp("2027-01-01")
    for account in range(accounts):
        count = int(np.clip(rng.lognormal(3.15, .75), 3, 140))
        cold = rng.random() < .18
        interval = np.cumsum(rng.exponential(2.5 if not cold else .65, count))
        interval = 72 * interval / max(interval[-1], 72) + (32 if cold else 0)
        timeline = origin + pd.to_timedelta(interval, unit="D")
        for j, when in enumerate(timeline):
            split = "warmup" if when < origin + pd.Timedelta(days=30) else "validation"
            kind = rng.choice(TYPES, p=[.24, .31, .45])
            rows.append((f"{account}-{j}", f"D{account}-{j}", split, str(account), kind,
                         int(rng.lognormal(11, .9)), f"{account}-{rng.integers(9)}" if kind == TRANSFER else None,
                         when, when + pd.Timedelta(seconds=int(rng.integers(2, 900))), COMPLETED, 0))
    frame = pd.DataFrame(rows, columns=SCHEMA)
    eligible = frame.index[frame.split.eq("validation")].to_numpy()
    frame.loc[rng.choice(eligible, round(len(eligible)*prevalence), replace=False), "target"] = 1
    return perturb(frame, seed + 1, name, True, True, held_out=True)


def validate(frame, meta):
    if (not frame.index.is_unique or not meta.request_id.is_unique
            or not np.array_equal(frame.index, meta.request_id)
            or frame.created_at.isna().any() or (frame.processed_at.dropna() <
                frame.created_at.loc[frame.processed_at.notna()]).any()
            or not frame.target.isin([0, 1]).all() or not frame.request_type.isin(TYPES).all()
            or not frame.amount.gt(0).all() or frame.loc[frame.split.eq("warmup"), "target"].any()
            or not frame.split.isin(["warmup", "train", "validation"]).all()):
        raise ValueError("Invalid generated synthetic data")
    if not (meta.loc[meta.intervention.eq("anomaly"), "scenario_id"] != "none").all():
        raise ValueError("Anomaly intervention has no scenario")
