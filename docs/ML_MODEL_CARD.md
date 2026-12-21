# Model card draft

Intended use is to prioritize transaction review and support monthly spending forecasts. Model outputs are advisory and user feedback remains separate from production training. Candidates include Isolation Forest, Random Forest and optionally XGBoost, combined with versioned rules and calibrated on a separate validation set. Preserve explainability, track missing inputs and use SHAP when the selected model and attribution reference support it. An unavailable inference service yields labelled rule-only or unable-to-evaluate results.

Record model version, artifact SHA-256, dependencies, training recipe, dataset manifest, feature schema, calibration method, threshold selection, precision, recall, F1, PR-AUC, ROC-AUC, confusion matrix, false-positive and false-negative rates. Report uncertainty and slices across scenario/user segments where sample size allows. Forecasting evaluates naive and seasonal baselines with time-aware splits, error scores and empirical interval coverage. Insufficient history yields an explicit status. Model artifacts, observed performance and explanations await later phases.

## Phase 8 offline baseline

**Artifact** `fraud-1.0.0-s271828-n50000`, random forest and fitted standard scaler in a single joblib pipeline.

**SHA-256** `f45c000893d951c2267f6069d47f9754ea6f512ef60a0fd6b095feecc4ee0165`

The three supervised candidates use inverse-frequency sample weighting calculated from the training labels. Isolation forest and its scaler fit legitimate training examples only. Validation and test retain their natural simulated class imbalance. Each candidate threshold maximizes validation F1, with the higher threshold chosen on a tie. Candidate selection uses validation F1 with validation average precision as a tie-breaker. Random forest had validation F1 of 0.3143 and a threshold of 0.586457. The training recipe freezes both choices before reporting test results.

### Held-out test results

The 10,000-row test set includes 111 labelled fraud attempts. PR-AUC is reported as average precision. The confusion matrix is ordered `[[TN, FP], [FN, TP]]`.

| Model | Precision | Recall | F1 | PR-AUC | ROC-AUC | Confusion matrix | FPR | FNR |
|---|---:|---:|---:|---:|---:|---|---:|---:|
| Logistic regression | 0.1409 | 0.2793 | 0.1873 | 0.0900 | 0.8414 | [[9700, 189], [80, 31]] | 0.0191 | 0.7207 |
| Random forest | 0.1879 | 0.2793 | 0.2246 | 0.1145 | 0.9011 | [[9755, 134], [80, 31]] | 0.0136 | 0.7207 |
| Gradient boosting | 0.1667 | 0.2523 | 0.2007 | 0.1158 | 0.9016 | [[9749, 140], [83, 28]] | 0.0142 | 0.7477 |
| Isolation forest | 0.1415 | 0.2703 | 0.1858 | 0.0781 | 0.8181 | [[9707, 182], [81, 30]] | 0.0184 | 0.7297 |

The selected model flagged 13 of 13 duplicates, 10 of 27 takeover attempts, 5 of 18 unfamiliar-device or location attempts, 2 of 19 unusual amounts and 1 of 34 rapid-activity attempts. These results reflect the injected patterns and have substantial sampling uncertainty. Even on synthetic data, 80 of 111 fraud attempts were missed. Scores are uncalibrated and should be treated as review rankings for offline evaluation.

### Resource measurements and scale decision

These benchmarks are from the second full run on WSL2 x86-64, Intel Core i5-12500H, Python 3.12.3 and scikit-learn 1.8.0, with one model worker and one native computation thread. Latency is measured on 200 already-featurized transactions after warmup, including contract validation, preprocessing and scoring. Artifact loading, history lookup and networking are outside the measurements.

| Model | Fit seconds | p50 ms | p95 ms | p99 ms |
|---|---:|---:|---:|---:|
| Logistic regression | 0.018 | 0.117 | 0.248 | 0.305 |
| Random forest | 1.479 | 3.245 | 3.929 | 5.131 |
| Gradient boosting | 2.687 | 0.159 | 0.203 | 0.226 |
| Isolation forest | 0.122 | 3.397 | 4.692 | 6.167 |

The second run took 8.33 s wall clock, peaked at 216,428 KiB RSS (211.4 MiB), and produced about 6.58 MB of output, including 5,421,205 bytes of CSVs and a 1,145,716-byte pipeline. The first verified run under concurrent regression load took 13.57 s and peaked at 214,040 KiB RSS. There is resource headroom and the baseline remains at 50,000 rows. Doubling the same simulated mechanisms would provide more examples without resolving the observed realism and generalization limits. No 100,000-row benchmark was run.

### Offline inference contract v1

Use `Scorer.load_trusted(path)` with a locally generated run directory. Load checks the dependency versions, feature names, contract version and artifact SHA-256. Joblib executes serialized Python code when loading, so the directory must come from a trusted build. A checksum by itself provides integrity against accidental corruption.

`Scorer.score(features)` requires the exact 16 names in `manifest.json`, with finite numeric values bounded by ±10¹². Key order is immaterial. The result contains `contract_version`, `model_version`, `score`, `threshold` and `classification`. A score at or above the threshold yields `review`, and a lower score yields `regular`. An invalid feature payload raises `ValueError`. A missing, corrupt or incompatible artifact raises `ArtifactUnavailable`. This contract is exercised through a local Python call only.

