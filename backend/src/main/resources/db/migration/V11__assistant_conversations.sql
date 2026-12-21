CREATE TABLE assistant_conversations (
    owner_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    id uuid NOT NULL,
    title varchar(100) NOT NULL,
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (owner_id, id)
);
CREATE INDEX assistant_conversations_order ON assistant_conversations (owner_id, created_at DESC, id DESC);

CREATE TABLE assistant_messages (
    owner_id uuid NOT NULL,
    conversation_id uuid NOT NULL,
    id uuid NOT NULL,
    question varchar(500) NOT NULL,
    answer jsonb NOT NULL,
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (owner_id, conversation_id, id),
    FOREIGN KEY (owner_id, conversation_id) REFERENCES assistant_conversations (owner_id, id) ON DELETE CASCADE
);
CREATE INDEX assistant_messages_order ON assistant_messages (owner_id, conversation_id, created_at DESC, id DESC);
