CREATE TABLE statement_imports (
    id UUID PRIMARY KEY,
    owner_id UUID NOT NULL REFERENCES users ON DELETE CASCADE,
    account_id UUID NOT NULL,
    file_name VARCHAR(120) NOT NULL,
    content_sha256 CHAR(64) NOT NULL,
    file_type VARCHAR(3) NOT NULL CHECK (file_type IN ('CSV', 'PDF')),
    layout VARCHAR(16) CHECK (layout IN ('SIGNED_AMOUNT', 'DEBIT_CREDIT', 'HDFC')),
    status VARCHAR(10) NOT NULL CHECK (status IN ('READY', 'FAILED', 'CONFIRMED', 'EXPIRED')),
    error_code VARCHAR(32),
    revision BIGINT NOT NULL DEFAULT 0,
    total_rows INTEGER NOT NULL CHECK (total_rows BETWEEN 0 AND 500),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at TIMESTAMPTZ NOT NULL DEFAULT (now() + interval '24 hours'),
    confirmed_at TIMESTAMPTZ,
    confirmation_key VARCHAR(128),
    selection_sha256 CHAR(64),
    UNIQUE (owner_id, id),
    FOREIGN KEY (owner_id, account_id) REFERENCES financial_accounts (owner_id, id),
    CHECK ((status = 'CONFIRMED') = (confirmed_at IS NOT NULL AND confirmation_key IS NOT NULL
        AND selection_sha256 IS NOT NULL))
);
CREATE UNIQUE INDEX statement_imports_active_content
    ON statement_imports (owner_id, account_id, content_sha256) WHERE status IN ('READY', 'CONFIRMED');
CREATE INDEX statement_imports_history ON statement_imports (owner_id, created_at DESC, id DESC);
CREATE INDEX statement_imports_expiry ON statement_imports (expires_at) WHERE status = 'READY';

CREATE TABLE statement_import_rows (
    id UUID PRIMARY KEY,
    owner_id UUID NOT NULL,
    import_id UUID NOT NULL,
    row_number INTEGER NOT NULL CHECK (row_number > 0),
    posted_on DATE,
    direction VARCHAR(7) CHECK (direction IN ('INCOME', 'EXPENSE')),
    amount NUMERIC(19,4) CHECK (amount > 0),
    merchant VARCHAR(160),
    source_ref VARCHAR(120),
    category_id UUID,
    status VARCHAR(10) NOT NULL CHECK (status IN ('READY', 'INVALID', 'DUPLICATE', 'IMPORTED', 'SKIPPED')),
    issue VARCHAR(32),
    UNIQUE (owner_id, id),
    UNIQUE (owner_id, import_id, row_number),
    FOREIGN KEY (owner_id, import_id) REFERENCES statement_imports (owner_id, id) ON DELETE CASCADE,
    FOREIGN KEY (owner_id, category_id) REFERENCES transaction_categories (owner_id, id),
    CHECK (status = 'INVALID' OR (posted_on IS NOT NULL AND direction IS NOT NULL AND amount IS NOT NULL AND merchant IS NOT NULL))
);

-- Statement reference strings can be reused by banks. Statement identity additionally
-- depends on the normalized date, direction and amount and is locked by owner on import.
DROP INDEX transactions_active_source_reference;
CREATE UNIQUE INDEX transactions_active_source_reference ON transactions (owner_id, account_id, source_ref)
    WHERE source = 'MANUAL' AND source_ref IS NOT NULL AND deleted_at IS NULL;
ALTER TABLE transactions ADD COLUMN import_row_id UUID;
ALTER TABLE transactions ADD CONSTRAINT transactions_import_row_owner
    FOREIGN KEY (owner_id, import_row_id) REFERENCES statement_import_rows (owner_id, id);
CREATE UNIQUE INDEX transactions_import_row ON transactions (owner_id, import_row_id) WHERE import_row_id IS NOT NULL;
CREATE INDEX transactions_statement_reference ON transactions (owner_id, account_id, posted_on, direction, amount, source_ref)
    WHERE source = 'STATEMENT' AND source_ref IS NOT NULL AND deleted_at IS NULL;

CREATE TABLE financial_documents (
    id UUID PRIMARY KEY,
    owner_id UUID NOT NULL REFERENCES users ON DELETE CASCADE,
    file_name VARCHAR(120) NOT NULL,
    content_sha256 CHAR(64) NOT NULL,
    kind VARCHAR(24) NOT NULL CHECK (kind IN (
        'BANK_STATEMENT', 'CREDIT_CARD_STATEMENT', 'SALARY_SLIP', 'INVOICE', 'RECEIPT', 'LOAN', 'UNKNOWN'
    )),
    classification_evidence VARCHAR(16) NOT NULL CHECK (classification_evidence IN (
        'HEADING_MATCH', 'UNCLASSIFIED', 'USER_CORRECTED'
    )),
    extracted_text TEXT NOT NULL CHECK (length(extracted_text) BETWEEN 1 AND 100000),
    fields JSONB NOT NULL CHECK (jsonb_typeof(fields) = 'array'),
    revision BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at TIMESTAMPTZ NOT NULL DEFAULT (now() + interval '30 days'),
    UNIQUE (owner_id, id),
    UNIQUE (owner_id, content_sha256)
);
CREATE INDEX financial_documents_history ON financial_documents (owner_id, created_at DESC, id DESC);
CREATE INDEX financial_documents_expiry ON financial_documents (expires_at);
