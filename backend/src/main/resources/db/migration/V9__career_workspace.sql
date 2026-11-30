CREATE TABLE companies (
    id uuid PRIMARY KEY,
    name varchar(200) NOT NULL,
    normalized_name varchar(220) NOT NULL UNIQUE,
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE job_sources (
    id uuid PRIMARY KEY,
    company_id uuid NOT NULL REFERENCES companies(id) ON DELETE CASCADE,
    provider varchar(24) NOT NULL CHECK (provider IN ('GREENHOUSE', 'LEVER', 'ASHBY')),
    board_id varchar(180) NOT NULL,
    terms_reviewed boolean NOT NULL DEFAULT false,
    enabled boolean NOT NULL DEFAULT true,
    last_synced_at timestamptz,
    last_error varchar(300),
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE(provider, board_id)
);

CREATE TABLE jobs (
    id uuid PRIMARY KEY,
    company_id uuid NOT NULL REFERENCES companies(id),
    source_id uuid NOT NULL REFERENCES job_sources(id),
    external_id varchar(240) NOT NULL,
    title varchar(240) NOT NULL,
    location varchar(240),
    work_mode varchar(24) NOT NULL DEFAULT 'UNKNOWN',
    employment_type varchar(32) NOT NULL DEFAULT 'UNKNOWN',
    description text NOT NULL DEFAULT '',
    apply_url text NOT NULL,
    source_url text NOT NULL,
    published_at timestamptz,
    first_seen_at timestamptz NOT NULL DEFAULT now(),
    last_verified_at timestamptz NOT NULL DEFAULT now(),
    status varchar(24) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'CLOSED')),
    UNIQUE(source_id, external_id)
);
CREATE INDEX idx_jobs_active_title ON jobs(status, lower(title));
CREATE INDEX idx_jobs_freshness ON jobs(status, last_verified_at DESC);
CREATE INDEX idx_jobs_company ON jobs(company_id);

CREATE TABLE saved_jobs (
    user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    job_id uuid NOT NULL REFERENCES jobs(id) ON DELETE CASCADE,
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY(user_id, job_id)
);

CREATE TABLE applications (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    job_id uuid NOT NULL REFERENCES jobs(id),
    stage varchar(24) NOT NULL CHECK (stage IN ('SAVED', 'APPLIED', 'INTERVIEW', 'OFFER', 'REJECTED', 'WITHDRAWN')),
    applied_at timestamptz,
    notes varchar(4000),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE(user_id, job_id)
);
CREATE INDEX idx_applications_owner_updated ON applications(user_id, updated_at DESC);

CREATE TABLE application_events (
    id uuid PRIMARY KEY,
    application_id uuid NOT NULL REFERENCES applications(id) ON DELETE CASCADE,
    from_stage varchar(24),
    to_stage varchar(24) NOT NULL,
    note varchar(1000),
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX idx_application_events_history ON application_events(application_id, created_at);

CREATE TABLE outreach_drafts (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    job_id uuid NOT NULL REFERENCES jobs(id),
    draft_type varchar(24) NOT NULL CHECK (draft_type IN ('EMAIL', 'COVER_LETTER', 'REFERRAL_REQUEST')),
    content text NOT NULL,
    ai_consent_at timestamptz NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX idx_outreach_drafts_owner ON outreach_drafts(user_id, updated_at DESC);
