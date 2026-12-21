# Dataset plan

Start with reproducible synthetic records. Generate user cohorts and temporal sequences with seeded spending, merchant mixes, recurrence, pay cycles and normal and anomalous scenarios. Store generator version, seed, date ranges, currency, label construction and split checksums. Available feature candidates are amount, merchant familiarity, historical amount statistics, count/velocity windows, posting hour when observed, candidate duplicate indicator and category deviation. Compute features as of each transaction using only prior records and explicit missingness. Keep synthetic identifiers separate from any live financial data.

Freeze entity-aware or forward-time partitions before tuning. Prevent generator rule flags, labels, post-event facts and same-event duplicates from entering feature construction. Hold out scenario subsets and record prevalence and biases. Evaluate candidate licensed public data separately. Record source URL, license, redistribution permissions, provenance, feature definitions and observed gaps before use. Phase 0 contains no dataset or dataset metrics.

## Phase 8 synthetic fraud baseline

Generator 1.0.0 with seed 271828 produces 50,000 INR attempts from 500 fictional accounts. Each account has 100 attempts across a 120-day window. Four simulated paydays, account-specific pay and spending scales, merchant preferences, daytime-biased activity, familiar devices and cities, and ordinary travel and retry behavior shape normal activity. The transaction kinds are UPI, card, credit, debit and transfer. Amounts are stored as integer paise. Timestamps are UTC.

Fraud labels mark injected account-takeover, duplicate, high-amount, rapid-activity and unfamiliar-device or location scenarios. Legitimate attempts can have overlapping characteristics. Events in a duplicate scenario belong to the same account as their antecedents, so they cannot span splits.

| Split | Observed UTC dates (inclusive) | Accounts | Rows | Fraud |
|---|---|---:|---:|---:|
| Train | 2024-01-01 to 2024-04-29 | 300 | 30,000 | 329 (1.097%) |
| Validation | 2024-04-30 to 2024-08-27 | 100 | 10,000 | 115 (1.150%) |
| Test | 2024-08-28 to 2024-12-25 | 100 | 10,000 | 111 (1.110%) |

The generator assigns disjoint accounts to successive time windows before constructing features. Features use the current amount, UTC hour and transaction kind, along with the account's earlier mean amount, recent counts, familiarity and same-amount/same-kind/same-merchant attempts within one day. Equal timestamps share the same preceding history. For the first observation, counts and familiarity flags are zero and the ratio is zero. Account and transaction identifiers, labels and scenario names are excluded from model inputs. Test histories grow as strictly earlier transactions arrive within the held-out cohort.

The CSVs are generated offline under the ignored `runtime-data/` directory and have no database connection. Their only provenance is this project's seeded generator. No customer data, public datasets or third-party data licenses are involved. The manifest records each CSV's SHA-256, time bounds, account counts, labels by scenario and file size. Two full runs produced identical CSVs and artifact hashes on the validation host.

The 1.11% overall fraud rate is a simulation assumption. Fraud mechanisms and normal variation are simplified. Fixed activity per account, one currency, short time windows, approximate spending distributions, and the same generator across cohorts limit the conclusions. The dataset omits real settlement outcomes, joint accounts, device identity quality, cross-account rings, real fraud drift and demography. Scenario-specific measurements use small samples.

| Frozen split | SHA-256 |
|---|---|
| Train | `853915ab026a55251436d5e1ad860439d39cef0de4029f88f92dc67460ad3e2f` |
| Validation | `ba513beffb208eccd4407f2c23e08587325300666576f451d8a423127b77b9b9` |
| Test | `f73ff2f5f164a07ecda35bc15bf162ceed864ab2521c7f965f77d43a5e1adb35` |
