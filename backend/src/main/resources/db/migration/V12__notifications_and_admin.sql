ALTER TABLE users ADD COLUMN suspended BOOLEAN NOT NULL DEFAULT false;

CREATE TABLE audit_logs (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    actor_id UUID REFERENCES users ON DELETE SET NULL,
    subject_id UUID REFERENCES users ON DELETE SET NULL,
    action VARCHAR(12) NOT NULL CHECK (action IN ('SUSPEND', 'REACTIVATE')),
    reason VARCHAR(300) NOT NULL CHECK (length(btrim(reason)) > 0),
    trace_id VARCHAR(64) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
);

CREATE TABLE notification_preferences (
    owner_id UUID NOT NULL REFERENCES users ON DELETE CASCADE,
    kind VARCHAR(16) NOT NULL CHECK (kind IN ('FRAUD', 'BUDGET', 'IMPORT', 'RECURRING')),
    enabled BOOLEAN NOT NULL,
    PRIMARY KEY (owner_id, kind)
);

CREATE TABLE notification_outbox (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    owner_id UUID NOT NULL REFERENCES users ON DELETE CASCADE,
    kind VARCHAR(16) NOT NULL CHECK (kind IN ('FRAUD', 'BUDGET', 'IMPORT', 'RECURRING')),
    event_key VARCHAR(120) NOT NULL,
    source_id UUID NOT NULL,
    event_code VARCHAR(24) NOT NULL,
    due_on DATE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    available_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    attempts INTEGER NOT NULL DEFAULT 0,
    processed_at TIMESTAMPTZ,
    UNIQUE (owner_id, kind, event_key)
);
CREATE INDEX notification_outbox_pending ON notification_outbox (available_at, id) WHERE processed_at IS NULL;

CREATE TABLE notification_delivery_state (
    owner_id UUID PRIMARY KEY REFERENCES users ON DELETE CASCADE,
    last_sequence BIGINT NOT NULL CHECK (last_sequence > 0)
);

CREATE TABLE notifications (
    owner_id UUID NOT NULL REFERENCES users ON DELETE CASCADE,
    id UUID NOT NULL DEFAULT gen_random_uuid(),
    sequence BIGINT NOT NULL CHECK (sequence > 0),
    kind VARCHAR(16) NOT NULL CHECK (kind IN ('FRAUD', 'BUDGET', 'IMPORT', 'RECURRING')),
    event_code VARCHAR(24) NOT NULL,
    source_id UUID NOT NULL,
    due_on DATE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    read_at TIMESTAMPTZ,
    PRIMARY KEY (owner_id, sequence),
    UNIQUE (owner_id, id)
);
CREATE INDEX notifications_unread ON notifications (owner_id, sequence DESC) WHERE read_at IS NULL;

CREATE FUNCTION queue_import_notification() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'INSERT' OR NEW.status IS DISTINCT FROM OLD.status THEN
        INSERT INTO notification_outbox(owner_id, kind, event_key, source_id, event_code)
        VALUES (NEW.owner_id, 'IMPORT', NEW.id || ':' || NEW.status, NEW.id, NEW.status)
        ON CONFLICT (owner_id, kind, event_key) DO NOTHING;
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER import_notification AFTER INSERT OR UPDATE OF status ON statement_imports
FOR EACH ROW EXECUTE FUNCTION queue_import_notification();

CREATE FUNCTION queue_fraud_notification() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.classification = 'REVIEW' AND OLD.evaluated_at IS NULL
       AND (NEW.simulation_id IS NOT NULL OR EXISTS (
           SELECT 1 FROM transactions t WHERE t.owner_id = NEW.owner_id AND t.id = NEW.ledger_id
               AND t.deleted_at IS NULL AND t.revision = NEW.revision
       )) THEN
        INSERT INTO notification_outbox(owner_id, kind, event_key, source_id, event_code)
        VALUES (NEW.owner_id, 'FRAUD', NEW.id || ':' || NEW.revision, NEW.id,
            CASE WHEN NEW.simulation_id IS NULL THEN 'FINANCIAL_REVIEW' ELSE 'SIMULATOR_REVIEW' END)
        ON CONFLICT (owner_id, kind, event_key) DO NOTHING;
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER fraud_notification AFTER UPDATE OF evaluated_at ON fraud_evaluations
FOR EACH ROW EXECUTE FUNCTION queue_fraud_notification();

