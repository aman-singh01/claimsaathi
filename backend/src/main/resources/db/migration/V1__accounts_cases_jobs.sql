CREATE TABLE users (
    id            uuid PRIMARY KEY,
    email         text UNIQUE,
    password_hash text,
    role          text NOT NULL CHECK (role IN ('USER', 'DEMO')),
    created_at    timestamptz NOT NULL DEFAULT now(),
    expires_at    timestamptz,
    CHECK (role = 'DEMO' OR (email IS NOT NULL AND password_hash IS NOT NULL))
);

-- Only a hash is stored. Tokens from one sign-in share a family, so a stolen one can end them all.
CREATE TABLE refresh_tokens (
    token_hash bytea PRIMARY KEY,
    user_id    uuid NOT NULL REFERENCES users ON DELETE CASCADE,
    family     uuid NOT NULL,
    expires_at timestamptz NOT NULL,
    used_at    timestamptz
);
CREATE INDEX refresh_tokens_user ON refresh_tokens (user_id);
CREATE INDEX refresh_tokens_family ON refresh_tokens (family);

CREATE TABLE cases (
    id             uuid PRIMARY KEY,
    user_id        uuid NOT NULL REFERENCES users ON DELETE CASCADE,
    title          text NOT NULL,
    status         text NOT NULL DEFAULT 'DRAFT'
        CHECK (status IN ('DRAFT', 'PROCESSING', 'NEEDS_REVIEW', 'AUDITING', 'READY', 'FAILED')),
    failure_reason text,
    claim          jsonb,
    report         jsonb,
    created_at     timestamptz NOT NULL DEFAULT now(),
    expires_at     timestamptz NOT NULL
);
CREATE INDEX cases_user ON cases (user_id, created_at DESC);

CREATE TABLE documents (
    id          uuid PRIMARY KEY,
    case_id     uuid NOT NULL REFERENCES cases ON DELETE CASCADE,
    type        text NOT NULL CHECK (type IN ('BILL', 'POLICY', 'DECISION')),
    file_name   text NOT NULL,
    storage_key text NOT NULL,
    size_bytes  bigint NOT NULL,
    sha256      text NOT NULL,
    status      text NOT NULL DEFAULT 'UPLOADED' CHECK (status IN ('UPLOADED', 'TEXT_READ', 'NEEDS_OCR')),
    page_count  int,
    UNIQUE (case_id, type)
);

CREATE TABLE document_pages (
    document_id uuid NOT NULL REFERENCES documents ON DELETE CASCADE,
    page        int NOT NULL,
    content     text NOT NULL,
    PRIMARY KEY (document_id, page)
);

CREATE TABLE jobs (
    id           bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    case_id      uuid NOT NULL REFERENCES cases ON DELETE CASCADE,
    type         text NOT NULL CHECK (type IN ('PROCESS', 'AUDIT')),
    status       text NOT NULL DEFAULT 'QUEUED' CHECK (status IN ('QUEUED', 'RUNNING', 'DONE', 'DEAD')),
    attempts     int NOT NULL DEFAULT 0,
    run_after    timestamptz NOT NULL DEFAULT now(),
    locked_until timestamptz,
    last_error   text
);
CREATE UNIQUE INDEX jobs_one_active_per_case ON jobs (case_id) WHERE status IN ('QUEUED', 'RUNNING');
CREATE INDEX jobs_claimable ON jobs (run_after, id) WHERE status IN ('QUEUED', 'RUNNING');

CREATE TABLE case_events (
    id         bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    case_id    uuid NOT NULL REFERENCES cases ON DELETE CASCADE,
    status     text NOT NULL,
    message    text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX case_events_case ON case_events (case_id, id);
