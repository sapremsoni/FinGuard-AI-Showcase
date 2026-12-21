CREATE TABLE budgets (
    id UUID PRIMARY KEY, owner_id UUID NOT NULL REFERENCES users ON DELETE CASCADE,
    month DATE NOT NULL CHECK (extract(day FROM month) = 1),
    currency CHAR(3) NOT NULL, category_id UUID,
    amount NUMERIC(19,4) NOT NULL CHECK (amount > 0),
    threshold INTEGER NOT NULL CHECK (threshold BETWEEN 1 AND 100), revision BIGINT NOT NULL DEFAULT 0,
    UNIQUE NULLS NOT DISTINCT (owner_id, month, currency, category_id),
    FOREIGN KEY (owner_id, category_id) REFERENCES transaction_categories(owner_id,id) DEFERRABLE INITIALLY DEFERRED
);
CREATE TABLE savings_goals (
    id UUID PRIMARY KEY, owner_id UUID NOT NULL REFERENCES users ON DELETE CASCADE,
    name VARCHAR(100) NOT NULL, currency CHAR(3) NOT NULL,
    target NUMERIC(19,4) NOT NULL CHECK (target > 0), target_on DATE NOT NULL,
    revision BIGINT NOT NULL DEFAULT 0, UNIQUE (owner_id,id)
);
CREATE TABLE savings_contributions (
    id UUID PRIMARY KEY, owner_id UUID NOT NULL, goal_id UUID NOT NULL, transaction_id UUID NOT NULL,
    amount NUMERIC(19,4) NOT NULL CHECK (amount > 0), created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    UNIQUE (owner_id, goal_id, transaction_id),
    FOREIGN KEY (owner_id, goal_id) REFERENCES savings_goals(owner_id,id) ON DELETE CASCADE,
    FOREIGN KEY (owner_id, transaction_id) REFERENCES transactions(owner_id,id) ON DELETE CASCADE
);
CREATE INDEX savings_contributions_payment ON savings_contributions(owner_id, transaction_id, created_at, id);
CREATE TABLE subscription_reviews (
    id UUID PRIMARY KEY, owner_id UUID NOT NULL REFERENCES users ON DELETE CASCADE,
    merchant_key VARCHAR(160) NOT NULL, currency CHAR(3) NOT NULL,
    name VARCHAR(160) NOT NULL, state VARCHAR(10) NOT NULL CHECK (state IN ('CONFIRMED','DISMISSED')),
    cadence VARCHAR(10) NOT NULL CHECK (cadence IN ('WEEKLY','MONTHLY','QUARTERLY','YEARLY')),
    amount NUMERIC(19,4) NOT NULL CHECK (amount > 0),
    last_seen DATE NOT NULL, due_override DATE, reminder_days INTEGER NOT NULL CHECK (reminder_days BETWEEN 0 AND 30),
    revision BIGINT NOT NULL, UNIQUE (owner_id,merchant_key,currency)
);
