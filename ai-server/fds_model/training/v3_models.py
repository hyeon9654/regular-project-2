"""Train-only tuning, reusable estimator checkpoints, and temporal post-processing."""
from datetime import datetime, timezone
import json
from time import perf_counter
from pathlib import Path

import catboost as cb
import joblib
import lightgbm as lgb
import numpy as np
import optuna
import pandas as pd
import xgboost as xgb
from sklearn.ensemble import IsolationForest
from sklearn.impute import SimpleImputer
from sklearn.isotonic import IsotonicRegression
from sklearn.linear_model import LogisticRegression
from sklearn.metrics import average_precision_score
from sklearn.pipeline import make_pipeline

from fds_model.features import TRANSFER, WITHDRAWAL
from fds_model.training.evaluation import min_fpr_threshold, at_threshold


def now():
    return datetime.now(timezone.utc).isoformat()


def rule_score(frame, weights):
    t = frame.request_type.eq(TRANSFER)
    a = frame.amount
    rules = [
        (t | frame.request_type.eq(WITHDRAWAL)) & a.ge(10000000),
        frame.count_3m.ge(5) & a.ge(1000000) & a.ge(5 * frame.avg_amount_3m),
        frame.night_flag.eq(1) & frame.completed_count_3m.ge(5) & frame.same_hour_count_3m.eq(0),
        frame.recent_count_1h.ge(5),
        t & frame.same_recipient_count_7d.ge(8) & frame.same_recipient_amount_7d.ge(5000000),
        t & frame.is_new_recipient.eq(1) & a.ge(3000000),
        t & frame.deposit_to_transfer_time.le(900) & a.ge(frame.last_deposit_amount * .8),
        frame.rejected_count_1h.ge(3),
        t & frame.unique_recipients_12h.ge(5),
    ]
    return np.column_stack(rules).astype(float) @ np.asarray(list(weights.values()))


def estimator(family, p, seed, threads):
    if family == "lightgbm":
        return lgb.LGBMClassifier(**p, random_state=seed, n_jobs=threads, verbosity=-1)
    if family == "xgboost":
        return xgb.XGBClassifier(**p, random_state=seed, n_jobs=threads, tree_method="hist",
                                 eval_metric="aucpr", verbosity=0)
    return cb.CatBoostClassifier(**p, random_seed=seed, thread_count=threads, verbose=False,
                                 allow_writing_files=False, eval_metric="PRAUC")


def train_model(family, params, x, y, seed, threads, evaluation=None, weight=None, trial=None):
    model = estimator(family, params, seed, threads)
    options = {}
    if weight is not None:
        options["sample_weight"] = weight
    if evaluation is not None:
        vx, vy = evaluation
        if family == "lightgbm":
            def evaluate(labels, predictions):
                return "ap", average_precision_score(labels, predictions), True

            def prune(env):
                trial.report(env.evaluation_result_list[-1][2], env.iteration)
                if trial.should_prune():
                    raise optuna.TrialPruned()

            callbacks = [lgb.early_stopping(12, first_metric_only=True, verbose=False)]
            if trial is not None:
                prune.order = 20
                callbacks.append(prune)
            options.update(eval_set=[evaluation], eval_metric=evaluate, callbacks=callbacks)
            model.set_params(metric="None")
        elif family == "xgboost":
            model.set_params(early_stopping_rounds=12)
            options.update(eval_set=[evaluation], verbose=False)
        else:
            options.update(eval_set=(vx, vy), early_stopping_rounds=12)
    if family == "catboost":
        options["cat_features"] = []
    model.fit(x, y, **options)
    return model


