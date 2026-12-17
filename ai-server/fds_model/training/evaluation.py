"""Validation operating points, diagnostics, and figures."""
from time import perf_counter

import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
import numpy as np
import pandas as pd
from sklearn.metrics import (
    ConfusionMatrixDisplay, average_precision_score, confusion_matrix,
    precision_recall_curve, roc_auc_score, roc_curve,
)


def at_threshold(y, score, threshold):
    tn, fp, fn, tp = map(int, confusion_matrix(y, score >= threshold, labels=[0, 1]).ravel())
    return dict(threshold=float(threshold), tp=tp, fp=fp, fn=fn, tn=tn,
                recall=tp / (tp + fn) if tp + fn else np.nan,
                precision=tp / (tp + fp) if tp + fp else 0.0,
                f1=2 * tp / (2 * tp + fp + fn) if 2 * tp + fp + fn else 0.0,
                fpr=fp / (fp + tn) if fp + tn else np.nan)


def min_fpr_threshold(y, score, minimum_tp, match_tp=False):
    # Group tied scores before computing TP/FP and use the inclusive decision rule.
    fpr, tpr, thresholds = roc_curve(y, score, drop_intermediate=False)
    tp = np.rint(tpr * np.sum(y)).astype(int)
    eligible = np.flatnonzero(tp >= minimum_tp)
    best = min(eligible, key=lambda i: (fpr[i], tp[i] if match_tp else -tp[i], -thresholds[i]))
    return float(thresholds[best])


def ranking(y, scores):
    if len(np.unique(y)) < 2:
        return {"ap": np.nan, "roc_auc": np.nan}
    return {"ap": average_precision_score(y, scores), "roc_auc": roc_auc_score(y, scores)}


def measure(model, inputs, threads):
    results = {}
    for label, rows, repeats in (("batch", inputs, 5), ("single", inputs.iloc[:1], 31)):
        model.predict(rows, num_threads=threads)
        elapsed = []
        for _ in range(repeats):
            start = perf_counter()
            model.predict(rows, num_threads=threads)
            elapsed.append(perf_counter() - start)
        results[f"{label}_median_ms"] = float(np.median(elapsed) * 1000)
    results["batch_rows_per_second"] = len(inputs) / (results["batch_median_ms"] / 1000)
    return results


def figures(folder, y, scores, comparison, importance, recommendation, challenger):
    for kind in ("pr", "roc"):
        fig, ax = plt.subplots(figsize=(9, 6))
        for name, prob in scores.items():
            metrics = comparison.loc[name]
            if kind == "pr":
                precision, recall, _ = precision_recall_curve(y, prob)
                ax.plot(recall, precision, label=f"{name} (AP {metrics.ap:.3f})")
            else:
                fpr, tpr, _ = roc_curve(y, prob)
                ax.plot(fpr, tpr, label=f"{name} (AUC {metrics.roc_auc:.3f})")
        if kind == "pr":
            ax.axhline(np.mean(y), linestyle=":", color="gray")
            ax.set(xlabel="Recall", ylabel="Precision", title="Validation precision-recall")
        else:
            ax.plot([0, 1], [0, 1], ":", color="gray")
            ax.set(xlabel="False positive rate", ylabel="True positive rate", title="Validation ROC")
        ax.legend(fontsize=8)
        fig.savefig(folder / f"{kind}_curve.png", dpi=140, bbox_inches="tight")
        plt.close(fig)

    names = list(dict.fromkeys(["V1", challenger, recommendation]))
    fig, axes = plt.subplots(1, len(names), figsize=(4 * len(names), 4), squeeze=False)
    for name, ax in zip(names, axes[0]):
        metrics = comparison.loc[name]
        matrix = [[metrics.tn, metrics.fp], [metrics.fn, metrics.tp]]
        ConfusionMatrixDisplay(np.asarray(matrix, dtype=int)).plot(ax=ax, colorbar=False)
        ax.set_title(f"{name} at recall >= 90%")
    fig.savefig(folder / "confusion_matrix.png", dpi=140, bbox_inches="tight")
    plt.close(fig)

    names = list(dict.fromkeys(["V1", challenger]))
    fig, axes = plt.subplots(1, len(names), figsize=(6 * len(names), 8), squeeze=False)
    for name, ax in zip(names, axes[0]):
        frame = importance.loc[importance.model.eq(name)].sort_values("gain")
        ax.barh(frame.feature, frame.gain)
        ax.set(title=name, xlabel="LightGBM gain")
    fig.tight_layout()
    fig.savefig(folder / "feature_importance.png", dpi=140, bbox_inches="tight")
    plt.close(fig)

