-- The candidate's CV goes with their application emails, and a sent email can be followed up in the same thread.
-- Every email still goes out only on the candidate's click. See docs/job-outreach.md.

-- Whether the candidate's CV file goes with the email. On for new emails; the candidate can turn it off for any of them.
-- Emails already approved for sending, or already sent, keep going (or went) without one.
ALTER TABLE outreach_drafts ADD COLUMN attach_cv boolean NOT NULL DEFAULT false;
UPDATE outreach_drafts SET attach_cv = true WHERE style IS NOT NULL AND status NOT IN ('SENDING', 'SENT', 'CLOSED');
ALTER TABLE outreach_drafts ALTER COLUMN attach_cv SET DEFAULT true;
-- The name of the file that went with an email Lumio sent.
ALTER TABLE outreach_drafts ADD COLUMN cv_filename varchar(180) CHECK (cv_filename IS NULL OR sent_at IS NOT NULL);

-- A follow-up is an email of its own that answers an earlier one; removing the first email removes its follow-ups.
ALTER TABLE outreach_drafts ADD COLUMN follow_up_to uuid REFERENCES outreach_drafts(id) ON DELETE CASCADE;
ALTER TABLE outreach_drafts ADD COLUMN follow_up_number integer CHECK (follow_up_number BETWEEN 1 AND 10);
ALTER TABLE outreach_drafts ADD CONSTRAINT outreach_drafts_follow_up_complete
    CHECK ((follow_up_to IS NULL) = (follow_up_number IS NULL) AND follow_up_to IS DISTINCT FROM id);
-- When the candidate said the employer answered. Lumio can't read their mail, so only they know.
ALTER TABLE outreach_drafts ADD COLUMN replied_at timestamptz CHECK (replied_at IS NULL OR sent_at IS NOT NULL);

-- Still one application email per listing and candidate; each follow-up number is used once unless it was closed.
DROP INDEX outreach_drafts_one_email_per_job;
CREATE UNIQUE INDEX outreach_drafts_one_email_per_job ON outreach_drafts (user_id, job_id)
    WHERE style IS NOT NULL AND follow_up_to IS NULL;
CREATE UNIQUE INDEX outreach_drafts_one_follow_up_each ON outreach_drafts (follow_up_to, follow_up_number)
    WHERE follow_up_to IS NOT NULL AND status <> 'CLOSED';
CREATE INDEX idx_outreach_drafts_follow_ups ON outreach_drafts (follow_up_to) WHERE follow_up_to IS NOT NULL;

-- The CV file the candidate saw when they clicked Send: if it changes before the email goes, the email comes back to them.
ALTER TABLE email_sends ADD COLUMN cv_object_key varchar(64);
-- The Message-ID header of the email, which a follow-up names in In-Reply-To and References.
ALTER TABLE email_sends ADD COLUMN message_id_header varchar(320);
