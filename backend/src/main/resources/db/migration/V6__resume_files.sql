CREATE TABLE resumes (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id uuid NOT NULL UNIQUE,
    original_filename varchar(180) NOT NULL,
    object_key varchar(64) NOT NULL UNIQUE,
    file_extension varchar(5) NOT NULL CHECK (file_extension IN ('pdf', 'docx')),
    mime_type varchar(120) NOT NULL CHECK (mime_type IN (
        'application/pdf',
        'application/vnd.openxmlformats-officedocument.wordprocessingml.document'
    )),
    file_size bigint NOT NULL CHECK (file_size BETWEEN 1 AND 104857600),
    upload_status varchar(20) NOT NULL CHECK (upload_status = 'AVAILABLE'),
    storage_provider varchar(20) NOT NULL CHECK (storage_provider IN ('local', 's3')),
    malware_scan_status varchar(24) NOT NULL CHECK (malware_scan_status IN ('NOT_CONFIGURED', 'CLEAN')),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    version bigint NOT NULL DEFAULT 0,
    CONSTRAINT fk_resumes_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT ck_resumes_object_key CHECK (object_key ~ '^resume/[a-f0-9-]{36}\.(pdf|docx)$')
);

CREATE TABLE resume_upload_intents (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id uuid NOT NULL UNIQUE,
    object_key varchar(64) NOT NULL UNIQUE,
    original_filename varchar(180) NOT NULL,
    file_extension varchar(5) NOT NULL CHECK (file_extension IN ('pdf', 'docx')),
    mime_type varchar(120) NOT NULL CHECK (mime_type IN (
        'application/pdf',
        'application/vnd.openxmlformats-officedocument.wordprocessingml.document'
    )),
    file_size bigint NOT NULL CHECK (file_size BETWEEN 1 AND 104857600),
    storage_provider varchar(20) NOT NULL CHECK (storage_provider IN ('local', 's3')),
    malware_scan_status varchar(24) NOT NULL CHECK (malware_scan_status IN ('NOT_CONFIGURED', 'CLEAN')),
    replace_existing boolean NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT fk_resume_upload_intents_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT ck_resume_upload_intents_object_key CHECK (object_key ~ '^resume/[a-f0-9-]{36}\.(pdf|docx)$')
);

CREATE INDEX idx_resume_upload_intents_created_at ON resume_upload_intents (created_at);

CREATE TABLE resume_storage_cleanup (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    storage_provider varchar(20) NOT NULL CHECK (storage_provider IN ('local', 's3')),
    object_key varchar(64) NOT NULL UNIQUE,
    attempts integer NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    next_attempt_at timestamptz NOT NULL DEFAULT now(),
    created_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT ck_resume_storage_cleanup_object_key CHECK (object_key ~ '^resume/[a-f0-9-]{36}\.(pdf|docx)$')
);

CREATE INDEX idx_resume_storage_cleanup_due ON resume_storage_cleanup (next_attempt_at, created_at);

CREATE TRIGGER resumes_set_updated_at
    BEFORE UPDATE ON resumes
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

CREATE FUNCTION queue_resume_object_cleanup() RETURNS trigger AS $$
BEGIN
    INSERT INTO resume_storage_cleanup (storage_provider, object_key)
    VALUES (OLD.storage_provider, OLD.object_key)
    ON CONFLICT (object_key) DO NOTHING;
    RETURN OLD;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER resumes_queue_object_cleanup
    BEFORE DELETE ON resumes
    FOR EACH ROW EXECUTE FUNCTION queue_resume_object_cleanup();
