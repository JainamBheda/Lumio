-- The employer's own website, read from the job board page it runs, so its published contacts can be found.

-- When the employer's board was last read for a website, whether or not it named one.
ALTER TABLE companies ADD COLUMN website_checked_at timestamptz;

-- A domain learned from the sites an employer's public listings link to.
ALTER TABLE companies DROP CONSTRAINT companies_domain_source_check;
ALTER TABLE companies ADD CONSTRAINT companies_domain_source_check
    CHECK (domain_source IN ('OPERATOR', 'WEBSITE', 'CAREERS_PAGE', 'APPLY_URL', 'POSTING_EMAIL', 'POSTING_LINK'));

-- Inboxes for accessibility requests were kept as recruiters. They are found again, and left out, on the next search.
DELETE FROM company_contacts WHERE source <> 'OPERATOR' AND email ~ '(accommodation|accessib)';
