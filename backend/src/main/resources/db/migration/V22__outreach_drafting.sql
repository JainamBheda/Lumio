-- Drafting in batches: one styled application email per listing, written in the background, with a copy of the
-- recipient it is for and the credit hold that pays for it. See docs/job-outreach.md.

-- Existing drafts were written on request and are ready; they have no style and no recipient.
ALTER TABLE outreach_drafts ADD COLUMN status varchar(16) NOT NULL DEFAULT 'READY'
    CHECK (status IN ('QUEUED', 'FINDING_CONTACT', 'DRAFTING', 'READY', 'NEEDS_USER', 'FAILED', 'SENT', 'CLOSED'));
ALTER TABLE outreach_drafts ADD COLUMN status_changed_at timestamptz NOT NULL DEFAULT now();
ALTER TABLE outreach_drafts ADD COLUMN style varchar(16)
    CHECK (style IN ('GAP_PROOF', 'STRAIGHT_PITCH', 'FIELD_NOTE', 'THREE_WINS', 'FOUR_LINES'));
-- Drafts requested together; no table, only a shared id.
ALTER TABLE outreach_drafts ADD COLUMN batch_id uuid;
-- The credit hold for work in progress or a paid rewrite. The ledger keeps the history; no foreign key.
ALTER TABLE outreach_drafts ADD COLUMN reservation_id uuid;

-- Who the email is for, copied when the draft is written so later changes to the contact don't alter it.
ALTER TABLE outreach_drafts ADD COLUMN contact_id uuid REFERENCES company_contacts(id) ON DELETE SET NULL;
ALTER TABLE outreach_drafts ADD COLUMN recipient_email varchar(254);
ALTER TABLE outreach_drafts ADD COLUMN recipient_hash char(64);
ALTER TABLE outreach_drafts ADD COLUMN recipient_name varchar(160);
ALTER TABLE outreach_drafts ADD COLUMN recipient_role varchar(160);
ALTER TABLE outreach_drafts ADD COLUMN recipient_source varchar(12)
    CHECK (recipient_source IN ('JOB_POSTING', 'COMPANY_SITE', 'OPERATOR', 'CANDIDATE'));
ALTER TABLE outreach_drafts ADD COLUMN recipient_source_url text;
ALTER TABLE outreach_drafts ADD COLUMN recipient_confidence numeric(4,3)
    CHECK (recipient_confidence IS NULL OR (recipient_confidence >= 0 AND recipient_confidence <= 1));
ALTER TABLE outreach_drafts ADD CONSTRAINT outreach_drafts_recipient_complete
    CHECK ((recipient_email IS NULL) = (recipient_hash IS NULL) AND (recipient_email IS NULL) = (recipient_source IS NULL));
ALTER TABLE outreach_drafts ADD CONSTRAINT outreach_drafts_recipient_lower CHECK (recipient_email = lower(recipient_email));
-- A sent draft may lose its recipient later, when the person asks Lumio to delete what it holds.
ALTER TABLE outreach_drafts ADD CONSTRAINT outreach_drafts_ready_has_recipient
    CHECK (status <> 'READY' OR style IS NULL OR recipient_email IS NOT NULL);

-- A short code and a sentence for the candidate when something didn't go to plan. Never model output or an address.
ALTER TABLE outreach_drafts ADD COLUMN error_code varchar(40);
ALTER TABLE outreach_drafts ADD COLUMN notice varchar(300);
ALTER TABLE outreach_drafts ADD COLUMN rewrite_count integer NOT NULL DEFAULT 0 CHECK (rewrite_count >= 0);
ALTER TABLE outreach_drafts ADD COLUMN ready_at timestamptz;
ALTER TABLE outreach_drafts ADD COLUMN sent_at timestamptz;

-- One styled email per listing and candidate; a failed one is retried in place.
CREATE UNIQUE INDEX outreach_drafts_one_email_per_job ON outreach_drafts (user_id, job_id) WHERE style IS NOT NULL;
CREATE INDEX idx_outreach_drafts_in_progress ON outreach_drafts (status_changed_at)
    WHERE status IN ('QUEUED', 'FINDING_CONTACT', 'DRAFTING');
CREATE INDEX idx_outreach_drafts_recipient ON outreach_drafts (recipient_hash) WHERE recipient_hash IS NOT NULL;

-- The style the candidate picked last, offered first next time.
ALTER TABLE candidate_profiles ADD COLUMN outreach_style varchar(16)
    CHECK (outreach_style IN ('GAP_PROOF', 'STRAIGHT_PITCH', 'FIELD_NOTE', 'THREE_WINS', 'FOUR_LINES'));

-- Prompt tokens the provider served from its cache, when it reports them.
ALTER TABLE ai_usage ADD COLUMN cached_input_tokens integer NOT NULL DEFAULT 0 CHECK (cached_input_tokens >= 0);
