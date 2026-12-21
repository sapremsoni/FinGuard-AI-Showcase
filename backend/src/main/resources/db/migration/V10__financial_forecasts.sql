CREATE TABLE forecasts (
    id UUID PRIMARY KEY,
    owner_id UUID NOT NULL REFERENCES users ON DELETE CASCADE,
    target VARCHAR(8) NOT NULL CHECK (target IN ('MONTHLY', 'CATEGORY')),
    category_id UUID,
    category_name VARCHAR(100),
    currency CHAR(3) NOT NULL CHECK (currency ~ '^[A-Z]{3}$'),
    cutoff DATE NOT NULL CHECK (EXTRACT(DAY FROM cutoff) = 1),
    horizon SMALLINT NOT NULL CHECK (horizon BETWEEN 1 AND 3),
    status VARCHAR(20) NOT NULL CHECK (status IN ('queued','complete','insufficient_data','unavailable')),
    actuals JSONB NOT NULL CHECK (jsonb_typeof(actuals) = 'array'),
    recurring JSONB NOT NULL CHECK (jsonb_typeof(recurring) = 'array'),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    model_version VARCHAR(50),
    evaluation JSONB,
    FOREIGN KEY (owner_id, category_id) REFERENCES transaction_categories (owner_id,id) ON DELETE CASCADE,
    CHECK ((target = 'CATEGORY') = (category_id IS NOT NULL AND category_name IS NOT NULL)),
    CHECK ((status IN ('complete','insufficient_data')) = (model_version IS NOT NULL AND evaluation IS NOT NULL))
);
CREATE INDEX forecasts_owner_cutoff ON forecasts (owner_id, cutoff DESC, created_at DESC, id DESC);
CREATE INDEX forecasts_queue ON forecasts (created_at,id) WHERE status = 'queued';
CREATE UNIQUE INDEX forecasts_owner_pending ON forecasts (owner_id) WHERE status = 'queued';

CREATE TABLE forecast_points (
    forecast_id UUID NOT NULL REFERENCES forecasts ON DELETE CASCADE,
    horizon SMALLINT NOT NULL CHECK (horizon BETWEEN 1 AND 3),
    month DATE NOT NULL CHECK (EXTRACT(DAY FROM month) = 1),
    model VARCHAR(20) NOT NULL CHECK (model IN ('last_month','mean_3','damped_trend')),
    estimate NUMERIC(30,4) NOT NULL,
    lower_bound NUMERIC(30,4) NOT NULL,
    upper_bound NUMERIC(30,4) NOT NULL,
    PRIMARY KEY (forecast_id,horizon),
    CHECK (0 <= lower_bound AND lower_bound <= estimate AND estimate <= upper_bound)
);
