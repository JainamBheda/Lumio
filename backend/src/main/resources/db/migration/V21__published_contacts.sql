-- Published hiring contacts: addresses an employer publishes itself, found in its job posts or on its own site,
-- plus operator-checked ones. Nothing is guessed. See docs/job-outreach.md.

-- The employer's own web domain, and how Lumio learned it.
ALTER TABLE companies ADD COLUMN domain varchar(253);
ALTER TABLE companies ADD COLUMN domain_source varchar(16)
    CHECK (domain_source IN ('OPERATOR', 'WEBSITE', 'CAREERS_PAGE', 'APPLY_URL', 'POSTING_EMAIL'));
ALTER TABLE companies ADD CONSTRAINT companies_domain_with_source CHECK ((domain IS NULL) = (domain_source IS NULL));

-- Addresses that must never be returned or emailed again, kept only as a SHA-256 of the lower-cased address.
CREATE TABLE suppression_list (
    email_hash char(64) PRIMARY KEY,
    reason varchar(12) NOT NULL CHECK (reason IN ('OPTED_OUT', 'BOUNCED', 'COMPLAINT', 'REMOVAL')),
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE company_contacts (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    company_id uuid NOT NULL REFERENCES companies(id) ON DELETE CASCADE,
    -- Set when the address came from a listing a candidate added privately: only that candidate sees it.
    owner_user_id uuid REFERENCES users(id) ON DELETE CASCADE,
    -- The posting it was found in (JOB_POSTING only).
    job_id uuid REFERENCES jobs(id) ON DELETE CASCADE,
    -- The operator record it mirrors (OPERATOR only); removing that record removes this row.
    operator_contact_id uuid REFERENCES public_hiring_contacts(id) ON DELETE CASCADE,
    email varchar(254) NOT NULL,
    email_hash char(64) NOT NULL,
    name varchar(160),
    role varchar(160),
    contact_type varchar(16) NOT NULL
        CHECK (contact_type IN ('RECRUITER', 'HIRING_MANAGER', 'EMPLOYEE', 'GENERIC_INBOX', 'GENERAL_INBOX')),
    source varchar(12) NOT NULL CHECK (source IN ('JOB_POSTING', 'COMPANY_SITE', 'OPERATOR')),
    source_url text NOT NULL,
    evidence varchar(300),
    confidence numeric(4,3) NOT NULL CHECK (confidence >= 0 AND confidence <= 1),
    verification_status varchar(16) NOT NULL
        CHECK (verification_status IN ('PUBLISHED', 'OPERATOR_CHECKED', 'NO_MX', 'UNDELIVERABLE')),
    flags text[] NOT NULL DEFAULT '{}',
    checked_at timestamptz NOT NULL DEFAULT now(),
    discovered_at timestamptz NOT NULL DEFAULT now(),
    CHECK ((source = 'JOB_POSTING') = (job_id IS NOT NULL)),
    CHECK ((source = 'OPERATOR') = (operator_contact_id IS NOT NULL)),
    CHECK (email = lower(email)),
    UNIQUE NULLS NOT DISTINCT (company_id, owner_user_id, source, job_id, email_hash)
);
CREATE INDEX idx_company_contacts_company ON company_contacts (company_id, checked_at DESC);
CREATE INDEX idx_company_contacts_hash ON company_contacts (email_hash);
CREATE INDEX idx_company_contacts_job ON company_contacts (job_id) WHERE job_id IS NOT NULL;
CREATE INDEX idx_company_contacts_owner ON company_contacts (owner_user_id) WHERE owner_user_id IS NOT NULL;

-- Whether a mail domain can receive mail (MX, or an address record without MX). NULL when the lookup failed.
CREATE TABLE email_domains (
    domain varchar(253) PRIMARY KEY,
    accepts_mail boolean,
    disposable boolean NOT NULL DEFAULT false,
    checked_at timestamptz NOT NULL DEFAULT now()
);

-- The last time each employer's own site was read for contacts, so it isn't read again too soon.
CREATE TABLE contact_site_checks (
    company_id uuid PRIMARY KEY REFERENCES companies(id) ON DELETE CASCADE,
    domain varchar(253) NOT NULL,
    outcome varchar(8) NOT NULL CHECK (outcome IN ('FOUND', 'NONE', 'BLOCKED', 'FAILED')),
    pages_read integer NOT NULL CHECK (pages_read >= 0),
    checked_at timestamptz NOT NULL DEFAULT now()
);

-- One row per discovery, for the admin trace and hit rates. Steps hold counts and reasons, never addresses.
CREATE TABLE contact_discovery_runs (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    company_id uuid NOT NULL REFERENCES companies(id) ON DELETE CASCADE,
    job_id uuid REFERENCES jobs(id) ON DELETE SET NULL,
    trigger varchar(8) NOT NULL CHECK (trigger IN ('ADMIN', 'TASK')),
    outcome varchar(12) NOT NULL CHECK (outcome IN ('FOUND', 'GENERIC', 'NEEDS_USER')),
    best_contact_id uuid REFERENCES company_contacts(id) ON DELETE SET NULL,
    steps jsonb NOT NULL,
    duration_ms integer NOT NULL CHECK (duration_ms >= 0),
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX idx_contact_discovery_runs_created ON contact_discovery_runs (created_at);
CREATE INDEX idx_contact_discovery_runs_company ON contact_discovery_runs (company_id, created_at DESC);

-- Opt-out links requested by address, to limit how often one address can be sent a link. Kept for a day.
CREATE TABLE opt_out_requests (
    email_hash char(64) NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX idx_opt_out_requests_hash ON opt_out_requests (email_hash, created_at);
