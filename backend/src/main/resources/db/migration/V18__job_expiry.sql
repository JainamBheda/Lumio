-- The date a source says a posting stops accepting applications (schema.org validThrough, Jobicy expiryDate).
ALTER TABLE jobs ADD COLUMN expires_at timestamptz;
CREATE INDEX idx_jobs_active_expiry ON jobs (expires_at) WHERE status = 'ACTIVE' AND expires_at IS NOT NULL;
