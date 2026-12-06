-- Company careers pages read through their schema.org JobPosting data. The board identifier is the page URL.
ALTER TABLE job_sources DROP CONSTRAINT job_sources_provider_check;
ALTER TABLE job_sources ADD CONSTRAINT job_sources_provider_check
    CHECK (provider IN ('GREENHOUSE', 'LEVER', 'ASHBY', 'JOBICY', 'REMOTE_OK', 'CAREERS_PAGE', 'USER_SUBMITTED'));
