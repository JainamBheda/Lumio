-- New matches by email, only for candidates who turned it on. OFF keeps the row, so old stop links still work.
-- The stop token can only turn alerts off, and every email carries it, so it is kept as it is. See docs/job-alerts.md.
CREATE TABLE job_alerts (
    user_id uuid PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    frequency varchar(8) NOT NULL CHECK (frequency IN ('OFF', 'DAILY', 'WEEKLY')),
    stop_token varchar(64) NOT NULL UNIQUE CHECK (stop_token ~ '^ja1\.[A-Za-z0-9_-]{43}$'),
    next_at timestamptz,
    searched_at timestamptz,
    sent_at timestamptz,
    failures smallint NOT NULL DEFAULT 0 CHECK (failures >= 0),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT chk_job_alerts_next CHECK ((frequency = 'OFF') = (next_at IS NULL))
);
CREATE INDEX idx_job_alerts_due ON job_alerts (next_at) WHERE next_at IS NOT NULL;

-- Listings already emailed to a candidate, so none is sent twice. Deleted after 30 days.
CREATE TABLE job_alert_items (
    user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    job_id uuid NOT NULL REFERENCES jobs(id) ON DELETE CASCADE,
    sent_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, job_id)
);
CREATE INDEX idx_job_alert_items_job ON job_alert_items (job_id);
CREATE INDEX idx_job_alert_items_sent ON job_alert_items (sent_at);
