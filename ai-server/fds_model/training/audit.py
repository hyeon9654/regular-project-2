"""Independent, deliberately small point-in-time reference checks."""
import numpy as np
import pandas as pd

from fds_model.features import COMPLETED, FEATURES, TRANSFER, compute_features


def reference_features(history, current):
    t = current.created_at
    prior = history[history.created_at.lt(t)]
    ready = prior[prior.status.eq(COMPLETED) & prior.processed_at.lt(t)]
    lower = t - pd.DateOffset(months=3)
    same_type = ready.loc[ready.created_at.ge(lower) & ready.request_type.eq(current.request_type), "amount"]
    std = same_type.std(ddof=0)
    transfers = ready[ready.created_at.ge(t - pd.Timedelta(days=7)) & ready.request_type.eq(TRANSFER)]
    ratio = np.nan
    if current.request_type == TRANSFER and pd.notna(current.to_account_no) and len(transfers):
        ratio = transfers.to_account_no.eq(current.to_account_no).fillna(False).sum() / len(transfers)
    hours = (prior.loc[prior.created_at.ge(lower), "created_at"] -
             prior.loc[prior.created_at.ge(lower), "created_at"].dt.normalize()).dt.total_seconds() / 3600
    vectors = np.exp(hours.to_numpy() * (2j * np.pi / 24))
    average = vectors.mean() if len(vectors) else 0
    hour = (t - t.normalize()).total_seconds() / 3600
    deviation = abs((hour - np.angle(average) * 12 / np.pi + 12) % 24 - 12) if abs(average) > 1e-12 else np.nan
    return [
        (t - prior.created_at.max()).value / 1e9 if len(prior) else np.nan,
        prior.created_at.ge(t - pd.Timedelta(minutes=10)).sum(),
        prior.created_at.ge(t - pd.Timedelta(days=1)).sum(),
        prior.loc[prior.created_at.ge(t - pd.Timedelta(hours=1)), "amount"].sum(),
        prior.loc[prior.created_at.ge(t - pd.Timedelta(days=1)), "amount"].sum(),
        std,
        (current.amount - same_type.mean()) / std if std > 0 else np.nan,
        same_type.max(),
        ratio,
        deviation,
    ]


def audit_features(raw, features):
    groups = raw.groupby("account_id", sort=False)
    samples = pd.concat([rows.sample(100, random_state=42) for _, rows in raw.groupby("split")])
    for row_id, current in samples.iterrows():
        expected = reference_features(groups.get_group(current.account_id), current)
        np.testing.assert_allclose(features.loc[row_id, FEATURES], expected, atol=1e-9, rtol=1e-10)
    accounts = raw.account_id.drop_duplicates().sample(64, random_state=42)
    example = raw[raw.account_id.isin(accounts)]
    cutoff = raw.loc[raw.split.eq("validation"), "created_at"].median()
    mask = example.created_at.le(cutoff)
    prefix = example.loc[mask].copy()
    # Change statuses of transactions whose outcomes are unavailable throughout the prefix.
    pending = prefix.processed_at.ge(cutoff) | prefix.processed_at.isna()
    prefix.loc[pending, "status"] = "unavailable"
    np.testing.assert_allclose(compute_features(prefix), features.loc[prefix.index], equal_nan=True)
    if np.isinf(features.to_numpy()).any():
        raise ValueError("Infinite value in candidate features")
    return {"reference_rows": len(samples), "future_mutation_prefix_rows": len(prefix),
            "future_status_mutations": int(pending.sum()), "future_cutoff": str(cutoff),
            "infinite_values": 0}

