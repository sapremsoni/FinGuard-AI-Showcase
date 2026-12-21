"""Versioned offline scoring contract for trusted local training artifacts."""

from dataclasses import dataclass
from hashlib import file_digest
from importlib.metadata import version
import json
import math
from pathlib import Path

import joblib
import numpy as np

from fraud_training.dataset import FEATURES

CONTRACT_VERSION = "1"
DEPENDENCIES = ("joblib", "numpy", "scikit-learn", "scipy", "threadpoolctl")


def dependency_versions() -> dict[str, str]:
    return {name: version(name) for name in DEPENDENCIES}


def sha256(path: Path) -> str:
    with path.open("rb") as stream:
        return file_digest(stream, "sha256").hexdigest()


def fraud_scores(pipeline, matrix):
    if pipeline.steps[-1][0] == "isolation_forest":
        return -pipeline.score_samples(matrix)
    return pipeline.predict_proba(matrix)[:, 1]


class ArtifactUnavailable(RuntimeError):
    """The local artifact is missing, corrupt or incompatible."""


@dataclass(frozen=True)
class Scorer:
    pipeline: object
    model_version: str
    threshold: float

    @classmethod
    def load_trusted(cls, directory: Path) -> "Scorer":
        """Only call with an artifact directory from a trusted training run."""
        try:
            meta = json.loads((directory / "manifest.json").read_text(encoding="utf-8"))
            model_file = directory / "pipeline.joblib"
            if (
                meta["contract_version"] != CONTRACT_VERSION
                or tuple(meta["features"]) != FEATURES
                or meta["dependencies"] != dependency_versions()
                or sha256(model_file) != meta["pipeline_sha256"]
                or not math.isfinite(meta["threshold"])
                or not isinstance(meta["model_version"], str)
                or not meta["model_version"]
            ):
                raise ValueError("Artifact metadata is incompatible")
            return cls(joblib.load(model_file), meta["model_version"], meta["threshold"])
        except Exception as exc:
            raise ArtifactUnavailable("Could not load the trusted fraud artifact") from exc

    def score(self, features: dict[str, float]) -> dict:
        if not isinstance(features, dict) or features.keys() != set(FEATURES):
            raise ValueError("Expected the exact version 1 feature fields")
        values = [features[name] for name in FEATURES]
        for name, value in zip(FEATURES, values, strict=True):
            if type(value) not in (int, float) or not -1e12 <= value <= 1e12:
                raise ValueError(f"{name} must be a finite bounded JSON number")
        score = float(fraud_scores(self.pipeline, np.asarray([values], dtype=float))[0])
        return {
            "contract_version": CONTRACT_VERSION,
            "model_version": self.model_version,
            "score": score,
            "threshold": self.threshold,
            "classification": "review" if score >= self.threshold else "regular",
        }
