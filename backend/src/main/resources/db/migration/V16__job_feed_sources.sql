-- Multi-employer job feeds. Each listing names its employer; the source's company is the feed operator.
ALTER TABLE job_sources DROP CONSTRAINT job_sources_provider_check;
ALTER TABLE job_sources ADD CONSTRAINT job_sources_provider_check
    CHECK (provider IN ('GREENHOUSE', 'LEVER', 'ASHBY', 'JOBICY', 'REMOTE_OK', 'USER_SUBMITTED'));