def tune(family, train, hold, cols, trials, root, threads):
    def objective(trial):
        tree_key = "iterations" if family == "catboost" else "n_estimators"
        params = {
            tree_key: trial.suggest_int(tree_key, 30, 110),
            "learning_rate": trial.suggest_float("learning_rate", .04, .18, log=True),
            "depth" if family == "catboost" else "max_depth": trial.suggest_int("depth", 4, 7),
            "subsample": trial.suggest_float("subsample", .75, 1.),
            "scale_pos_weight": trial.suggest_float("scale_pos_weight", 1., 4., log=True),
        }
        if family == "lightgbm":
            params.update(num_leaves=trial.suggest_int("num_leaves", 15, 48),
                          min_child_samples=trial.suggest_int("min_child_samples", 35, 110),
                          colsample_bytree=trial.suggest_float("colsample_bytree", .75, 1.),
                          reg_alpha=trial.suggest_float("reg_alpha", .0001, .15, log=True),
                          reg_lambda=trial.suggest_float("reg_lambda", .0001, 1., log=True),
                          subsample_freq=1)
        elif family == "xgboost":
            params.update(colsample_bytree=trial.suggest_float("colsample_bytree", .75, 1.),
                          min_child_weight=trial.suggest_float("min_child_weight", 1., 10.),
                          reg_lambda=trial.suggest_float("reg_lambda", .1, 4., log=True))
        else:
            params.update(bootstrap_type="Bernoulli", l2_leaf_reg=trial.suggest_float("l2_leaf_reg", 1., 10.))
        fit = train_model(family, params, train[cols], train.target, 42, threads,
                          (hold[cols], hold.target), trial=trial)
        if family == "lightgbm":
            params[tree_key] = fit.best_iteration_
        elif family == "xgboost":
            params[tree_key] = fit.best_iteration + 1
        else:
            params[tree_key] = fit.tree_count_
        trial.set_user_attr("fit_parameters", params)
        return average_precision_score(hold.target, fit.predict_proba(hold[cols])[:, 1])

    study = optuna.create_study(study_name=family, direction="maximize", load_if_exists=True,
                                storage="sqlite:///" + (root / "optuna.db").as_posix(),
                                sampler=optuna.samplers.TPESampler(seed=42),
                                pruner=optuna.pruners.MedianPruner(n_startup_trials=2, n_warmup_steps=12))
    study.optimize(objective, n_trials=max(0, trials - len(study.trials)), timeout=240, gc_after_trial=True)
    result = study.trials_dataframe()
    result.insert(0, "family", family)
    return study.best_trial.user_attrs["fit_parameters"], result


def score_time(predict, frame):
    predict(frame)
    times = []
    for _ in range(24):
        start = perf_counter()
        predict(frame)
        times.append((perf_counter() - start) * 1000)
    return np.percentile(times, [50, 95, 99]).tolist()


class Runs:
    def __init__(self, root, train, valid, labels, threads):
        self.root, self.train, self.valid, self.y, self.threads = root, train, valid, labels, threads
        self.scores, self.notes, self.predictions, self.features, self.fits = {}, {}, {}, {}, {}

    def add(self, name, predict, frame, notes, cols=None):
        self.scores[name] = np.asarray(predict(frame))
        self.predictions[name] = (predict, frame)
        self.notes[name] = notes
        self.features[name] = cols or []
        m = at_threshold(self.y, self.scores[name], min_fpr_threshold(self.y, self.scores[name], 409, True))
        print(f"{name}: AP {average_precision_score(self.y, self.scores[name]):.5f}, "
              f"TP {m['tp']}, FP {m['fp']}", flush=True)

    def fit(self, name, family, params, cols, seed=42, rows=None, weight=None):
        if rows is None:
            rows = self.train
        path = self.root / "models" / f"{name}.joblib"
        metadata = self.root / "experiments" / f"{name}.json"
        specification = {"parameters": params, "features": cols, "seed": seed, "family": family,
                         "training_rows": len(rows)}
        if path.exists() and metadata.exists():
            note = json.loads(metadata.read_text(encoding="utf-8"))
            if any(note[k] != value for k, value in specification.items()):
                raise ValueError(f"Checkpoint parameters differ for {name}")
            model = joblib.load(path)
        else:
            start, tick = now(), perf_counter()
            model = train_model(family, params, rows[cols], rows.target, seed, self.threads, weight=weight)
            elapsed = perf_counter() - tick
            note = {**specification, "started_utc": start, "ended_utc": now(), "training_seconds": elapsed}
            partial = path.with_suffix(".tmp")
            joblib.dump(model, partial, compress=3)
            partial.replace(path)
            metadata.write_text(json.dumps(note), encoding="utf-8")
        self.fits[name] = model
        self.add(name, lambda x: model.predict_proba(x[cols])[:, 1], self.valid,
                 {**note, "model_bytes": path.stat().st_size}, cols)


