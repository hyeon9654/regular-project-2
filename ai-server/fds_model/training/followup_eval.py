"""Shared Validation evaluator for frozen ML and future DL probabilities."""
import argparse
import hashlib
import json
from pathlib import Path

import numpy as np
import pandas as pd
from sklearn.metrics import average_precision_score, brier_score_loss, roc_auc_score, roc_curve

MATCH_TP = 409
FPR_CAP = 1437 / 44550


def operating_points(y, score, minimum_tp=MATCH_TP, fpr_cap=FPR_CAP):
    fpr, tpr, thresholds = roc_curve(y, score, drop_intermediate=False)
    tp = np.rint(tpr * y.sum()).astype(int)
    eligible = np.flatnonzero(tp >= minimum_tp)
    target = min(eligible, key=lambda i: (fpr[i], tp[i], -thresholds[i]))
    eligible = np.flatnonzero(fpr <= fpr_cap)
    cap = min(eligible, key=lambda i: (-tp[i], fpr[i], -thresholds[i]))
    return float(thresholds[target]), float(thresholds[cap])


def metrics(frame, threshold):
    score, actual = frame.probability, frame.target.eq(1)
    predicted = score.ge(threshold)
    tp, fp, fn, tn = map(int, [(actual & predicted).sum(), (~actual & predicted).sum(),
                               (actual & ~predicted).sum(), (~actual & ~predicted).sum()])
    ratio = lambda n, d: n / d if d else np.nan
    both = frame.target.nunique() == 2
    return dict(rows=len(frame), anomalies=tp+fn, tp=tp, tn=tn, fp=fp, fn=fn,
                recall=ratio(tp, tp+fn), precision=ratio(tp, tp+fp), fpr=ratio(fp, fp+tn),
                f1=ratio(2*tp, 2*tp+fp+fn),
                ap=average_precision_score(actual, score) if both else np.nan,
                roc_auc=roc_auc_score(actual, score) if both else np.nan,
                brier=brier_score_loss(actual, score),
                fn_amount=int(frame.loc[actual & ~predicted, "amount"].sum()),
                fp_amount=int(frame.loc[~actual & predicted, "amount"].sum()))


def validate_predictions(reference, predictions):
    if (set(predictions) != {"request_id", "probability"} or predictions.request_id.isna().any()
            or predictions.request_id.duplicated().any()
            or set(reference.request_id) != set(predictions.request_id)):
        raise ValueError("Predictions must contain each canonical Validation ID exactly once")
    frame = reference.merge(predictions, on="request_id", validate="one_to_one")
    if not np.isfinite(frame.probability).all() or not frame.probability.between(0, 1).all():
        raise ValueError("Expected finite probabilities in [0, 1]")
    return frame


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--reference", type=Path, required=True)
    parser.add_argument("--predictions", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--model-file", type=Path, required=True)
    parser.add_argument("--inference-ms", type=float, required=True)
    args = parser.parse_args()
    manifest = json.loads(args.reference.with_name("manifest_sha256.json").read_text(encoding="utf-8"))
    with args.reference.open("rb") as stream:
        fingerprint = hashlib.file_digest(stream, "sha256").hexdigest()
    if fingerprint != manifest.get("validation_manifest.csv"):
        raise ValueError("The canonical Validation manifest checksum does not match")
    reference = pd.read_csv(args.reference, dtype={"request_id": "string"})
    if (len(reference) != 45000 or reference.split.ne("validation").any() or
            not reference.target.isin([0, 1]).all() or reference.target.sum() != 450):
        raise ValueError("Expected the frozen 45,000-row Validation manifest")
    if not np.isfinite(args.inference_ms) or args.inference_ms <= 0:
        raise ValueError("Expected positive measured inference time")
    frame = validate_predictions(reference, pd.read_csv(args.predictions, dtype={"request_id": "string"}))
    rows = []
    for policy, threshold in zip(("match_409", "fixed_fpr"), operating_points(frame.target, frame.probability)):
        for kind, part in [("ALL", frame), *frame.groupby("request_type", observed=True)]:
            rows.append(dict(policy=policy, request_type=kind, threshold=threshold,
                             inference_ms=args.inference_ms, model_bytes=args.model_file.stat().st_size,
                             **metrics(part, threshold)))
    with args.output.open("x", encoding="utf-8", newline="") as out:
        pd.DataFrame(rows).to_csv(out, index=False)


if __name__ == "__main__":
    main()
