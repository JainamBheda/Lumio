-- Phase 6: more job providers, board discovery from the Common Crawl URL index, employer logos and Wikidata facts,
-- and monthly use of address finder providers. See docs/job-sources.md and docs/job-outreach.md.

-- Applicant tracking systems read without a key (SmartRecruiters, Workable, Recruitee, Personio, Workday) and job
-- search APIs that need the operator's key (Adzuna, Jooble). Every new source still starts unapproved.
ALTER TABLE job_sources DROP CONSTRAINT job_sources_provider_check;
ALTER TABLE job_sources ADD CONSTRAINT job_sources_provider_check
    CHECK (provider IN ('GREENHOUSE', 'LEVER', 'ASHBY', 'SMARTRECRUITERS', 'WORKABLE', 'RECRUITEE', 'PERSONIO',
                        'WORKDAY', 'JOBICY', 'REMOTE_OK', 'ADZUNA', 'JOOBLE', 'CAREERS_PAGE', 'USER_SUBMITTED'));

-- An operator-started search of the Common Crawl URL index for job boards with openings in India.
CREATE TABLE board_crawl_runs (
    id uuid PRIMARY KEY,
    requested_by varchar(254) NOT NULL,
    providers text[] NOT NULL,
    revalidate boolean NOT NULL DEFAULT false,
    status varchar(10) NOT NULL CHECK (status IN ('QUEUED', 'RUNNING', 'COMPLETED', 'FAILED')),
    index_id varchar(40),
    urls_read integer NOT NULL DEFAULT 0 CHECK (urls_read >= 0),
    boards_found integer NOT NULL DEFAULT 0 CHECK (boards_found >= 0),
    boards_checked integer NOT NULL DEFAULT 0 CHECK (boards_checked >= 0),
    sources_added integer NOT NULL DEFAULT 0 CHECK (sources_added >= 0),
    sources_disabled integer NOT NULL DEFAULT 0 CHECK (sources_disabled >= 0),
    notes text,
    error varchar(300),
    created_at timestamptz NOT NULL DEFAULT now(),
    started_at timestamptz,
    completed_at timestamptz
);
CREATE INDEX idx_board_crawl_runs_created ON board_crawl_runs (created_at DESC);
-- At most one run waiting or under way.
CREATE UNIQUE INDEX board_crawl_runs_one_active ON board_crawl_runs ((true)) WHERE status IN ('QUEUED', 'RUNNING');

-- Every board a run checked, so later runs don't read it again too soon.
CREATE TABLE board_crawl_candidates (
    provider varchar(24) NOT NULL,
    board_id varchar(180) NOT NULL,
    outcome varchar(10) NOT NULL CHECK (outcome IN ('ADDED', 'EXISTS', 'NO_INDIA', 'EMPTY', 'FAILED')),
    listings integer CHECK (listings >= 0),
    india_listings integer CHECK (india_listings >= 0),
    detail varchar(300),
    run_id uuid REFERENCES board_crawl_runs(id) ON DELETE SET NULL,
    checked_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (provider, board_id)
);
CREATE INDEX idx_board_crawl_candidates_run ON board_crawl_candidates (run_id);

-- Facts about an employer from Wikidata (CC0), matched only by its official website. Null when unknown.
ALTER TABLE companies ADD COLUMN wikidata_id varchar(20) CHECK (wikidata_id ~ '^Q[0-9]+$');
ALTER TABLE companies ADD COLUMN hq_location varchar(160);
ALTER TABLE companies ADD COLUMN hq_country varchar(80);
ALTER TABLE companies ADD COLUMN employee_count integer CHECK (employee_count > 0);
-- The "point in time" Wikidata gives for the employee count, when it gives one.
ALTER TABLE companies ADD COLUMN employee_count_as_of date;
-- When the logo and Wikidata were last looked up, found or not.
ALTER TABLE companies ADD COLUMN info_checked_at timestamptz;

-- An employer's icon, read from its own site. Never SVG; at most 256 KB.
CREATE TABLE company_logos (
    company_id uuid PRIMARY KEY REFERENCES companies(id) ON DELETE CASCADE,
    content_type varchar(40) NOT NULL
        CHECK (content_type IN ('image/png', 'image/jpeg', 'image/gif', 'image/webp', 'image/x-icon')),
    sha256 char(64) NOT NULL,
    bytes bytea NOT NULL CHECK (octet_length(bytes) BETWEEN 1 AND 262144),
    source_url text NOT NULL,
    fetched_at timestamptz NOT NULL DEFAULT now()
);

-- Calls made to each address finder provider per calendar month (UTC), to stay within its quota.
CREATE TABLE email_finder_usage (
    provider varchar(40) NOT NULL,
    month date NOT NULL CHECK (extract(day FROM month) = 1),
    calls integer NOT NULL DEFAULT 0 CHECK (calls >= 0),
    PRIMARY KEY (provider, month)
);

-- When a provider was last asked about an employer, so one employer costs at most one call a month. No addresses.
CREATE TABLE email_finder_checks (
    company_id uuid PRIMARY KEY REFERENCES companies(id) ON DELETE CASCADE,
    provider varchar(40) NOT NULL,
    outcome varchar(8) NOT NULL CHECK (outcome IN ('FOUND', 'NONE', 'FAILED')),
    checked_at timestamptz NOT NULL DEFAULT now()
);

-- Emails chosen in one click share queued_at (now() is the transaction's time). seq keeps the order they were chosen
-- in, so they go out in that order instead of in random id order.
ALTER TABLE email_sends ADD COLUMN seq bigint GENERATED ALWAYS AS IDENTITY;
