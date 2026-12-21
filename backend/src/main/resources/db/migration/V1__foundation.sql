CREATE TABLE platform_schema_state (
    id SMALLINT PRIMARY KEY CHECK (id = 1),
    initialized_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

INSERT INTO platform_schema_state (id) VALUES (1);
