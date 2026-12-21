CREATE TABLE virtual_accounts (
    owner_id UUID NOT NULL REFERENCES users ON DELETE CASCADE,
    id UUID NOT NULL,
    name VARCHAR(80) NOT NULL CHECK (length(trim(name)) > 0),
    currency VARCHAR(3) NOT NULL CHECK (currency ~ '^[A-Z]{3}$'),
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (owner_id, id),
    UNIQUE (owner_id, id, currency)
);

-- Each posted operation is one journal record with a debit and a credit leg.
-- A null endpoint represents the synthetic clearing account for its currency.
CREATE TABLE virtual_operations (
    owner_id UUID NOT NULL REFERENCES users ON DELETE CASCADE,
    id UUID NOT NULL,
    request_key UUID NOT NULL,
    currency VARCHAR(3) NOT NULL,
    kind VARCHAR(8) NOT NULL CHECK (kind IN ('CREDIT','DEBIT','UPI','CARD','TRANSFER')),
    source_id UUID,
    destination_id UUID,
    amount NUMERIC(19,4) NOT NULL CHECK (amount > 0),
    scenario VARCHAR(24) CHECK (scenario IN ('NORMAL_DEPOSIT','NORMAL_PURCHASE','SUSPICIOUS_SPIKE','SUSPICIOUS_TRANSFER')),
    status VARCHAR(8) NOT NULL CHECK (status IN ('POSTED','DECLINED')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (owner_id, id),
    UNIQUE (owner_id, request_key),
    FOREIGN KEY (owner_id, source_id, currency) REFERENCES virtual_accounts (owner_id, id, currency) DEFERRABLE INITIALLY DEFERRED,
    FOREIGN KEY (owner_id, destination_id, currency) REFERENCES virtual_accounts (owner_id, id, currency) DEFERRABLE INITIALLY DEFERRED,
    CHECK (status <> 'DECLINED' OR source_id IS NOT NULL),
    CHECK (
        (kind = 'CREDIT' AND source_id IS NULL AND destination_id IS NOT NULL) OR
        (kind IN ('DEBIT','UPI','CARD') AND source_id IS NOT NULL AND destination_id IS NULL) OR
        (kind = 'TRANSFER' AND source_id IS NOT NULL AND destination_id IS NOT NULL AND source_id <> destination_id)
    )
);

CREATE INDEX virtual_operations_history ON virtual_operations (owner_id, created_at DESC, id DESC);
CREATE INDEX virtual_operations_source ON virtual_operations (owner_id, source_id) WHERE status = 'POSTED';
CREATE INDEX virtual_operations_destination ON virtual_operations (owner_id, destination_id) WHERE status = 'POSTED';

CREATE VIEW virtual_entries AS
SELECT owner_id, id AS operation_id, currency, source_id AS account_id, -amount AS delta
FROM virtual_operations WHERE status = 'POSTED'
UNION ALL
SELECT owner_id, id, currency, destination_id, amount
FROM virtual_operations WHERE status = 'POSTED';
