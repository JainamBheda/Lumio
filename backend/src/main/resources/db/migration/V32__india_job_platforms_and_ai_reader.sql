-- Hiring platforms many Indian employers use, and careers pages read with AI. See docs/job-sources.md.

-- Keka, Zoho Recruit and Oracle Recruiting careers sites. Every new source still starts unapproved.
ALTER TABLE job_sources DROP CONSTRAINT job_sources_provider_check;
ALTER TABLE job_sources ADD CONSTRAINT job_sources_provider_check
    CHECK (provider IN ('GREENHOUSE', 'LEVER', 'ASHBY', 'SMARTRECRUITERS', 'WORKABLE', 'RECRUITEE', 'PERSONIO',
                        'WORKDAY', 'KEKA', 'ZOHO_RECRUIT', 'ORACLE', 'JOBICY', 'REMOTE_OK', 'ADZUNA', 'JOOBLE',
                        'CAREERS_PAGE', 'USER_SUBMITTED'));

-- What the model decided about a page on an employer's site that publishes no structured job data. Each page is asked
-- about once; the title and place are kept only when the page itself says them. No candidate data.
CREATE TABLE careers_page_readings (
    page_url varchar(2000) PRIMARY KEY,
    opening boolean NOT NULL,
    title varchar(240),
    location varchar(240),
    model varchar(120) NOT NULL,
    read_at timestamptz NOT NULL DEFAULT now(),
    CHECK (NOT opening OR (title IS NOT NULL AND location IS NOT NULL))
);

-- Reading public careers pages is nobody's personal use of AI, so it has no user and a limit of its own.
ALTER TABLE ai_usage ALTER COLUMN user_id DROP NOT NULL;
