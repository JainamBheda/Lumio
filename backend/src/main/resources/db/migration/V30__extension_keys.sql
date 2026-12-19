-- The key a candidate pastes into the browser extension. It opens only the form helper's own API, never the rest of the
-- account. One per account: creating another ends the first. Only a SHA-256 hash is kept. See docs/autofill.md.
CREATE TABLE extension_keys (
    user_id uuid PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    key_hash varchar(64) NOT NULL UNIQUE CHECK (key_hash ~ '^[0-9a-f]{64}$'),
    created_at timestamptz NOT NULL DEFAULT now(),
    last_used_at timestamptz
);
