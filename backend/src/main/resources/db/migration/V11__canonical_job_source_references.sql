ALTER TABLE jobs ADD COLUMN normalized_title varchar(240);
ALTER TABLE jobs ADD COLUMN normalized_company varchar(220);
ALTER TABLE jobs ADD COLUMN normalized_location varchar(240);
ALTER TABLE jobs ADD COLUMN normalized_description text;
ALTER TABLE jobs ADD COLUMN canonical_url text;
ALTER TABLE jobs ADD COLUMN content_fingerprint varchar(64);
ALTER TABLE jobs ADD COLUMN deduplication_status varchar(24) NOT NULL DEFAULT 'CONFIRMED'
    CHECK (deduplication_status IN ('CONFIRMED', 'NEEDS_REVIEW'));

UPDATE jobs j SET
    normalized_title = lower(regexp_replace(trim(j.title), '\s+', ' ', 'g')),
    normalized_company = lower(trim(regexp_replace(regexp_replace(replace(c.normalized_name, '&', ' and '), '[^[:alnum:]]+', ' ', 'g'), '\s+(incorporated|inc|corporation|corp|limited|ltd|llc|private limited|pvt ltd)$', '', 'i'))),
    normalized_location = lower(regexp_replace(trim(coalesce(j.location, '')), '\s+', ' ', 'g')),
    normalized_description = lower(regexp_replace(trim(coalesce(j.description, '')), '\s+', ' ', 'g'))
FROM companies c WHERE c.id = j.company_id;

ALTER TABLE jobs ALTER COLUMN normalized_title SET NOT NULL;
ALTER TABLE jobs ALTER COLUMN normalized_company SET NOT NULL;
ALTER TABLE jobs ALTER COLUMN normalized_location SET NOT NULL;
ALTER TABLE jobs ALTER COLUMN normalized_description SET NOT NULL;
CREATE INDEX idx_jobs_dedup_title ON jobs(normalized_title, status);
CREATE INDEX idx_jobs_dedup_fingerprint ON jobs(content_fingerprint) WHERE content_fingerprint IS NOT NULL;

CREATE TABLE job_source_references (
    id uuid PRIMARY KEY,
    job_id uuid NOT NULL REFERENCES jobs(id) ON DELETE CASCADE,
    source_id uuid NOT NULL REFERENCES job_sources(id) ON DELETE CASCADE,
    external_id varchar(240) NOT NULL,
    original_url text NOT NULL,
    canonical_url text,
    published_at timestamptz,
    first_seen_at timestamptz NOT NULL,
    last_verified_at timestamptz NOT NULL,
    status varchar(16) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'CLOSED')),
    UNIQUE(source_id, external_id)
);
INSERT INTO job_source_references(id, job_id, source_id, external_id, original_url, published_at, first_seen_at, last_verified_at, status)
SELECT gen_random_uuid(), id, source_id, external_id, source_url, published_at, first_seen_at, last_verified_at,
       CASE WHEN status = 'CLOSED' THEN 'CLOSED' ELSE 'ACTIVE' END
FROM jobs;
CREATE INDEX idx_job_source_refs_job ON job_source_references(job_id, status);
CREATE INDEX idx_job_source_refs_canonical_url ON job_source_references(canonical_url) WHERE canonical_url IS NOT NULL;
