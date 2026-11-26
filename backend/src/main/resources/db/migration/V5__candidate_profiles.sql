CREATE TABLE candidate_profiles (
    user_id uuid PRIMARY KEY,
    full_name varchar(120),
    graduation_year integer,
    degree varchar(120),
    field_of_study varchar(120),
    institution varchar(160),
    location varchar(160),
    target_roles text[] NOT NULL DEFAULT '{}',
    employment_types text[] NOT NULL DEFAULT '{}',
    experience_band varchar(32),
    preferred_work_modes text[] NOT NULL DEFAULT '{}',
    saved_step integer NOT NULL DEFAULT 0 CHECK (saved_step BETWEEN 0 AND 2),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT fk_candidate_profiles_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
);

CREATE TRIGGER candidate_profiles_set_updated_at
    BEFORE UPDATE ON candidate_profiles
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();
