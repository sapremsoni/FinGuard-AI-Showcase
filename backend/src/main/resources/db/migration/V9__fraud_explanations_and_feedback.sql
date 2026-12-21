ALTER TABLE fraud_evaluations
    ADD COLUMN model_explanation JSONB,
    ADD CONSTRAINT fraud_explanation_has_model
        CHECK (model_explanation IS NULL OR
               (method IS NOT NULL AND method = 'MODEL_AND_RULES' AND model_version IS NOT NULL
                AND jsonb_typeof(model_explanation) = 'object'));

CREATE TABLE fraud_feedback (
    owner_id UUID NOT NULL,
    id UUID NOT NULL,
    revision BIGINT NOT NULL,
    verdict VARCHAR(20) NOT NULL CHECK (verdict IN ('GENUINE', 'CONFIRMED_FRAUD', 'FALSE_POSITIVE', 'MISSED_FRAUD')),
    reported_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (owner_id, id, revision),
    FOREIGN KEY (owner_id, id, revision) REFERENCES fraud_evaluations (owner_id, id, revision) ON DELETE CASCADE
);
