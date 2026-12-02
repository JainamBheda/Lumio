ALTER TABLE job_sources ADD COLUMN ingestion_interval_seconds integer NOT NULL DEFAULT 21600 CHECK (ingestion_interval_seconds BETWEEN 60 AND 604800);

CREATE TABLE ingestion_runs (
    id uuid PRIMARY KEY,
    source_id uuid NOT NULL REFERENCES job_sources(id),
    source_name varchar(220) NOT NULL,
    trigger_type varchar(16) NOT NULL CHECK (trigger_type IN ('SCHEDULED','MANUAL','RETRY')),
    status varchar(24) NOT NULL CHECK (status IN ('QUEUED','RUNNING','COMPLETED','PARTIAL_SUCCESS','FAILED','CANCELLED')),
    started_at timestamptz,
    completed_at timestamptz,
    duration_ms bigint,
    discovered integer NOT NULL DEFAULT 0,
    processed integer NOT NULL DEFAULT 0,
    created integer NOT NULL DEFAULT 0,
    updated integer NOT NULL DEFAULT 0,
    skipped integer NOT NULL DEFAULT 0,
    failed integer NOT NULL DEFAULT 0,
    retry_count integer NOT NULL DEFAULT 0,
    max_retries integer NOT NULL DEFAULT 3,
    next_retry_at timestamptz,
    retry_claimed boolean NOT NULL DEFAULT false,
    error_summary varchar(500),
    failure_details text,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX idx_ingestion_runs_source_created ON ingestion_runs(source_id, created_at DESC);
CREATE INDEX idx_ingestion_runs_status_created ON ingestion_runs(status, created_at DESC);
CREATE INDEX idx_ingestion_runs_retry ON ingestion_runs(next_retry_at) WHERE status='FAILED';

CREATE TABLE ingestion_source_locks (
    source_id uuid PRIMARY KEY REFERENCES job_sources(id) ON DELETE CASCADE,
    run_id uuid NOT NULL REFERENCES ingestion_runs(id) ON DELETE CASCADE,
    locked_until timestamptz NOT NULL
);
