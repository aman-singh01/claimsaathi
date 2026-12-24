CREATE EXTENSION IF NOT EXISTS vector;

-- The policy split into clauses, for search by meaning (embedding) and by words (words).
-- There is no vector index: every search covers one policy of a few hundred rows, where
-- comparing all of them is fast and, unlike an approximate index, never misses one.
CREATE TABLE policy_clauses (
    id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    document_id uuid NOT NULL REFERENCES documents ON DELETE CASCADE,
    page        int NOT NULL,
    section     text,
    heading     text NOT NULL,
    content     text NOT NULL,
    embedding   vector(384) NOT NULL,
    words       tsvector GENERATED ALWAYS AS (to_tsvector('english', heading || ' ' || content)) STORED
);
CREATE INDEX policy_clauses_document ON policy_clauses (document_id);
