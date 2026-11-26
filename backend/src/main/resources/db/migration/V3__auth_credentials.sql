-- Email/password credentials and hashed, single-use auth tokens.

ALTER TABLE users
    ADD COLUMN password_hash text CHECK (password_hash IS NULL OR password_hash <> ''),
    ADD COLUMN email_verified_at timestamptz;

CREATE TABLE auth_tokens (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id uuid NOT NULL,
    type text NOT NULL CHECK (type IN ('EMAIL_VERIFICATION', 'PASSWORD_RESET')),
    token_hash text NOT NULL CHECK (char_length(token_hash) = 64),
    expires_at timestamptz NOT NULL,
    consumed_at timestamptz,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT fk_auth_tokens_user_id
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT uq_auth_tokens_token_hash UNIQUE (token_hash)
);

CREATE INDEX idx_auth_tokens_user_id_type ON auth_tokens (user_id, type);
CREATE INDEX idx_auth_tokens_expires_at ON auth_tokens (expires_at);

CREATE TRIGGER auth_tokens_set_updated_at
    BEFORE UPDATE ON auth_tokens
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();
