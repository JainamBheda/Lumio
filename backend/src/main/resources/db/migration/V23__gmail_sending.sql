-- Sending from the candidate's own Gmail with the gmail.send permission only. Every email is sent because the
-- candidate clicked Send; a queue spaces them out. See docs/gmail-sending.md and docs/job-outreach.md.

-- One connected Gmail account per candidate. Tokens are sealed with AES-GCM (LUMIO_TOKEN_ENCRYPTION_KEY); key_id
-- names the key that sealed them, so an old key can be retired once no row uses it.
CREATE TABLE gmail_connections (
    user_id uuid PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    gmail_address varchar(254) NOT NULL CHECK (gmail_address = lower(gmail_address)),
    scopes varchar(500) NOT NULL,
    refresh_token_enc text NOT NULL,
    access_token_enc text,
    access_expires_at timestamptz,
    key_id varchar(16) NOT NULL,
    -- RECONNECT: Google no longer accepts the grant (revoked, expired or the password changed).
    status varchar(12) NOT NULL DEFAULT 'CONNECTED' CHECK (status IN ('CONNECTED', 'RECONNECT')),
    connected_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT gmail_connections_access_complete CHECK ((access_token_enc IS NULL) = (access_expires_at IS NULL))
);

-- Each email the candidate asked Lumio to send. The recipient is kept only as the SHA-256 of the address, for the
-- limit on emails to one address across all candidates. A send is claimed (SENDING) before Gmail is called; one
-- whose outcome is unknown is never sent again on its own.
CREATE TABLE email_sends (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    -- Kept when the draft is removed, so the limits still count it.
    draft_id uuid REFERENCES outreach_drafts(id) ON DELETE SET NULL,
    recipient_hash char(64) NOT NULL,
    status varchar(10) NOT NULL DEFAULT 'QUEUED' CHECK (status IN ('QUEUED', 'SENDING', 'SENT', 'UNKNOWN', 'CANCELLED')),
    queued_at timestamptz NOT NULL DEFAULT now(),
    attempted_at timestamptz,
    finished_at timestamptz,
    gmail_message_id varchar(64),
    gmail_thread_id varchar(64),
    error_code varchar(40),
    CONSTRAINT email_sends_attempted CHECK (status IN ('QUEUED', 'CANCELLED') OR attempted_at IS NOT NULL),
    CONSTRAINT email_sends_sent_has_id CHECK (status <> 'SENT' OR gmail_message_id IS NOT NULL)
);
-- At most one send waiting or under way per draft.
CREATE UNIQUE INDEX email_sends_one_open_per_draft ON email_sends (draft_id) WHERE status IN ('QUEUED', 'SENDING');
CREATE INDEX idx_email_sends_queued ON email_sends (user_id, queued_at) WHERE status = 'QUEUED';
CREATE INDEX idx_email_sends_user_attempts ON email_sends (user_id, attempted_at) WHERE attempted_at IS NOT NULL;
CREATE INDEX idx_email_sends_recipient ON email_sends (recipient_hash, attempted_at) WHERE attempted_at IS NOT NULL;

-- Each candidate's send queue: paused after any error until they resume it, and the earliest time of the next send.
CREATE TABLE email_send_queues (
    user_id uuid PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    paused_at timestamptz,
    pause_code varchar(40),
    next_at timestamptz,
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT email_send_queues_pause_complete CHECK ((paused_at IS NULL) = (pause_code IS NULL))
);

-- Drafts: SENDING while waiting in the queue or being sent, how a sent one went out, and a bounce the candidate saw.
ALTER TABLE outreach_drafts DROP CONSTRAINT outreach_drafts_status_check;
ALTER TABLE outreach_drafts ADD CONSTRAINT outreach_drafts_status_check
    CHECK (status IN ('QUEUED', 'FINDING_CONTACT', 'DRAFTING', 'READY', 'NEEDS_USER', 'FAILED', 'SENDING', 'SENT', 'CLOSED'));
ALTER TABLE outreach_drafts DROP CONSTRAINT outreach_drafts_ready_has_recipient;
ALTER TABLE outreach_drafts ADD CONSTRAINT outreach_drafts_ready_has_recipient
    CHECK (status NOT IN ('READY', 'SENDING') OR style IS NULL OR recipient_email IS NOT NULL);
ALTER TABLE outreach_drafts ADD COLUMN sent_via varchar(8) CHECK (sent_via IN ('GMAIL', 'MANUAL'));
-- Drafts marked as sent before this migration were sent from the candidate's own mail app.
UPDATE outreach_drafts SET sent_via = 'MANUAL' WHERE sent_at IS NOT NULL;
ALTER TABLE outreach_drafts ADD CONSTRAINT outreach_drafts_sent_via_complete CHECK ((sent_via IS NULL) = (sent_at IS NULL));
ALTER TABLE outreach_drafts ADD COLUMN bounced_at timestamptz;
ALTER TABLE outreach_drafts ADD CONSTRAINT outreach_drafts_bounce_after_send CHECK (bounced_at IS NULL OR sent_at IS NOT NULL);
CREATE INDEX idx_outreach_drafts_bounced ON outreach_drafts (recipient_hash, bounced_at) WHERE bounced_at IS NOT NULL;
