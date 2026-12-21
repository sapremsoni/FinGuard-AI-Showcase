from math import fsum, isclose

import numpy as np
from sklearn.ensemble import IsolationForest, RandomForestClassifier
from sklearn.pipeline import Pipeline
from sklearn.preprocessing import StandardScaler

from fraud_training.attribution import explain
from fraud_training.inference import fraud_scores
from fraud_training.live import LIVE_FEATURES, MODEL_VERSION, live_matrix, masked, score


def test_shap_reconstructs_both_original_outputs_and_preserves_signs():
    matrix = np.array([[100.0, 1.0, 4.0], [120.0, 1.2, 4.0], [300.0, 3.0, 4.0], [400.0, 4.0, 4.0]])
    # The fixture forest has a relationship between amount/ratio and the outcome.
    # History is constant and should have zero impact.
    supervised = Pipeline([
        ("scale", StandardScaler()),
        ("random_forest", RandomForestClassifier(n_estimators=12, random_state=10, bootstrap=False)),
    ]).fit(np.nan_to_num(masked(matrix)), [0, 0, 1, 1])
    isolation = Pipeline([
        ("scale", StandardScaler()),
        ("isolation_forest", IsolationForest(n_estimators=12, random_state=20)),
    ]).fit(matrix)
    bundle = (supervised, isolation, .5, .5, matrix)
    signs = set()
    for observation in (matrix[0], matrix[-1]):
        values = dict(zip(LIVE_FEATURES, map(float, observation), strict=True))
        result = explain(bundle, values)
        assert result["modelVersion"] == MODEL_VERSION
        risk, anomaly = result["components"]
        assert risk["output"] == score(bundle, values)["score"]
        assert anomaly["output"] == fraud_scores(isolation, live_matrix(values))[0]
        for item in result["components"]:
            assert isclose(item["baseValue"] + fsum(c["value"] for c in item["contributions"]),
                           item["output"], rel_tol=0, abs_tol=1e-9)
            assert item["contributions"][-1] == {"feature": "history_count", "value": 0.0}
        signs.add(risk["output"] > risk["baseValue"])
    assert signs == {False, True}
    assert np.isnan(masked(matrix)).sum() == 4 * 13
