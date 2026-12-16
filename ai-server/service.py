import json
import logging
import math
import os
from pathlib import Path
import re
from threading import Lock
from time import perf_counter

import pandas as pd

from fds.features import DEPOSIT, FEATURES, TRANSFER, WITHDRAWAL, compute_features
from fds.legacy import LEGACY, rebuild_legacy


LOG = logging.getLogger(__name__)
COLUMNS = ("request_id", "account_id", "created_at", "processed_at", "amount",
           "request_type", "to_account_no", "status")
HISTORY_SQL = """
WITH current_request AS (
    SELECT request_id, account_id, created_at, processed_at, amount, request_type, to_account_no, status
    FROM public.transfer WHERE request_no = %s AND amount = %s AND status = '처리중'
)
SELECT c.*, 0 AS sort_order FROM current_request c
UNION ALL
SELECT history.*, 1 AS sort_order FROM (
    SELECT h.request_id, h.account_id, h.created_at, h.processed_at, h.amount,
           h.request_type, h.to_account_no, h.status
    FROM current_request c JOIN public.transfer h USING (account_id)
    WHERE h.created_at >= c.created_at - INTERVAL '3 months' AND h.created_at < c.created_at
    UNION ALL
    (SELECT h.request_id, h.account_id, h.created_at, h.processed_at, h.amount,
            h.request_type, h.to_account_no, h.status
     FROM current_request c JOIN public.transfer h USING (account_id)
     WHERE h.created_at < c.created_at - INTERVAL '3 months'
     ORDER BY h.created_at DESC LIMIT 1)
) history
ORDER BY sort_order
"""


class FdsUnavailable(RuntimeError):
    pass


class TransferPredictor:
    def __init__(self, manifest_path):
        import lightgbm as lgb

        manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
        self.name = manifest["model_name"]
        self.version = manifest["model_version"]
        if self.name != "lightgbm" or not re.fullmatch(r"[A-Za-z0-9._-]{1,80}", self.version):
            raise ValueError("Unsupported FDS model")
        config_path = manifest_path.parent / manifest["research_config"]
        config = json.loads(config_path.read_text(encoding="utf-8"))
        spec = config["models"][manifest["candidate"]]
        self.threshold = float(spec[manifest["threshold_key"]])
        self.features = spec["features"]
        self.categories = config["request_type_categories"]
        model_path = config_path.parent.parent / spec["path"].replace("\\", "/")
        self.model = lgb.Booster(model_str=model_path.read_text(encoding="utf-8"))
        self.predict_lock = Lock()
        if (not 0 < self.threshold < 1 or self.model.num_trees() != spec["trees"]
                or self.model.feature_name() != self.features
                or not set(self.features).issubset({"amount", "request_type", *LEGACY, *FEATURES})
                or self.model.pandas_categorical != [self.categories]
                or set(self.categories) != {DEPOSIT, WITHDRAWAL, TRANSFER}):
            raise ValueError("FDS model and research config disagree")

    def score(self, prepared):
        with self.predict_lock:
            return self.model.predict(prepared[self.features], validate_features=True, num_threads=1)

    def score_history(self, rows):
        if not rows:
            raise FdsUnavailable("Pending transaction not found")
        history = pd.DataFrame(rows, columns=COLUMNS).set_index("request_id", verify_integrity=True)
        for column in ("created_at", "processed_at"):
            history[column] = history[column].astype("datetime64[ns]")
        history["amount"] = history.amount.map(int)
        if not history.request_type.isin(self.categories).all():
            raise FdsUnavailable("Unknown transaction type")
        prepared = history[["amount", "request_type"]].copy()
        prepared["request_type"] = pd.Categorical(prepared.request_type, categories=self.categories)
        prepared = prepared.join(rebuild_legacy(history)).join(compute_features(history))
        return float(self.score(prepared.iloc[:1])[0])


class FdsService:
    def __init__(self, predictor=None, connection_info=None, state="disabled"):
        self.predictor = predictor
        self.connection_info = connection_info
        self.state = state

    @classmethod
    def from_environment(cls):
        if os.getenv("FDS_ENABLED", "false").lower() != "true":
            return cls()
        try:
            from psycopg.conninfo import conninfo_to_dict

            predictor = TransferPredictor(Path(os.environ["FDS_MODEL_MANIFEST"]))
            connection_info = conninfo_to_dict(os.environ["FDS_DB_DSN"])
            if (connection_info.get("sslmode") != "verify-full"
                    and connection_info.get("host") not in {"127.0.0.1", "::1"}):
                raise ValueError("FDS DB requires verified TLS or a loopback connection")
            if connection_info.get("hostaddr") not in {None, connection_info.get("host")}:
                raise ValueError("FDS DB host address override is unsupported")
            return cls(predictor, connection_info, "ready")
        except Exception as error:
            LOG.error("FDS startup validation failed (%s)", type(error).__name__)
            return cls(state="unavailable")

    def predict(self, request_no, amount):
        if self.predictor is None:
            raise FdsUnavailable("FDS model is unavailable")
        from psycopg import connect

        started = perf_counter()
        try:
            with connect(**{**self.connection_info, "connect_timeout": 3}) as connection:
                connection.read_only = True
                connection.execute("SET LOCAL statement_timeout = '3s'")
                rows = [row[:-1] for row in connection.execute(HISTORY_SQL, (request_no, amount))]
            score = self.predictor.score_history(rows)
            if not math.isfinite(score) or not 0 <= score <= 1:
                raise ValueError("Invalid model score")
        except Exception as error:
            LOG.warning("FDS prediction failed (%s)", type(error).__name__)
            raise FdsUnavailable("FDS prediction failed") from error
        return {
            "requestNo": request_no,
            "status": "evaluated",
            "isAnomaly": score >= self.predictor.threshold,
            "riskScore": score,
            "threshold": self.predictor.threshold,
            "modelName": self.predictor.name,
            "modelVersion": self.predictor.version,
            "inferenceTimeMs": (perf_counter() - started) * 1000,
        }
