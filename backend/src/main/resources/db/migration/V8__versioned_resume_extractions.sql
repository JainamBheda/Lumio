ALTER TABLE resumes
    ADD CONSTRAINT uq_resumes_id_owner_object UNIQUE (id, user_id, object_key);

ALTER TABLE candidate_profiles
    ADD COLUMN verified_resume_facts jsonb NOT NULL DEFAULT '{}'::jsonb
        CHECK (jsonb_typeof(verified_resume_facts) = 'object');

CREATE TABLE resume_extractions (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    resume_id uuid NOT NULL UNIQUE,
    owner_id uuid NOT NULL,
    source_object_key varchar(64) NOT NULL,
    schema_version varchar(16) NOT NULL,
    extraction_status varchar(24) NOT NULL CHECK (extraction_status IN ('COMPLETED', 'NEEDS_MANUAL_REVIEW', 'FAILED')),
    review_status varchar(24) NOT NULL CHECK (review_status IN ('PENDING_REVIEW', 'IN_REVIEW', 'CONFIRMED', 'NEEDS_MANUAL_REVIEW')),
    extracted_data jsonb NOT NULL CHECK (jsonb_typeof(extracted_data) = 'object'),
    review_data jsonb NOT NULL CHECK (jsonb_typeof(review_data) = 'object'),
    confirmed_data jsonb CHECK (confirmed_data IS NULL OR jsonb_typeof(confirmed_data) = 'object'),
    error_code varchar(40),
    confirmed_at timestamptz,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT fk_resume_extractions_active_source FOREIGN KEY (resume_id, owner_id, source_object_key)
        REFERENCES resumes (id, user_id, object_key) ON DELETE CASCADE,
    CONSTRAINT ck_resume_extractions_confirmed CHECK ((review_status = 'CONFIRMED') = (confirmed_at IS NOT NULL))
);

CREATE INDEX idx_resume_extractions_owner ON resume_extractions (owner_id, updated_at DESC);

CREATE TRIGGER resume_extractions_set_updated_at
    BEFORE UPDATE ON resume_extractions
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();
