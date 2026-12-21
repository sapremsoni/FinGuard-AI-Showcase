CREATE TABLE financial_accounts (
    id UUID PRIMARY KEY,
    owner_id UUID NOT NULL REFERENCES users ON DELETE CASCADE,
    name VARCHAR(100) NOT NULL CHECK (length(btrim(name)) > 0),
    currency CHAR(3) NOT NULL CHECK (currency ~ '^[A-Z]{3}$'),
    type VARCHAR(12) NOT NULL CHECK (type IN ('CHECKING', 'SAVINGS', 'CASH', 'CREDIT', 'OTHER')),
    opening_amount NUMERIC(19,4) NOT NULL,
    opening_date DATE NOT NULL,
    revision BIGINT NOT NULL DEFAULT 0,
    archived_at TIMESTAMPTZ,
    UNIQUE (owner_id, id)
);
CREATE UNIQUE INDEX financial_accounts_active_name
    ON financial_accounts (owner_id, lower(name)) WHERE archived_at IS NULL;

CREATE TABLE finance_category_templates (
    name VARCHAR(100) PRIMARY KEY,
    scope VARCHAR(8) NOT NULL CHECK (scope IN ('EXPENSE', 'INCOME', 'BOTH'))
);
INSERT INTO finance_category_templates (name, scope)
VALUES ('Food & groceries', 'EXPENSE'), ('Transport', 'EXPENSE'), ('Salary', 'INCOME'), ('Other', 'BOTH');

CREATE TABLE transaction_categories (
    id UUID PRIMARY KEY,
    owner_id UUID NOT NULL REFERENCES users ON DELETE CASCADE,
    name VARCHAR(100) NOT NULL CHECK (length(btrim(name)) > 0),
    scope VARCHAR(8) NOT NULL CHECK (scope IN ('EXPENSE', 'INCOME', 'BOTH')),
    revision BIGINT NOT NULL DEFAULT 0,
    archived_at TIMESTAMPTZ,
    UNIQUE (owner_id, id)
);
CREATE UNIQUE INDEX transaction_categories_active_name
    ON transaction_categories (owner_id, lower(name)) WHERE archived_at IS NULL;
INSERT INTO transaction_categories (id, owner_id, name, scope)
    SELECT gen_random_uuid(), u.id, template.name, template.scope FROM users u CROSS JOIN finance_category_templates template;

CREATE TABLE transactions (
    id UUID PRIMARY KEY,
    owner_id UUID NOT NULL REFERENCES users ON DELETE CASCADE,
    account_id UUID NOT NULL,
    category_id UUID,
    posted_on DATE NOT NULL,
    direction VARCHAR(7) NOT NULL CHECK (direction IN ('INCOME', 'EXPENSE')),
    amount NUMERIC(19,4) NOT NULL CHECK (amount > 0),
    merchant VARCHAR(160) NOT NULL CHECK (length(btrim(merchant)) > 0),
    source VARCHAR(12) NOT NULL DEFAULT 'MANUAL' CHECK (source IN ('MANUAL', 'STATEMENT')),
    source_ref VARCHAR(120),
    revision BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted_at TIMESTAMPTZ,
    UNIQUE (owner_id, id),
    FOREIGN KEY (owner_id, account_id) REFERENCES financial_accounts (owner_id, id),
    FOREIGN KEY (owner_id, category_id) REFERENCES transaction_categories (owner_id, id)
);
CREATE UNIQUE INDEX transactions_active_source_reference
    ON transactions (owner_id, account_id, source, source_ref) WHERE source_ref IS NOT NULL AND deleted_at IS NULL;
CREATE INDEX transactions_active_date ON transactions (owner_id, posted_on, id) WHERE deleted_at IS NULL;
CREATE INDEX transactions_active_amount ON transactions (owner_id, amount, id) WHERE deleted_at IS NULL;
CREATE INDEX transactions_active_account_date
    ON transactions (owner_id, account_id, posted_on, id) WHERE deleted_at IS NULL;
CREATE INDEX transactions_active_category_date
    ON transactions (owner_id, category_id, posted_on, id) WHERE deleted_at IS NULL;
CREATE INDEX transactions_duplicate_finder
    ON transactions (owner_id, account_id, posted_on, direction, amount, lower(merchant)) WHERE deleted_at IS NULL;

CREATE TABLE transaction_revisions (
    owner_id UUID NOT NULL,
    transaction_id UUID NOT NULL,
    revision BIGINT NOT NULL,
    action VARCHAR(8) NOT NULL CHECK (action IN ('CREATED', 'UPDATED', 'DELETED')),
    snapshot JSONB NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (owner_id, transaction_id, revision),
    FOREIGN KEY (owner_id, transaction_id) REFERENCES transactions (owner_id, id) ON DELETE CASCADE
);

CREATE TABLE transaction_create_requests (
    owner_id UUID NOT NULL REFERENCES users ON DELETE CASCADE,
    request_key VARCHAR(128) NOT NULL,
    payload_hash CHAR(64) NOT NULL,
    response JSONB NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (owner_id, request_key)
);
