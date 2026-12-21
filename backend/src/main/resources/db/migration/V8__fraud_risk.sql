CREATE TABLE fraud_evaluations (
    owner_id UUID NOT NULL REFERENCES users ON DELETE CASCADE,
    id UUID NOT NULL,
    ledger_id UUID,
    simulation_id UUID,
    revision BIGINT NOT NULL,
    queued_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    evaluated_at TIMESTAMPTZ,
    method VARCHAR(20),
    classification VARCHAR(20),
    score DOUBLE PRECISION CHECK (score BETWEEN 0 AND 1),
    model_version VARCHAR(100),
    reasons TEXT[] NOT NULL DEFAULT '{}',
    PRIMARY KEY (owner_id, id, revision),
    FOREIGN KEY (owner_id, ledger_id) REFERENCES transactions (owner_id, id) ON DELETE CASCADE,
    FOREIGN KEY (owner_id, simulation_id) REFERENCES virtual_operations (owner_id, id) ON DELETE CASCADE,
    CHECK (num_nonnulls(ledger_id, simulation_id) = 1 AND id = coalesce(ledger_id, simulation_id)),
    CHECK (method IN ('MODEL_AND_RULES', 'RULES_ONLY', 'UNABLE')),
    CHECK (classification IN ('REGULAR', 'REVIEW', 'UNABLE'))
);

CREATE INDEX fraud_pending ON fraud_evaluations (queued_at, owner_id, id, revision) WHERE evaluated_at IS NULL;
CREATE INDEX fraud_owner_queue ON fraud_evaluations (owner_id, queued_at DESC, id DESC, revision DESC);

CREATE FUNCTION queue_ledger_fraud() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.deleted_at IS NULL AND (TG_OP = 'INSERT' OR NEW.revision <> OLD.revision) THEN
        INSERT INTO fraud_evaluations (owner_id, id, ledger_id, revision)
        VALUES (NEW.owner_id, NEW.id, NEW.id, NEW.revision);
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER ledger_fraud_queue AFTER INSERT OR UPDATE ON transactions
FOR EACH ROW EXECUTE FUNCTION queue_ledger_fraud();

CREATE FUNCTION queue_simulation_fraud() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    INSERT INTO fraud_evaluations (owner_id, id, simulation_id, revision)
    VALUES (NEW.owner_id, NEW.id, NEW.id, 1);
    RETURN NEW;
END;
$$;

CREATE TRIGGER simulation_fraud_queue AFTER INSERT ON virtual_operations
FOR EACH ROW EXECUTE FUNCTION queue_simulation_fraud();

INSERT INTO fraud_evaluations (owner_id, id, ledger_id, revision)
SELECT owner_id, id, id, revision FROM transactions WHERE deleted_at IS NULL;

INSERT INTO fraud_evaluations (owner_id, id, simulation_id, revision)
SELECT owner_id, id, id, 1 FROM virtual_operations;