CREATE TABLE notification_budget_state (
    budget_id UUID PRIMARY KEY REFERENCES budgets ON DELETE CASCADE,
    severity INTEGER NOT NULL CHECK (severity BETWEEN 0 AND 2),
    iteration BIGINT NOT NULL DEFAULT 0
);

CREATE VIEW notification_budget_severity AS
SELECT b.id, b.owner_id, b.month,
    CASE WHEN spent.total > b.amount THEN 2
         WHEN spent.total * 100 >= b.amount * b.threshold THEN 1 ELSE 0 END AS severity
FROM budgets b
CROSS JOIN LATERAL (
    SELECT coalesce(sum(t.amount),0) AS total
    FROM transactions t
    JOIN financial_accounts a ON a.owner_id = t.owner_id AND a.id = t.account_id
    WHERE t.owner_id = b.owner_id AND t.deleted_at IS NULL AND t.direction = 'EXPENSE'
      AND a.currency = b.currency AND (b.category_id IS NULL OR b.category_id = t.category_id)
      AND t.posted_on >= b.month AND t.posted_on < b.month + interval '1 month'
) spent;

-- Establish existing levels without sending historical alerts.
INSERT INTO notification_budget_state(budget_id, severity)
SELECT id, severity FROM notification_budget_severity;

CREATE FUNCTION sync_budget_notifications(owner UUID, period DATE) RETURNS void LANGUAGE plpgsql AS $$
DECLARE
    budget RECORD;
    previous INTEGER;
    generation BIGINT;
BEGIN
    FOR budget IN SELECT id, severity FROM notification_budget_severity WHERE owner_id = owner AND month = period
    LOOP
        INSERT INTO notification_budget_state(budget_id, severity) VALUES (budget.id, 0)
        ON CONFLICT (budget_id) DO NOTHING;
        SELECT severity INTO previous FROM notification_budget_state WHERE budget_id = budget.id FOR UPDATE;
        IF previous <> budget.severity THEN
            UPDATE notification_budget_state SET severity = budget.severity, iteration = iteration + 1
                WHERE budget_id = budget.id RETURNING iteration INTO generation;
            IF budget.severity > previous THEN
                INSERT INTO notification_outbox(owner_id, kind, event_key, source_id, event_code, due_on)
                VALUES (owner, 'BUDGET', budget.id || ':' || generation, budget.id,
                    CASE WHEN budget.severity = 2 THEN 'OVERSPENT' ELSE 'THRESHOLD' END, period)
                ON CONFLICT (owner_id, kind, event_key) DO NOTHING;
            END IF;
        END IF;
    END LOOP;
END;
$$;

CREATE FUNCTION observe_budget_change() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    PERFORM sync_budget_notifications(NEW.owner_id, NEW.month);
    RETURN NEW;
END;
$$;
CREATE TRIGGER budget_notification AFTER INSERT OR UPDATE ON budgets
FOR EACH ROW EXECUTE FUNCTION observe_budget_change();

CREATE FUNCTION observe_budget_spending() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF (TG_OP = 'INSERT' AND NEW.direction = 'EXPENSE') OR
       (TG_OP = 'UPDATE' AND (NEW.direction = 'EXPENSE' OR OLD.direction = 'EXPENSE')) THEN
        PERFORM sync_budget_notifications(NEW.owner_id, date_trunc('month', NEW.posted_on)::date);
        IF TG_OP = 'UPDATE' AND date_trunc('month', NEW.posted_on) <> date_trunc('month', OLD.posted_on) THEN
            PERFORM sync_budget_notifications(OLD.owner_id, date_trunc('month', OLD.posted_on)::date);
        END IF;
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER budget_spending_notification AFTER INSERT OR UPDATE OF posted_on, direction, amount, category_id, account_id, deleted_at
ON transactions FOR EACH ROW EXECUTE FUNCTION observe_budget_spending();
