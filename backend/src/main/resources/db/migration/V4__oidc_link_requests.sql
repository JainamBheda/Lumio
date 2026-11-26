-- Short-lived, single-use requests for explicit Google account linking.

CREATE TABLE oidc_link_requests (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id uuid NOT NULL,
    provider text NOT NULL CHECK (provider = 'google'),
    token_hash text NOT NULL CHECK (char_length(token_hash) = 64),
    expires_at timestamptz NOT NULL,
    consumed_at timestamptz,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT fk_oidc_link_requests_user_id
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT uq_oidc_link_requests_token_hash UNIQUE (token_hash)
);

CREATE INDEX idx_oidc_link_requests_user_id ON oidc_link_requests (user_id);
CREATE INDEX idx_oidc_link_requests_expires_at ON oidc_link_requests (expires_at);

CREATE TRIGGER oidc_link_requests_set_updated_at
    BEFORE UPDATE ON oidc_link_requests
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();
