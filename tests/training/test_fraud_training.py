from dataclasses import replace
from datetime import timedelta
import json

import pytest

from fraud_training.dataset import FEATURES, PATTERNS, SPLITS, TYPES, features, generate
from fraud_training.inference import ArtifactUnavailable, Scorer, sha256
from fraud_training.train import check_partitions, run


def test_default_dataset_preserves_chronology_account_isolation_and_prevalence():
    data = generate()
    assert data == generate()
    check_partitions(data)
    assert [len(data[split]) for split in SPLITS] == [30_000, 10_000, 10_000]
    ids = set()
    for rows in data.values():
        assert {row.kind for row in rows} == set(TYPES)
        assert {row.scenario for row in rows if row.fraud} == set(PATTERNS)
        assert 0.005 < sum(row.fraud for row in rows) / len(rows) < 0.02
        assert all(row.account_id.startswith("synthetic-") and row.amount_paise > 0 for row in rows)
        ids.update(row.transaction_id for row in rows)
    assert len(ids) == 50_000


def test_partition_guard_rejects_account_overlap_and_time_overlap():
    data = generate(25)
    row = data["validation"][0]
    data["validation"][0] = replace(row, account_id=data["train"][0].account_id)
    with pytest.raises(ValueError, match="disjoint accounts"):
        check_partitions(data)
    data["validation"][0] = replace(row, timestamp=data["train"][-1].timestamp)
    with pytest.raises(ValueError, match="increasing time"):
        check_partitions(data)


def test_features_exclude_equal_time_peers_future_accounts_and_label_metadata():
    first = generate(25)["train"][0]
    same_time = replace(first, amount_paise=first.amount_paise * 100)
    later = replace(first, timestamp=first.timestamp + timedelta(seconds=90))
    unrelated = replace(first, account_id="synthetic-other", amount_paise=1)
    original = features([first, same_time, unrelated, later])
    assert original[0]["history_count"] == original[1]["history_count"] == 0
    assert original[-1]["history_count"] == original[-1]["prior_hour_count"] == 2
    assert original[-1]["recent_duplicate"] == 1
    assert original[-1]["amount_vs_prior_mean"] == pytest.approx(2 / 101)
    assert features([first, same_time, unrelated, later])[:-1] == features([first, same_time, unrelated])
    changed = replace(first, scenario="takeover", fraud=1 - first.fraud)
    assert original == features([changed, same_time, unrelated, later])
    assert tuple(original[0]) == FEATURES


@pytest.fixture(scope="module")
def trained(tmp_path_factory):
    return run(tmp_path_factory.mktemp("training"), accounts=50)


def test_pipeline_and_report_are_reproducible(trained, tmp_path):
    replica = run(tmp_path, accounts=50)
    for filename in ("manifest.json", "train.csv", "validation.csv", "test.csv", "pipeline.joblib"):
        assert sha256(trained / filename) == sha256(replica / filename)
    metadata = json.loads((trained / "manifest.json").read_text())
    report = json.loads((trained / "evaluation.json").read_text())
    assert set(report["models"]) == {"logistic_regression", "random_forest", "gradient_boosting", "isolation_forest"}
    for model in report["models"].values():
        assert sum(map(sum, model["test"]["confusion_matrix"])) == metadata["dataset"]["test"]["rows"]
        assert model["latency"]["samples"] == 200
    with pytest.raises(FileExistsError):
        run(tmp_path, accounts=50)


def test_inference_contract(trained):
    scorer = Scorer.load_trusted(trained)
    example = features(generate(50)["test"][:1])[0]
    result = scorer.score(example)
    assert result == scorer.score(dict(reversed(list(example.items()))))
    assert result["contract_version"] == "1"
    assert result["model_version"] == trained.name
    assert 0 <= result["score"] <= 1
    assert result["classification"] == ("review" if result["score"] >= result["threshold"] else "regular")
    for invalid in ({}, {**example, "fraud": 1}, *(
        {**example, "amount_inr": value} for value in (float("nan"), float("inf"), "100", True, 10**1000)
    )):
        with pytest.raises(ValueError):
            scorer.score(invalid)


def test_missing_or_corrupt_artifact_fails_closed(trained, tmp_path):
    with pytest.raises(ArtifactUnavailable):
        Scorer.load_trusted(tmp_path)
    (tmp_path / "manifest.json").write_bytes((trained / "manifest.json").read_bytes())
    (tmp_path / "pipeline.joblib").write_bytes(b"invalid")
    with pytest.raises(ArtifactUnavailable):
        Scorer.load_trusted(tmp_path)
