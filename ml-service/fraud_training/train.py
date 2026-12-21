"""Run the offline candidate comparison and publish an immutable run directory."""

from collections import Counter
from importlib.metadata import version
import json
from pathlib import Path
import platform
import resource
import shutil
from tempfile import TemporaryDirectory
from time import perf_counter

import joblib
import numpy as np
from sklearn.ensemble import GradientBoostingClassifier, IsolationForest, RandomForestClassifier
from sklearn.linear_model import LogisticRegression
from sklearn.metrics import (
    average_precision_score, confusion_matrix, precision_recall_curve, roc_auc_score,
)
from sklearn.pipeline import Pipeline
from sklearn.preprocessing import StandardScaler
from sklearn.utils.class_weight import compute_sample_weight
from threadpoolctl import threadpool_limits

from fraud_training.dataset import FEATURES, GENERATOR_VERSION, SEED, SPLITS, features, generate, write_csv
from fraud_training.inference import CONTRACT_VERSION, Scorer, dependency_versions, fraud_scores, sha256

RECIPE_VERSION = "1.0.0"


def candidates(seed: int):
    return {
        "logistic_regression": LogisticRegression(random_state=seed, max_iter=500),
        "random_forest": RandomForestClassifier(
            random_state=seed, n_estimators=100, max_depth=12, min_samples_leaf=8, n_jobs=1
        ),
        "gradient_boosting": GradientBoostingClassifier(
            random_state=seed, n_estimators=100, max_depth=3, min_samples_leaf=12
        ),
        "isolation_forest": IsolationForest(random_state=seed, n_estimators=100, n_jobs=1),
    }


def check_partitions(partitions):
    seen = set()
    previous_end = None
    for split in SPLITS:
        rows = partitions[split]
        if not rows or {row.fraud for row in rows} != {0, 1}:
            raise ValueError(f"{split} must contain both classes")
        if any(left.timestamp > right.timestamp for left, right in zip(rows, rows[1:])):
            raise ValueError(f"{split} must be sorted chronologically")
        accounts = {row.account_id for row in rows}
        if seen & accounts or (previous_end is not None and rows[0].timestamp <= previous_end):
            raise ValueError("Partitions must have disjoint accounts and increasing time ranges")
        seen.update(accounts)
        previous_end = rows[-1].timestamp


def threshold_for(labels, scores):
    precision, recall, thresholds = precision_recall_curve(labels, scores)
    p, r = precision[:-1], recall[:-1]
    f1 = np.divide(2 * p * r, p + r, out=np.zeros_like(p), where=(p + r) > 0)
    # Prefer the highest threshold when validation F1 ties.
    return float(thresholds[np.flatnonzero(f1 == f1.max())[-1]])


def latency(scorer, examples):
    scorer.score(examples[0])
    elapsed_ms = []
    for example in examples[:200]:
        start = perf_counter()
        scorer.score(example)
        elapsed_ms.append((perf_counter() - start) * 1000)
    return {
        "samples": len(elapsed_ms),
        **{f"p{p}_ms": float(np.percentile(elapsed_ms, p)) for p in (50, 95, 99)},
    }


def metrics(labels, scores, threshold, rows):
    prediction = scores >= threshold
    tn, fp, fn, tp = (int(cell) for cell in confusion_matrix(labels, prediction, labels=[0, 1]).ravel())
    slices = {}
    for row, flag in zip(rows, prediction, strict=True):
        if row.fraud:
            counts = slices.setdefault(row.scenario, {"fraud": 0, "detected": 0})
            counts["fraud"] += 1
            counts["detected"] += int(flag)
    return {
        "precision": tp / (tp + fp) if tp + fp else 0,
        "recall": tp / (tp + fn),
        "f1": 2 * tp / (2 * tp + fp + fn),
        "pr_auc_average_precision": float(average_precision_score(labels, scores)),
        "roc_auc": float(roc_auc_score(labels, scores)),
        "confusion_matrix": [[tn, fp], [fn, tp]],
        "false_positive_rate": fp / (tn + fp),
        "false_negative_rate": fn / (fn + tp),
        "fraud_by_scenario": slices,
    }


def write_json(path, value):
    path.write_text(json.dumps(value, indent=2, sort_keys=True, allow_nan=False) + "\n", encoding="utf-8")


