ALTER TABLE resumes
    ADD COLUMN extraction_status varchar(20) NOT NULL DEFAULT 'PENDING'
        CHECK (extraction_status IN ('PENDING', 'PROCESSING', 'COMPLETED', 'NEEDS_OCR', 'MANUAL_REVIEW', 'FAILED')),
    ADD COLUMN extracted_text text,
    ADD COLUMN extraction_error_code varchar(40),
    ADD COLUMN extraction_started_at timestamptz,
    ADD COLUMN extraction_completed_at timestamptz;