## Phase 9 advisory integration

The ML image build reproduces the Phase 8 supervised random forest from the
seeded synthetic recipe, and fits a three-feature Isolation Forest on
legitimate rows from the original training cohort. The build generates the
runtime bundle inside the image. No generated models or datasets belong in Git.
The private Python service loads the bundle from the trusted image and receives
only INR amount, ratio to the earlier account mean, and earlier account count.
It receives no owner identifiers, merchant strings, or document contents.

The random forest receives those three observed features. The other 13 inputs
remain missing and the fitted trees use scikit-learn's native missing-value
routing. The system supplies no estimated device, location, merchant history,
transaction type, or time-of-day values. The Isolation Forest directly uses
the three observed features. Each score threshold maximizes validation F1 on
the eligible three-feature profile. The frozen test cohort with at least three
earlier transactions has 9,700 records, including 110 fraud attempts.

| Model | Precision | Recall | F1 | PR-AUC | ROC-AUC | Confusion matrix |
|---|---:|---:|---:|---:|---:|---|
| Masked Phase 8 random forest | 0.1250 | 0.0727 | 0.0920 | 0.0320 | 0.6435 | [[9534, 56], [102, 8]] |
| Three-feature Isolation Forest | 0.0253 | 0.1091 | 0.0411 | 0.0186 | 0.6126 | [[9128, 462], [98, 12]] |

These metrics describe the individual models on synthetic data and do not
measure the combined rules and models or generalization to real accounts.
A regular assessment is no assurance that an entry is legitimate.

Financial history uses only active records on earlier posting dates within the
same account. Earlier same-day ledger order is unknown. Simulator history
uses earlier attempts on the initiating virtual account, or the destination
account for credits. Earlier declines are still observed attempts. Financial
and simulated histories never mix. A record with at least three earlier
observations triggers the amount rule at five times the prior mean. A
simulation also triggers a velocity rule at five earlier attempts in the
previous hour. These thresholds are heuristics. Non-INR records and
unsupported input ranges can receive rules-only assessments. Less than three
earlier records yields Unable to evaluate. A rules-only result records no
numeric score or model version.

Flyway V8 queues existing active records and future inserts and revisions.
The worker locks one pending evaluation at a time and stores its outcome as
a snapshot of available history. Replayed transaction requests retain the
original assessment. Later corrections to history and restored ML service
do not rescore completed records automatically. Risk processing does not
change posting or simulator approval decisions.

## Phase 10 model explanations

The two live models and thresholds retain the Phase 9 model version. The
explanation method `exact-shap-v1` enumerates eight feature coalitions on the
three observed inputs. Its background comprises 32 evenly spaced eligible
observations from the reproducible synthetic training cohort. For each
coalition, the omitted observed inputs vary across these reference rows.
The 13 Phase 9 missing fields stay missing in every supervised evaluation.
This computes exact interventional Shapley values for the chosen finite
reference and can evaluate the original Isolation Forest anomaly score
directly, including its nonlinear scoring transform.

The supervised contributions use the original class-1 ranking score.
Isolation Forest contributions use the original negative `score_samples`
anomaly score. The baseline is each model's mean output on the synthetic
reference. Python compares the baseline plus signed contributions with an
independent prediction on the same input. Java verifies reconstruction to
absolute tolerance 10⁻⁹ and checks the supervised output against the stored
Phase 9 score. The signed charts describe how model outputs move relative to
that background. They cannot establish fraud or causation. In particular,
the amount and amount-to-history ratio are correlated, and the interventional
reference can evaluate combinations that rarely occur together.

An assessment retains its explanation version, model version and signed
snapshot when a transaction is edited. Existing Phase 9 scores, missing
attribution responses and insufficient evidence can have unavailable
explanations. Rules-only explanations name the rules that fired and state
when none fired. Unavailable explanations are not reconstructed from mutable
history. User feedback is separately recorded against the report-time revision
and has no automated path to training, scoring or transaction approval.

## Spending forecasts (rolling-v1)

Phase 11 uses a last-month baseline, a three-month mean baseline, and a linear
slope over the last six available months (or the shorter history at early
origins). The trend starts at the last observed total, adds a geometrically
damped slope with factor 0.8 per step, and floors predictions at zero.
The model selected for each horizon minimizes prior absolute error, with
ties resolved in the order above. All candidates are tested on the same
rolling cutoffs for each horizon. At least four same-horizon errors observable
at a cutoff are required before scoring that origin. The reported error uses
rounded currency estimates and the observed coverage uses rounded interval
bounds. The bounds are estimated from the selected model's past absolute
errors available at that cutoff. There is no cross-currency or cross-owner
training.

The test ledger has 24 months of synthetic INR data with an upward trend,
periodic variation, and a new recurring expense. It measures behavior under
known conditions. Missing external-account data, backdated edits, long runs of
zeros, regime changes and seasonality can affect accuracy and interval
calibration. Historical rolling evaluation uses the captured ledger snapshot,
which can include records entered or corrected after the historical cutoff.
The observed coverage and error by horizon are in the
[Phase 11 verification log](TEST_REPORT.md#phase-11-verification-log).
