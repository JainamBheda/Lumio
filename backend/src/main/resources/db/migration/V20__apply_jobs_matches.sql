-- Each listing is analysed once and the result kept, so matching never re-reads its text per candidate.
ALTER TABLE jobs ADD COLUMN analysis jsonb;
ALTER TABLE jobs ADD COLUMN analysis_hash varchar(64);
-- When the analysis last changed: candidates' matches are refreshed for listings analysed after their last run.
ALTER TABLE jobs ADD COLUMN analyzed_at timestamptz;
ALTER TABLE jobs ADD COLUMN max_experience_years integer;
ALTER TABLE jobs ADD COLUMN seniority varchar(16)
    CHECK (seniority IS NULL OR seniority IN ('INTERN', 'ENTRY', 'JUNIOR', 'MID', 'SENIOR'));
ALTER TABLE jobs ADD COLUMN role_family varchar(24);
CREATE INDEX idx_jobs_analyzed_at ON jobs (analyzed_at) WHERE status = 'ACTIVE';

-- Durable background work, claimed with FOR UPDATE SKIP LOCKED. Finished tasks are deleted.
CREATE TABLE background_tasks (
    id uuid PRIMARY KEY,
    kind varchar(40) NOT NULL,
    dedupe_key varchar(160) NOT NULL,
    payload jsonb NOT NULL DEFAULT '{}'::jsonb,
    status varchar(12) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'RUNNING', 'FAILED')),
    run_after timestamptz NOT NULL DEFAULT now(),
    attempts integer NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    max_attempts integer NOT NULL DEFAULT 5 CHECK (max_attempts > 0),
    locked_until timestamptz,
    last_error varchar(300),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);
-- One waiting task per key: asking again while it waits changes nothing.
CREATE UNIQUE INDEX uq_background_tasks_pending ON background_tasks (kind, dedupe_key) WHERE status = 'PENDING';
CREATE INDEX idx_background_tasks_due ON background_tasks (kind, run_after) WHERE status = 'PENDING';
CREATE INDEX idx_background_tasks_leases ON background_tasks (locked_until) WHERE status = 'RUNNING';
CREATE TRIGGER background_tasks_set_updated_at BEFORE UPDATE ON background_tasks
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

-- A candidate's Matches tab: listings scored Fair or better and within their target titles, best first.
-- summary holds the card's title, experience and skills signals and the matched and missing skills.
CREATE TABLE job_matches (
    user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    job_id uuid NOT NULL REFERENCES jobs(id) ON DELETE CASCADE,
    score smallint NOT NULL CHECK (score BETWEEN 0 AND 100),
    label varchar(8) NOT NULL CHECK (label IN ('STRONG', 'GOOD', 'FAIR')),
    eligibility varchar(24) NOT NULL,
    summary jsonb NOT NULL DEFAULT '{}'::jsonb,
    score_version varchar(16) NOT NULL,
    computed_at timestamptz NOT NULL,
    PRIMARY KEY (user_id, job_id)
);
CREATE INDEX idx_job_matches_ranked ON job_matches (user_id, score DESC, job_id);
CREATE INDEX idx_job_matches_job ON job_matches (job_id);

-- What the stored matches were computed from, so a changed profile or scorer triggers a full refresh.
-- computed_at is the last full refresh; refreshed_at the last refresh of either kind.
CREATE TABLE job_match_state (
    user_id uuid PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    profile_hash varchar(64) NOT NULL,
    score_version varchar(16) NOT NULL,
    computed_at timestamptz NOT NULL,
    refreshed_at timestamptz NOT NULL,
    viewed_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX idx_job_match_state_viewed ON job_match_state (viewed_at);

CREATE TABLE hidden_jobs (
    user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    job_id uuid NOT NULL REFERENCES jobs(id) ON DELETE CASCADE,
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, job_id)
);
CREATE INDEX idx_hidden_jobs_recent ON hidden_jobs (user_id, created_at DESC);
CREATE INDEX idx_saved_jobs_recent ON saved_jobs (user_id, created_at DESC);

ALTER TABLE candidate_profiles ADD COLUMN checklist_dismissed_at timestamptz;
