-- Outreach: more draft types, drafts without AI, versions and subjects.
ALTER TABLE outreach_drafts DROP CONSTRAINT outreach_drafts_draft_type_check;
ALTER TABLE outreach_drafts ADD CONSTRAINT outreach_drafts_draft_type_check
    CHECK (draft_type IN ('EMAIL', 'COVER_LETTER', 'REFERRAL_REQUEST', 'LINKEDIN_NOTE', 'FOLLOW_UP'));
ALTER TABLE outreach_drafts ALTER COLUMN ai_consent_at DROP NOT NULL;
ALTER TABLE outreach_drafts ADD COLUMN subject varchar(200);
ALTER TABLE outreach_drafts ADD COLUMN generator varchar(12) NOT NULL DEFAULT 'AI' CHECK (generator IN ('AI', 'TEMPLATE'));
ALTER TABLE outreach_drafts ADD COLUMN version integer NOT NULL DEFAULT 1;

-- AI usage keeps every attempt, including failed and rejected ones.
ALTER TABLE ai_usage ADD COLUMN status varchar(12) NOT NULL DEFAULT 'COMPLETED'
    CHECK (status IN ('RESERVED', 'COMPLETED', 'FAILED', 'REJECTED'));
CREATE INDEX idx_ai_usage_created ON ai_usage(created_at);

-- Contact provenance and reports.
ALTER TABLE public_hiring_contacts ADD COLUMN evidence_note varchar(500);
CREATE TABLE contact_reports (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    contact_id uuid REFERENCES public_hiring_contacts(id) ON DELETE SET NULL,
    user_id uuid REFERENCES users(id) ON DELETE SET NULL,
    reason varchar(16) NOT NULL CHECK (reason IN ('WRONG', 'OUTDATED', 'REMOVAL', 'OTHER')),
    note varchar(500),
    status varchar(12) NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'REMOVED', 'DISMISSED')),
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX idx_contact_reports_open ON contact_reports(created_at) WHERE status = 'OPEN';

CREATE TABLE job_reports (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    job_id uuid NOT NULL REFERENCES jobs(id) ON DELETE CASCADE,
    user_id uuid REFERENCES users(id) ON DELETE SET NULL,
    reason varchar(16) NOT NULL CHECK (reason IN ('EXPIRED', 'DUPLICATE', 'FRAUD', 'INACCURATE')),
    note varchar(500),
    status varchar(12) NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'REMOVED', 'DISMISSED')),
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (job_id, user_id, reason)
);
CREATE INDEX idx_job_reports_open ON job_reports(created_at) WHERE status = 'OPEN';

-- Product analytics: an event name and when. No content, no free text.
CREATE TABLE product_events (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id uuid REFERENCES users(id) ON DELETE CASCADE,
    name varchar(40) NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX idx_product_events_name_time ON product_events(name, created_at);
