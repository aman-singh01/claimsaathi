-- The user's edited letter to the insurer. basis identifies the results it was written from.
CREATE TABLE letters (
    case_id    uuid PRIMARY KEY REFERENCES cases ON DELETE CASCADE,
    content    text NOT NULL,
    basis      text NOT NULL,
    updated_at timestamptz NOT NULL DEFAULT now()
);
