-- Full-text search and requirement filters for job discovery.
ALTER TABLE jobs ADD COLUMN search_vector tsvector GENERATED ALWAYS AS (
    setweight(to_tsvector('english'::regconfig, title), 'A') ||
    setweight(to_tsvector('english'::regconfig, left(description, 100000)), 'B')) STORED;
ALTER TABLE jobs ADD COLUMN min_experience_years integer;
ALTER TABLE jobs ADD COLUMN graduation_years integer[];
ALTER TABLE jobs ADD COLUMN graduation_from integer;
ALTER TABLE jobs ADD COLUMN requirements_version varchar(24);
CREATE INDEX idx_jobs_search_vector ON jobs USING gin(search_vector);
CREATE INDEX idx_jobs_visible_posted ON jobs ((coalesce(published_at, first_seen_at)) DESC)
    WHERE status = 'ACTIVE' AND deduplication_status = 'CONFIRMED';

CREATE TABLE readiness_rubrics (
    version varchar(24) PRIMARY KEY,
    weights jsonb NOT NULL CHECK (jsonb_typeof(weights) = 'object'),
    created_at timestamptz NOT NULL DEFAULT now()
);
INSERT INTO readiness_rubrics(version, weights) VALUES ('readiness-v1',
    '{"parseability": 20, "skills": 25, "evidence": 20, "keywords": 15, "education": 10, "writing": 10}');

CREATE TABLE readiness_dismissals (
    user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    item_key varchar(80) NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, item_key)
);

CREATE TABLE reminder_preferences (
    user_id uuid PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    in_app_enabled boolean NOT NULL DEFAULT true,
    updated_at timestamptz NOT NULL DEFAULT now()
);

-- One notification per reminder and due time, so a repeated poll cannot duplicate it.
CREATE TABLE reminder_notifications (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    reminder_id uuid NOT NULL REFERENCES application_reminders(id) ON DELETE CASCADE,
    due_at timestamptz NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    read_at timestamptz,
    UNIQUE (reminder_id, due_at)
);
CREATE INDEX idx_reminder_notifications_unread ON reminder_notifications(user_id, created_at DESC) WHERE read_at IS NULL;
