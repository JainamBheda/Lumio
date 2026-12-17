-- Employers with at least one address the contact search would use: published on the employer's own pages or in a
-- listing, or checked by the Lumio team, and not opted out. The contacts module owns this rule; other modules read
-- this view instead of company_contacts, so Apply Jobs shows Draft email only where the search has an address.
-- owner_user_id is set for addresses from a candidate's private listing: only that candidate may count them.
CREATE VIEW company_contact_presence AS
SELECT c.company_id, c.owner_user_id
FROM company_contacts c
WHERE c.verification_status IN ('PUBLISHED', 'OPERATOR_CHECKED')
  AND NOT EXISTS (SELECT 1 FROM suppression_list s WHERE s.email_hash = c.email_hash);

-- Searches run ahead of time for a candidate's best matches are recorded as PREFETCH, apart from those started by a
-- draft (TASK) or an operator (ADMIN).
ALTER TABLE contact_discovery_runs DROP CONSTRAINT contact_discovery_runs_trigger_check;
ALTER TABLE contact_discovery_runs ADD CONSTRAINT contact_discovery_runs_trigger_check
    CHECK (trigger IN ('ADMIN', 'TASK', 'PREFETCH'));

-- The search ahead of time skips listings searched recently.
CREATE INDEX idx_contact_discovery_runs_job ON contact_discovery_runs (job_id, created_at DESC) WHERE job_id IS NOT NULL;
