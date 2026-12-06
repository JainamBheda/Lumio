-- Matching profile: the candidate's own edits on top of confirmed resume facts.
-- Derived values (years of experience, seniority, achievements) are computed when read, so a new
-- confirmation is reflected at once; only what the candidate changed is stored here.
ALTER TABLE candidate_profiles ADD COLUMN preferred_locations text[] NOT NULL DEFAULT '{}';
ALTER TABLE candidate_profiles ADD COLUMN match_overrides jsonb NOT NULL DEFAULT '{}'::jsonb;

-- Credits. The balance lives on the account row and changes only together with a ledger row,
-- in the same transaction, so the ledger always sums to the balance.
CREATE TABLE credit_accounts (
    user_id uuid PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    plan varchar(24) NOT NULL DEFAULT 'FREE',
    balance integer NOT NULL CHECK (balance >= 0),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TRIGGER credit_accounts_set_updated_at
    BEFORE UPDATE ON credit_accounts
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

-- Every change to a balance. A retried operation reuses its idempotency key and is ignored.
-- draft_id has no foreign key: the ledger is history and outlives a deleted draft.
CREATE TABLE credit_transactions (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    delta integer NOT NULL CHECK (delta <> 0),
    kind varchar(12) NOT NULL CHECK (kind IN ('GRANT', 'SPEND', 'REFUND', 'TOPUP', 'ADJUST')),
    reason varchar(80) NOT NULL,
    draft_id uuid,
    reservation_id uuid,
    idempotency_key varchar(160) NOT NULL UNIQUE,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX idx_credit_transactions_user ON credit_transactions (user_id, created_at DESC);

-- A credit held for work in progress. It becomes a SPEND when committed, or is released.
CREATE TABLE credit_reservations (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    draft_id uuid,
    reason varchar(80) NOT NULL,
    idempotency_key varchar(160) NOT NULL UNIQUE,
    status varchar(12) NOT NULL CHECK (status IN ('RESERVED', 'COMMITTED', 'RELEASED')),
    expires_at timestamptz NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    settled_at timestamptz,
    release_reason varchar(40),
    CHECK ((status = 'RESERVED') = (settled_at IS NULL))
);
CREATE INDEX idx_credit_reservations_active ON credit_reservations (user_id) WHERE status = 'RESERVED';
CREATE INDEX idx_credit_reservations_expiry ON credit_reservations (expires_at) WHERE status = 'RESERVED';