def run(output: Path, accounts=500, seed=SEED):
    started = perf_counter()
    partitions = generate(accounts, seed)
    check_partitions(partitions)
    output.mkdir(parents=True, exist_ok=True)
    model_version = f"fraud-{RECIPE_VERSION}-s{seed}-n{accounts * 100}"
    destination = output / model_version
    if destination.exists():
        raise FileExistsError(destination)
    with TemporaryDirectory(prefix=".training-", dir=output) as staging, threadpool_limits(limits=1):
        staged = Path(staging)
        dataset = {}
        matrices = {}
        labels = {}
        examples = {}
        for split, rows in partitions.items():
            csv_path = staged / f"{split}.csv"
            write_csv(csv_path, rows)
            dataset[split] = {
                "rows": len(rows),
                "accounts": len({row.account_id for row in rows}),
                "start_utc": rows[0].timestamp.isoformat(),
                "end_utc": rows[-1].timestamp.isoformat(),
                "scenarios": dict(Counter(row.scenario for row in rows)),
                "sha256": sha256(csv_path),
                "bytes": csv_path.stat().st_size,
            }
            examples[split] = features(rows)
            matrices[split] = np.asarray([list(row.values()) for row in examples[split]], dtype=float)
            labels[split] = np.asarray([row.fraud for row in rows])
        data_seconds = perf_counter() - started
        report = {}
        models = {}
        train_labels = labels["train"]
        train_matrix = matrices["train"]
        weights = compute_sample_weight("balanced", train_labels)
        for name, estimator in candidates(seed).items():
            model = Pipeline([("scale", StandardScaler()), (name, estimator)])
            fit_start = perf_counter()
            if name == "isolation_forest":
                model.fit(train_matrix[train_labels == 0])
            else:
                model.fit(train_matrix, train_labels, **{f"{name}__sample_weight": weights})
            fit_seconds = perf_counter() - fit_start
            validation_scores = fraud_scores(model, matrices["validation"])
            threshold = threshold_for(labels["validation"], validation_scores)
            report[name] = {
                "fit_seconds": fit_seconds,
                "threshold": threshold,
                "validation": metrics(labels["validation"], validation_scores, threshold, partitions["validation"]),
            }
            models[name] = model
        selected = max(models, key=lambda name: (
            report[name]["validation"]["f1"], report[name]["validation"]["pr_auc_average_precision"]
        ))
        for name, model in models.items():
            threshold = report[name]["threshold"]
            report[name]["test"] = metrics(
                labels["test"], fraud_scores(model, matrices["test"]), threshold, partitions["test"]
            )
            report[name]["latency"] = latency(Scorer(model, model_version, threshold), examples["test"])

        model_path = staged / "pipeline.joblib"
        joblib.dump(models[selected], model_path, compress=3)
        manifest = {
            "model_version": model_version,
            "contract_version": CONTRACT_VERSION,
            "features": FEATURES,
            "selected_model": selected,
            "threshold": report[selected]["threshold"],
            "pipeline_sha256": sha256(model_path),
            "dependencies": dependency_versions(),
            "generator_version": GENERATOR_VERSION,
            "seed": seed,
            "currency": "INR",
            "provenance": "FinGuard AI seeded synthetic generator. No external or customer records.",
            "dataset": dataset,
        }
        write_json(staged / "manifest.json", manifest)
        reloaded = Scorer.load_trusted(staged)
        reference = fraud_scores(models[selected], matrices["test"][:1])[0]
        if reloaded.score(examples["test"][0])["score"] != reference:
            raise RuntimeError("Serialized pipeline changed the reference score")
        write_json(staged / "evaluation.json", {
            "models": report,
            "selected_model": selected,
            "system": {
                "platform": platform.platform(), "python": platform.python_version(),
                "sklearn": version("scikit-learn"), "native_threads": 1, "estimator_workers": 1,
            },
            "usage": {
                "dataset_and_features_seconds": data_seconds,
                "elapsed_seconds": perf_counter() - started,
                "peak_rss_kib_linux": resource.getrusage(resource.RUSAGE_SELF).ru_maxrss,
                "pipeline_bytes": model_path.stat().st_size,
                "dataset_bytes": sum(item["bytes"] for item in dataset.values()),
                "free_disk_bytes": shutil.disk_usage(output).free,
            },
        })
        staged.rename(destination)
    return destination
