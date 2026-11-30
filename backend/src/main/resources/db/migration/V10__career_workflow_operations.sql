ALTER TABLE job_sources DROP CONSTRAINT job_sources_provider_check;
ALTER TABLE job_sources ADD CONSTRAINT job_sources_provider_check
    CHECK (provider IN ('GREENHOUSE', 'LEVER', 'ASHBY', 'USER_SUBMITTED'));
ALTER TABLE job_sources ADD COLUMN owner_user_id uuid REFERENCES users(id) ON DELETE CASCADE;
ALTER TABLE job_sources ADD CONSTRAINT job_sources_owner_provider_check
    CHECK ((provider = 'USER_SUBMITTED') = (owner_user_id IS NOT NULL));
ALTER TABLE jobs ADD COLUMN owner_user_id uuid REFERENCES users(id) ON DELETE CASCADE;
CREATE INDEX idx_jobs_owner_freshness ON jobs(owner_user_id, status, last_verified_at DESC);

ALTER TABLE applications DROP CONSTRAINT applications_stage_check;
ALTER TABLE applications ADD CONSTRAINT applications_stage_check
    CHECK (stage IN ('SAVED', 'PREPARING', 'APPLIED', 'ASSESSMENT', 'INTERVIEW', 'OFFER', 'REJECTED', 'WITHDRAWN', 'CLOSED_NO_RESPONSE'));

CREATE TABLE application_reminders (
    id uuid PRIMARY KEY,
    application_id uuid NOT NULL REFERENCES applications(id) ON DELETE CASCADE,
    user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    due_at timestamptz NOT NULL,
    timezone varchar(80) NOT NULL,
    status varchar(16) NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'SNOOZED', 'COMPLETED')),
    snoozed_until timestamptz,
    completed_at timestamptz,
    note varchar(500),
    created_at timestamptz NOT NULL DEFAULT now(),
    CHECK ((status = 'SNOOZED') = (snoozed_until IS NOT NULL)),
    CHECK ((status = 'COMPLETED') = (completed_at IS NOT NULL))
);
CREATE INDEX idx_reminders_due ON application_reminders(user_id, status, due_at);

CREATE TABLE public_hiring_contacts (
    id uuid PRIMARY KEY,
    company_id uuid NOT NULL REFERENCES companies(id) ON DELETE CASCADE,
    display_name varchar(160),
    role varchar(160),
    public_email varchar(254),
    public_profile_url text,
    source_url text NOT NULL,
    confidence numeric(4,3) NOT NULL CHECK (confidence >= 0 AND confidence <= 1),
    verified_at timestamptz,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CHECK (display_name IS NOT NULL OR role IS NOT NULL OR public_email IS NOT NULL OR public_profile_url IS NOT NULL)
);
CREATE INDEX idx_contacts_company_verified ON public_hiring_contacts(company_id, verified_at DESC);

CREATE TABLE candidate_feedback (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    job_id uuid REFERENCES jobs(id) ON DELETE SET NULL,
    category varchar(24) NOT NULL CHECK (category IN ('MATCH_QUALITY', 'JOB_FRESHNESS', 'GENERAL')),
    rating integer NOT NULL CHECK (rating BETWEEN 1 AND 5),
    comment varchar(1000),
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX idx_feedback_user_created ON candidate_feedback(user_id, created_at DESC);

CREATE TABLE ai_usage (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    provider varchar(32) NOT NULL,
    model varchar(120) NOT NULL,
    feature varchar(40) NOT NULL,
    prompt_version varchar(80) NOT NULL,
    input_tokens integer NOT NULL DEFAULT 0 CHECK (input_tokens >= 0),
    output_tokens integer NOT NULL DEFAULT 0 CHECK (output_tokens >= 0),
    estimated_cost numeric(12,6) NOT NULL DEFAULT 0 CHECK (estimated_cost >= 0),
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX idx_ai_usage_owner_created ON ai_usage(user_id, created_at DESC);
ALTER TABLE outreach_drafts ADD COLUMN ai_model varchar(120) NOT NULL DEFAULT 'unknown';
ALTER TABLE outreach_drafts ADD COLUMN prompt_version varchar(80) NOT NULL DEFAULT 'outreach-v1';
