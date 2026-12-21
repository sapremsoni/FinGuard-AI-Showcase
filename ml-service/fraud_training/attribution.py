"""Exact interventional Shapley values on the three observed inputs."""

from itertools import combinations
from math import comb

import numpy as np

from fraud_training.inference import fraud_scores
from fraud_training.live import LIVE_FEATURES, MODEL_VERSION, live_matrix, masked

EXPLANATION_VERSION = "exact-shap-v1"
FEATURE_COUNT = len(LIVE_FEATURES)
COALITIONS = tuple(
    coalition for size in range(FEATURE_COUNT + 1)
    for coalition in combinations(range(FEATURE_COUNT), size)
)


def explain(bundle, values):
    supervised, isolation, _, _, background = bundle
    observation = live_matrix(values)[0]
    samples = np.tile(background, (len(COALITIONS), 1))
    for index, coalition in enumerate(COALITIONS):
        samples[index * len(background):(index + 1) * len(background), coalition] = observation[list(coalition)]

    components = []
    for kind, pipeline, matrix, input_row in (
        ("SUPERVISED", supervised, masked(samples), masked(observation[None, :])),
        ("ISOLATION", isolation, samples, observation[None, :]),
    ):
        outputs = fraud_scores(pipeline, matrix).reshape(len(COALITIONS), len(background)).mean(axis=1)
        coalition_scores = dict(zip(COALITIONS, outputs, strict=True))
        contributions = []
        for index, feature in enumerate(LIVE_FEATURES):
            impact = sum(
                (coalition_scores[tuple(sorted((*coalition, index)))] - coalition_scores[coalition])
                / (FEATURE_COUNT * comb(FEATURE_COUNT - 1, len(coalition)))
                for coalition in COALITIONS if index not in coalition
            )
            contributions.append({"feature": feature, "value": float(impact)})
        base = float(outputs[0])
        reference = float(fraud_scores(pipeline, input_row)[0])
        if not np.isclose(base + sum(item["value"] for item in contributions), reference, rtol=0, atol=1e-9):
            raise ValueError("SHAP values do not reconstruct the model output")
        components.append({"kind": kind, "baseValue": base, "output": reference, "contributions": contributions})
    return {"modelVersion": MODEL_VERSION, "explanationVersion": EXPLANATION_VERSION, "components": components}
