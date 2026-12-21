export const classification = { REGULAR: 'Regular', REVIEW: 'Review suggested', UNABLE: 'Unable to evaluate' }
export const methods = { MODEL_AND_RULES: 'Synthetic models and rules', RULES_ONLY: 'Rules-only fallback', UNABLE: 'Insufficient evidence' }
export const reasons: Record<string, string> = {
  AMOUNT_ABOVE_HISTORY: 'Amount is at least five times the account’s prior average.',
  RAPID_SIMULATED_ACTIVITY: 'At least five earlier simulated operations occurred within an hour.',
  SUPERVISED_MODEL_FLAG: 'The supervised model flagged this record.',
  ISOLATION_FOREST_FLAG: 'Isolation Forest flagged this record as unusual.',
  ML_UNAVAILABLE: 'Model inference was unavailable during evaluation.',
  MODEL_INPUT_OUT_OF_SCOPE: 'The currency or input range is outside the model’s scope.',
  INSUFFICIENT_HISTORY: 'At least three earlier account records are needed.',
}
