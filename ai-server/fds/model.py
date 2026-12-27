"""Load and run the saved FDS LightGBM model."""
import json
from dataclasses import dataclass, field
from functools import lru_cache
from pathlib import Path, PureWindowsPath
from threading import Lock

import lightgbm as lgb
import pandas as pd

MODEL_DIR = Path(__file__).resolve().parents[1] / "models" / "FINK_FDS_V2"


@dataclass
class FdsModel:
    booster: lgb.Booster
    features: list[str]
    categories: list[str]
    threshold: float
    threads: int
    lock: Lock = field(default_factory=Lock)

    def score(self, row: pd.DataFrame) -> float:
        ordered = row[self.features].copy()
        ordered["request_type"] = pd.Categorical(ordered["request_type"], categories=self.categories)
        with self.lock:
            return float(self.booster.predict(ordered, num_threads=self.threads, validate_features=True)[0])


@lru_cache(maxsize=1)
def load_model() -> FdsModel:
    config = json.loads((MODEL_DIR / "config" / "model_config.json").read_text(encoding="utf-8"))
    name = config["recommended_model"]
    info = config["models"][name]
    # The exported config uses Windows path separators.
    model_file = MODEL_DIR.joinpath(*PureWindowsPath(info["path"]).parts)
    # Read with Python so Windows paths containing Korean characters also work.
    booster = lgb.Booster(model_str=model_file.read_text(encoding="utf-8"))
    if booster.feature_name() != info["features"]:
        raise ValueError("FDS feature order does not match the saved model")
    if booster.pandas_categorical != [config["request_type_categories"]]:
        raise ValueError("FDS request types do not match the saved model")
    return FdsModel(booster, info["features"], config["request_type_categories"],
                    info["detection_threshold_90pct"], config["threads"])
