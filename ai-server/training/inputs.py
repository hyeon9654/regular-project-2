"""Restore the supplied V1 backup and validate the research inputs."""
import json
from pathlib import PurePosixPath
import zipfile

import joblib
import lightgbm as lgb
import numpy as np
import pandas as pd
from pandas.testing import assert_series_equal

IDENTIFIERS = ["request_id", "request_no", "account_id", "to_account_no"]
COUNTS = {"warmup": (59600, 0), "train": (210000, 21000), "validation": (45000, 450)}
EXPECTED_FEATURES = (
    "amount request_type night_flag avg_amount_3m count_3m completed_count_3m "
    "same_hour_count_3m recent_count_1h amount_ratio_3m same_recipient_count_7d "
    "same_recipient_amount_7d is_new_recipient last_deposit_amount deposit_to_transfer_time "
    "deposit_to_transfer_ratio rejected_count_1h unique_recipients_12h"
).split()


def require(condition, message):
    if not condition:
        raise ValueError(message)


def restore_backup(archive, destination):
    with zipfile.ZipFile(archive) as bundle:
        members = bundle.infolist()
        for member in members:
            path = PurePosixPath(member.filename)
            require(not path.is_absolute() and ".." not in path.parts and
                    "\\" not in member.filename and ":" not in member.filename,
                    "Unsafe backup path")
            target = destination.joinpath(*path.parts)
            require(target.resolve().is_relative_to(destination.resolve()), "Backup path escapes destination")
            if target.exists() and not member.is_dir():
                require(target.read_bytes() == bundle.read(member), f"Existing V1 file differs: {path}")
        for member in members:
            target = destination.joinpath(*PurePosixPath(member.filename).parts)
            if member.is_dir():
                target.mkdir(parents=True, exist_ok=True)
            elif not target.exists():
                target.parent.mkdir(parents=True, exist_ok=True)
                with target.open("xb") as output:
                    output.write(bundle.read(member))


def load_inputs(csv_path, backup):
    parquet = backup / "data/fds_prepared.parquet"
    prepared_ids = pd.read_parquet(parquet, columns=["request_id", "split"]).astype("string")
    raw_parts, id_parts = [], []
    for chunk in pd.read_csv(csv_path, dtype={column: "string" for column in IDENTIFIERS},
                             chunksize=60_000, keep_default_na=False):
        id_parts.append(chunk[["request_id", "split"]].copy())
        raw_parts.append(chunk.loc[chunk.split.ne("test")].copy())
    raw_ids = pd.concat(id_parts, ignore_index=True).astype("string")
    for identifiers in (raw_ids, prepared_ids):
        require(identifiers.request_id.notna().all() and identifiers.request_id.ne("").all() and
                identifiers.request_id.is_unique, "Missing or duplicate request_id")
        require(identifiers.split.value_counts().to_dict() ==
                {**{name: count for name, (count, _) in COUNTS.items()}, "test": 45000}, "Unexpected split sizes")
    assert_series_equal(raw_ids.set_index("request_id").split.sort_index(),
                        prepared_ids.set_index("request_id").split.sort_index())
    del raw_ids, prepared_ids
    raw = pd.concat(raw_parts, ignore_index=True)
    raw["to_account_no"] = raw.to_account_no.replace("", pd.NA)
    require(raw.account_id.ne("").all() and raw.request_no.ne("").all(), "Missing source identifiers")
    for column in ("created_at", "processed_at"):
        raw[column] = pd.to_datetime(raw[column].replace("", pd.NA), format="mixed").astype("datetime64[ns]")
    require(raw.created_at.notna().all(), "Missing creation time")
    raw["amount"] = pd.to_numeric(raw.amount)
    raw["target"] = pd.to_numeric(raw.target)
    require(pd.api.types.is_integer_dtype(raw.amount) and raw.amount.ge(0).all(), "Expected nonnegative integer amounts")
    require(raw.target.isin([0, 1]).all(), "Expected binary labels")
    for name, (count, positives) in COUNTS.items():
        rows = raw.loc[raw.split.eq(name)]
        require(len(rows) == count and rows.target.sum() == positives, f"Unexpected split labels: {name}")
    require(raw.loc[raw.split.eq("warmup"), "created_at"].max() < raw.loc[raw.split.eq("train"), "created_at"].min()
            and raw.loc[raw.split.eq("train"), "created_at"].max() <
            raw.loc[raw.split.eq("validation"), "created_at"].min(), "Overlapping split times")
    prepared = pd.read_parquet(parquet, filters=[("split", "in", ["train", "validation"])])
    for column in IDENTIFIERS:
        prepared[column] = prepared[column].astype("string")
    prepared = prepared.set_index("request_id")
    raw = raw.set_index("request_id")
    aligned = raw.loc[prepared.index]
    for column in ("split", "target", "amount", "created_at", "processed_at", "status", "request_type",
                   "request_no", "account_id", "to_account_no"):
        expected = prepared[column]
        actual = aligned[column]
        if column in ("request_type", "status", "to_account_no"):
            expected = expected.astype("string").replace("", pd.NA)
            actual = actual.astype("string")
        assert_series_equal(actual, expected, check_dtype=False)
    return raw, prepared


def verify_v1(backup, prepared, threads):
    config = json.loads((backup / "config/model_config.json").read_text(encoding="utf-8"))
    model = lgb.Booster(model_file=str(backup / "models/final_lightgbm_model.txt"))
    wrapper = joblib.load(backup / "models/lightgbm_optuna100.joblib")
    require(config["features"] == model.feature_name() == EXPECTED_FEATURES and
            model.num_trees() == 13, "Unexpected V1 model schema")
    require(prepared.request_type.cat.categories.tolist() == config["request_type_categories"],
            "Unexpected V1 category order")
    valid = prepared.loc[prepared.split.eq("validation"), config["features"]]
    saved = np.load(backup / "results/final_val_probability.npy", allow_pickle=False)
    require(saved.shape == (len(valid),), "Unexpected score array shape")
    threshold = config["detection_threshold"]
    probabilities = model.predict(valid, num_threads=threads)
    diagnostics = {}
    for name, predictions in (("booster", probabilities),
                              ("joblib", wrapper.predict_proba(valid, num_threads=threads)[:, 1])):
        error = float(np.max(np.abs(predictions - saved)))
        changed = int(np.count_nonzero((predictions >= threshold) != (saved >= threshold)))
        require(error <= 1e-10 and changed == 0, f"V1 {name}: max abs error={error}, changed={changed}")
        diagnostics[name] = {"max_absolute_error": error, "changed_classifications": changed}
    return config, model, probabilities, diagnostics
