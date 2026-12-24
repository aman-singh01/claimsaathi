-- Things the user should check in an extracted claim, as [{"field": ..., "message": ...}]
ALTER TABLE cases ADD COLUMN review_notes jsonb NOT NULL DEFAULT '[]';

-- What each model call cost. Never the prompt or answer: they contain health data.
CREATE TABLE ai_calls (
    id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    case_id     uuid NOT NULL REFERENCES cases ON DELETE CASCADE,
    purpose     text NOT NULL,
    model       text NOT NULL,
    tokens_in   int NOT NULL,
    tokens_out  int NOT NULL,
    duration_ms bigint NOT NULL,
    usable      boolean NOT NULL,
    created_at  timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ai_calls_case ON ai_calls (case_id);
