"""Build the live scoring bundle from the reproducible Phase 8 synthetic recipe."""

import math
from pathlib import Path
import sys
from tempfile import TemporaryDirectory

import joblib
import numpy as np
from sklearn.pipeline import Pipeline
from sklearn.preprocessing import StandardScaler
from threadpoolctl import threadpool_limits

from fraud_training.dataset import FEATURES, SEED, SPLITS, features, generate
from fraud_training.inference import Scorer, fraud_scores
from fraud_training.train import candidates, metrics, run, threshold_for

LIVE_FEATURES = ("amount_inr", "amount_vs_prior_mean", "history_count")
MODEL_VERSION = "fraud-1.0.0-s271828-n50000-live-v1"
INDEXES = [FEATURES.index(name) for name in LIVE_FEATURES]


def masked(matrix):
    result = np.full((len(matrix), len(FEATURES)), np.nan)
    result[:, INDEXES] = matrix
    return result


def build(destination: Path):
    with TemporaryDirectory() as staging, threadpool_limits(limits=1):
        baseline = Scorer.load_trusted(run(Path(staging)))
        if baseline.pipeline.steps[-1][0] != "random_forest":
            raise ValueError("Expected the Phase 8 random forest")
        rows = generate()
        partitions = {}
        for split in SPLITS:
            eligible = [(row, values) for row, values in zip(rows[split], features(rows[split]), strict=True)
                        if values["history_count"] >= 3]
            records, values = zip(*eligible, strict=True)
            partitions[split] = (records, np.array([[value[name] for name in LIVE_FEATURES] for value in values]),
                                 np.array([row.fraud for row in records]))
        _, train_matrix, train_labels = partitions["train"]
        isolation = Pipeline([("scale", StandardScaler()), ("isolation_forest", candidates(SEED)["isolation_forest"])])
        isolation.fit(train_matrix[train_labels == 0])
        _, validation, labels = partitions["validation"]
        supervised_threshold = threshold_for(labels, fraud_scores(baseline.pipeline, masked(validation)))
        isolation_threshold = threshold_for(labels, fraud_scores(isolation, validation))
        test_rows, test_matrix, test_labels = partitions["test"]
        print("Masked Phase 8 random forest", metrics(test_labels, fraud_scores(baseline.pipeline, masked(test_matrix)),
                                                      supervised_threshold, test_rows))
        print("Live Isolation Forest", metrics(test_labels, fraud_scores(isolation, test_matrix),
                                               isolation_threshold, test_rows))
        # Evenly spaced eligible training observations provide a fixed synthetic reference.
        background = train_matrix[np.linspace(0, len(train_matrix) - 1, 32, dtype=int)]
        joblib.dump((baseline.pipeline, isolation, supervised_threshold, isolation_threshold, background),
                    destination, compress=3)


def live_matrix(values):
    if set(values) != set(LIVE_FEATURES) or any(
        type(value) not in (int, float) or not 0 < value <= 1e12 for value in values.values()
    ) or values["history_count"] < 3 or values["history_count"] % 1:
        raise ValueError("Invalid live features")
    return np.array([[values[name] for name in LIVE_FEATURES]], dtype=float)


def score(bundle, values):
    supervised, isolation, supervised_threshold, isolation_threshold = bundle[:4]
    matrix = live_matrix(values)
    supervised_score = float(fraud_scores(supervised, masked(matrix))[0])
    isolation_score = float(fraud_scores(isolation, matrix)[0])
    if not math.isfinite(supervised_score) or not math.isfinite(isolation_score):
        raise ValueError("Invalid model output")
    return {
        "contractVersion": "1",
        "modelVersion": MODEL_VERSION,
        "score": supervised_score,
        "supervisedFlag": supervised_score >= supervised_threshold,
        "isolationFlag": isolation_score >= isolation_threshold,
    }


if __name__ == "__main__":
    build(Path(sys.argv[1]))