def temporal_postprocess(runs, specifications, core, stack, cal, rule):
    root, valid = runs.root, runs.valid
    fitted = [(family, cols, train_model(family, params, core[cols], core.target, 42, runs.threads))
              for family, params, cols in specifications]
    anomaly_cols = ["amount_robust_zscore", "time_rarity", "activity_ratio_24h_7d",
                    "account_amount_percentile", "history_count", "recipient_familiarity"]
    isolation = make_pipeline(SimpleImputer(strategy="median", add_indicator=True),
                              IsolationForest(n_estimators=64, max_samples=512, random_state=42, n_jobs=runs.threads))
    isolation.fit(core[anomaly_cols])

    def robust(x):
        return x.amount_robust_zscore.abs().fillna(0).to_numpy()

    def forest(x):
        return -isolation.score_samples(x[anomaly_cols])

    def meta(x):
        return np.column_stack([model.predict_proba(x[cols])[:, 1] for _, cols, model in fitted] +
                               [rule(x), forest(x)])

    input_scores = meta(stack)
    combinations = {"EXP-11_rule_lgb": [0, 3], "EXP-10_lgb_anomaly": [0, 4], "EXP-12_stacking": [0, 1, 2]}
    combiners = {name: LogisticRegression().fit(input_scores[:, indices], stack.target)
                 for name, indices in combinations.items()}

    def raw(x):
        _, cols, model = fitted[0]
        return model.predict_proba(x[cols])[:, 1]

    cal_scores = raw(cal)
    platt = LogisticRegression().fit(cal_scores[:, None], cal.target)
    isotonic = IsotonicRegression(out_of_bounds="clip").fit(cal_scores, cal.target)
    bundle = root / "models/temporal_bundle.joblib"
    joblib.dump({"base_models": fitted, "isolation": isolation, "anomaly_features": anomaly_cols,
                 "combiners": combiners, "combination_columns": combinations,
                 "platt": platt, "isotonic": isotonic}, bundle, compress=3)
    runs.add("EXP-10_robust_zscore", robust, valid, {"family": "statistical"})
    runs.add("EXP-10_isolation_forest", forest, valid, {"family": "unsupervised"})
    runs.add("EXP-11_rules", rule, valid, {"family": "offline_rules"})
    for name, indices in combinations.items():
        used = [(index, fitted[index]) for index in indices if index < len(fitted)]

        def predict(x, name=name, indices=indices, used=used):
            values = {index: model.predict_proba(x[cols])[:, 1] for index, (_, cols, model) in used}
            if 3 in indices:
                values[3] = rule(x)
            if 4 in indices:
                values[4] = forest(x)
            return combiners[name].predict_proba(np.column_stack([values[index] for index in indices]))[:, 1]

        runs.add(name, predict, valid, {"family": "temporal_combination", "bundle_bytes": bundle.stat().st_size})
    runs.add("EXP-12_equal_mean", lambda x: meta(x)[:, :3].mean(axis=1), valid, {"family": "ensemble"})
    runs.add("EXP-13_raw", raw, valid, {"family": "temporal_uncalibrated"})
    runs.add("EXP-13_platt", lambda x: platt.predict_proba(raw(x)[:, None])[:, 1], valid, {"family": "platt"})
    runs.add("EXP-13_isotonic", lambda x: isotonic.predict(raw(x)), valid, {"family": "isotonic"})
    return {"stack_rows": len(stack), "calibration_rows": len(cal), "base_fit_rows": len(core)}