def audit_legacy(raw, safe, prepared):
    from fds_model.features import DEPOSIT
    from fds_model.legacy import LEGACY, REJECTED, rebuild_legacy

    groups = raw.groupby("account_id", sort=False)
    samples = pd.concat([rows.sample(100, random_state=43) for _, rows in raw.groupby("split")])
    for row_id, current in samples.iterrows():
        t = current.created_at
        history = groups.get_group(current.account_id)
        prior = history[history.created_at.lt(t)]
        outcomes = prior[prior.processed_at.lt(t)]
        window = outcomes[outcomes.created_at.ge(t - pd.DateOffset(months=3)) & outcomes.status.eq(COMPLETED)]
        same = window[window.request_type.eq(current.request_type)]
        average = same.amount.mean()
        deposits = window[window.request_type.eq(DEPOSIT)].reset_index()
        last = deposits.sort_values(["created_at", "processed_at", "request_id"]).tail(1)
        last_amount = last.amount.iloc[0] if len(last) else np.nan
        is_transfer = current.request_type == TRANSFER
        done_transfers = outcomes[outcomes.status.eq(COMPLETED) & outcomes.request_type.eq(TRANSFER)]
        recipient_history = done_transfers[
            done_transfers.created_at.ge(t - pd.Timedelta(days=7)) &
            done_transfers.to_account_no.eq(current.to_account_no).fillna(False)
        ]
        valid_recipient = is_transfer and pd.notna(current.to_account_no)
        expected = [
            int(1 <= t.hour <= 5), average, len(same), len(window),
            window.created_at.dt.hour.eq(t.hour).sum(),
            prior.created_at.ge(t - pd.Timedelta(hours=1)).sum(),
            current.amount / average if average > 0 else np.nan,
            len(recipient_history) if valid_recipient else 0,
            recipient_history.amount.sum() if valid_recipient else 0,
            int(valid_recipient and recipient_history.empty),
            last_amount,
            (t - last.created_at.iloc[0]).value / 1e9 if is_transfer and len(last) else np.nan,
            current.amount / last_amount if is_transfer and last_amount > 0 else np.nan,
            (outcomes.created_at.ge(t - pd.Timedelta(hours=1)) & outcomes.status.eq(REJECTED)).sum(),
            done_transfers.loc[done_transfers.created_at.ge(t - pd.Timedelta(hours=12)), "to_account_no"].nunique()
            if is_transfer else 0,
        ]
        np.testing.assert_allclose(safe.loc[row_id, LEGACY], expected, atol=1e-9, rtol=1e-10)
    accounts = raw.account_id.drop_duplicates().sample(64, random_state=42)
    cutoff = raw.loc[raw.split.eq("validation"), "created_at"].median()
    prefix = raw.loc[raw.account_id.isin(accounts) & raw.created_at.le(cutoff)].copy()
    pending = prefix.processed_at.ge(cutoff) | prefix.processed_at.isna()
    prefix.loc[pending, "status"] = "unavailable"
    np.testing.assert_allclose(rebuild_legacy(prefix), safe.loc[prefix.index], equal_nan=True)
    if np.isinf(safe.to_numpy()).any():
        raise ValueError("Infinite value in rebuilt legacy features")
    aligned = safe.loc[prepared.index]
    different = {
        name: int((~np.isclose(prepared[name], aligned[name], equal_nan=True)).sum()) for name in LEGACY
    }
    old_count, new_count = prepared.recent_count_1h, aligned.recent_count_1h
    same_time = raw.duplicated(["account_id", "created_at"], keep=False)
    return {"legacy_reference_rows": len(samples), "legacy_future_mutation_prefix_rows": len(prefix),
            "legacy_rows_different_by_feature": different,
            "legacy_recent_1h_positive_without_prior": int((old_count.gt(0) & new_count.eq(0)).sum()),
            "same_account_same_created_rows": int(same_time.sum())}


def audit_pending_outcomes(raw):
    """Find real Validation requests with an earlier request still unresolved."""
    from fds_model.legacy import rebuild_legacy

    created = raw.reset_index().sort_values("created_at")
    prior = created[["account_id", "created_at", "processed_at"]].rename(
        columns={"created_at": "prior_at", "processed_at": "prior_processed_at"},
    )
    overlap = pd.merge_asof(created, prior, by="account_id", left_on="created_at",
                            right_on="prior_at", allow_exact_matches=False)
    overlap = overlap.loc[overlap.split.eq("validation") & overlap.prior_processed_at.ge(overlap.created_at)]
    samples = overlap.drop_duplicates("account_id")
    samples = samples.sample(min(64, len(samples)), random_state=42)
    groups = raw.groupby("account_id", sort=False)
    mutations = 0
    for target in samples.itertuples(index=False):
        account = groups.get_group(target.account_id)
        prefix = account.loc[account.created_at.le(target.created_at)].copy()
        pending = prefix.processed_at.ge(target.created_at) & prefix.created_at.lt(target.created_at)
        prefix.loc[pending, "status"] = "unavailable"
        mutations += int(pending.sum())
        for calculate in (compute_features, rebuild_legacy):
            expected = calculate(account).loc[target.request_id]
            actual = calculate(prefix).loc[target.request_id]
            np.testing.assert_allclose(expected, actual, atol=1e-9, rtol=1e-10)
    return {"validation_account_queries": len(samples), "unavailable_prior_states_changed": mutations,
            "feature_values_changed": 0}


def audit_label_exposure(expanded, raw, candidates):
    """Screen obvious single-column encodings and record outcome/label association."""
    records = []
    for name, rows in expanded.groupby("split"):
        for column in candidates:
            values = rows[column]
            normal = values[rows.target.eq(0)]
            fraud = values[rows.target.eq(1)]
            normal_present, fraud_present = normal.dropna(), fraud.dropna()
            categorical = isinstance(values.dtype, pd.CategoricalDtype)
            range_separation = bool(
                not categorical and len(normal_present) and len(fraud_present)
                and (normal_present.max() < fraud_present.min() or fraud_present.max() < normal_present.min())
            )
            low_cardinality_separation = bool(
                values.nunique(dropna=False) <= 32 and
                not (set(normal_present) & set(fraud_present) or (normal.isna().any() and fraud.isna().any()))
            )
            records.append({"split": name, "feature": column, "range_separation": range_separation,
                            "low_cardinality_separation": low_cardinality_separation,
                            "label_separated_by_missingness": bool(
                                (normal.isna().all() and not fraud.isna().any()) or
                                (fraud.isna().all() and not normal.isna().any())
                            )})
    status = raw.groupby(["split", "target", "status"]).size().rename("rows").reset_index()
    return pd.DataFrame(records), status
