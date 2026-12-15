"""Whole-account V5 cohort selection with exact class quotas when attainable."""
import numpy as np
import pandas as pd
from scipy.optimize import Bounds, LinearConstraint, milp


def account_selection(source, percentage, seed):
    train = source.loc[source.split.eq("train")]
    signatures = train.groupby("account_id").target.agg(rows="size", positives="sum")
    groups = signatures.groupby(["rows", "positives"], sort=True).size()
    signatures_list = list(groups.index)
    k = len(groups)
    proportion = percentage / 100
    # Group allocation approximates a stratified sample; high-cost slacks handle infeasible quotas.
    matrix = np.array(signatures_list).T
    equality = np.zeros((k + 2, 3 * k + 4))
    equality[:2, :k] = matrix
    equality[:2, -4:] = np.c_[np.eye(2), -np.eye(2)]
    equality[2:, :k] = np.eye(k)
    equality[2:, k:2*k] = np.eye(k)
    equality[2:, 2*k:3*k] = -np.eye(k)
    desired = np.r_[round(len(train) * proportion), round(train.target.sum() * proportion),
                    groups.to_numpy() * proportion]
    result = milp(np.r_[np.zeros(k), np.ones(2*k), np.full(4, 1000)],
                  integrality=np.r_[np.ones(k), np.zeros(2*k+4)],
                  bounds=Bounds(0, np.r_[groups.to_numpy(), np.full(2*k+4, np.inf)]),
                  constraints=LinearConstraint(equality, desired, desired),
                  options={"time_limit": 10})
    if result.x is None:
        raise ValueError("Account allocation solver returned no feasible allocation")
    rng = np.random.default_rng(seed)
    selected = set()
    for signature, count in zip(signatures_list, np.rint(result.x[:k]).astype(int)):
        population = signatures.loc[(signatures.rows == signature[0]) &
                                    (signatures.positives == signature[1])].index.to_numpy()
        selected.update(rng.choice(population, size=count, replace=False))
    return selected


def align_variant(raw, variant, prefix):
    """Restore canonical request/account IDs; retain shared legacy recipient identities."""
    mapping = variant.index.to_series().str.removeprefix(prefix + "-R")
    variant = variant.copy()
    variant.index = pd.Index(mapping.astype("string"), name=raw.index.name)
    variant = variant.reindex(raw.index)
    if variant.split.isna().any() or not variant.index.is_unique or len(mapping) != len(raw):
        raise ValueError("Variant has missing/duplicate canonical events")
    for name in ("split", "target"):
        np.testing.assert_array_equal(raw[name], variant[name])
    identity = pd.DataFrame({"canonical": raw.account_id, "variant": variant.account_id}).drop_duplicates()
    if not identity.canonical.is_unique or not identity.variant.is_unique:
        raise ValueError("Variant account mapping is not bijective")
    variant["account_id"] = raw.account_id
    variant["request_no"] = raw.request_no
    recipient = variant.to_account_no.astype("string")
    namespace = prefix + "-P"
    if not recipient.dropna().str.startswith(namespace).all():
        raise ValueError("Variant recipient escaped its expected namespace")
    retained = recipient.str.removeprefix(namespace)
    canonical = raw.to_account_no.astype("string")
    source_recipients = set(canonical.dropna())
    generated = recipient.str.startswith((prefix + "-PNEW", prefix + "-PALT"), na=False)
    if (generated & retained.isin(source_recipients) & retained.ne(canonical).fillna(True)).any():
        raise ValueError("Generated recipient collides with a legacy key")
    variant["to_account_no"] = retained.where(~generated | retained.eq(canonical).fillna(False), recipient)
    return variant


def mix(raw, variant, accounts):
    flags = raw.account_id.isin(accounts)
    combined = pd.concat([raw.loc[~flags], variant.loc[flags]]).loc[raw.index]
    if not combined.index.is_unique or (combined.processed_at.dropna() <
            combined.created_at.loc[combined.processed_at.notna()]).any():
        raise ValueError("Invalid IDs or processing timeline")
    # Account-local sequence order must remain the same, apart from tied timestamps.
    ordered = raw.sort_values(["account_id","created_at","request_id"],kind="stable")
    selected = combined.loc[ordered.index]
    gaps = selected.groupby("account_id").created_at.diff()
    if (gaps < pd.Timedelta(0)).any():
        raise ValueError("Variant changes account history order")
    if not combined.groupby("split").target.agg(["size","sum"]).equals(
            raw.groupby("split").target.agg(["size","sum"])):
        raise ValueError("Mixed cohort changed class or split quotas")
    return combined, flags
