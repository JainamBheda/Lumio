ALTER TABLE companies ADD COLUMN website text;
ALTER TABLE companies ADD COLUMN industry varchar(120);

ALTER TABLE job_sources ADD COLUMN careers_url text;
ALTER TABLE job_sources ADD COLUMN india_only boolean NOT NULL DEFAULT false;
ALTER TABLE job_sources ADD COLUMN policy_status varchar(12) NOT NULL DEFAULT 'PENDING'
    CHECK (policy_status IN ('PENDING', 'APPROVED', 'REJECTED'));
ALTER TABLE job_sources ADD COLUMN policy_note varchar(2000);
ALTER TABLE job_sources ADD COLUMN terms_reviewed_at timestamptz;
ALTER TABLE job_sources ADD COLUMN permitted_fields varchar(500);
ALTER TABLE job_sources ADD COLUMN requests_per_minute integer NOT NULL DEFAULT 30
    CHECK (requests_per_minute BETWEEN 1 AND 600);
ALTER TABLE job_sources ADD COLUMN verification_status varchar(12) NOT NULL DEFAULT 'PENDING'
    CHECK (verification_status IN ('PENDING', 'VERIFIED', 'FAILED'));
ALTER TABLE job_sources ADD COLUMN last_verified_at timestamptz;
ALTER TABLE job_sources ADD COLUMN last_verified_count integer;
UPDATE job_sources SET policy_status = 'APPROVED' WHERE terms_reviewed;

ALTER TABLE jobs ADD COLUMN compensation varchar(300);

ALTER TABLE ingestion_runs ADD COLUMN closed integer NOT NULL DEFAULT 0;
ALTER TABLE ingestion_runs ADD COLUMN rate_limit_responses integer NOT NULL DEFAULT 0;

CREATE TABLE job_source_audit (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    source_id uuid NOT NULL REFERENCES job_sources(id) ON DELETE CASCADE,
    actor varchar(254) NOT NULL,
    action varchar(40) NOT NULL,
    detail varchar(1000),
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX idx_job_source_audit_source ON job_source_audit(source_id, created_at DESC);

CREATE TABLE job_status_history (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    job_id uuid NOT NULL REFERENCES jobs(id) ON DELETE CASCADE,
    status varchar(24) NOT NULL,
    changed_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX idx_job_status_history_job ON job_status_history(job_id, changed_at);
INSERT INTO job_status_history(job_id, status, changed_at) SELECT id, status, first_seen_at FROM jobs;

CREATE FUNCTION record_job_status() RETURNS trigger AS $$
BEGIN
    IF TG_OP = 'INSERT' OR NEW.status IS DISTINCT FROM OLD.status THEN
        INSERT INTO job_status_history(job_id, status, changed_at) VALUES (NEW.id, NEW.status, clock_timestamp());
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER jobs_record_status AFTER INSERT OR UPDATE OF status ON jobs
    FOR EACH ROW EXECUTE FUNCTION record_job_status();

CREATE TABLE job_skills (
    job_id uuid NOT NULL REFERENCES jobs(id) ON DELETE CASCADE,
    skill varchar(80) NOT NULL,
    importance varchar(12) NOT NULL CHECK (importance IN ('REQUIRED', 'PREFERRED', 'MENTIONED')),
    evidence varchar(300),
    PRIMARY KEY (job_id, skill)
);
