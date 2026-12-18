-- Board search adds the boards with the most software roles for freshers first. See docs/job-sources.md.
-- Counts among the listings open to India. Null on boards with none, or checked before they were counted.
ALTER TABLE board_crawl_candidates ADD COLUMN software_listings integer CHECK (software_listings >= 0);
ALTER TABLE board_crawl_candidates ADD COLUMN fresher_software_listings integer CHECK (fresher_software_listings >= 0);

-- LEFT_OUT: suitable, but the run's limit went to boards with more software roles for freshers.
ALTER TABLE board_crawl_candidates DROP CONSTRAINT board_crawl_candidates_outcome_check;
ALTER TABLE board_crawl_candidates ADD CONSTRAINT board_crawl_candidates_outcome_check
    CHECK (outcome IN ('ADDED', 'EXISTS', 'LEFT_OUT', 'NO_INDIA', 'EMPTY', 'FAILED'));

-- Company boards read in a few requests now sync every two hours. Sources given another interval keep it.
UPDATE job_sources SET ingestion_interval_seconds = 7200
WHERE ingestion_interval_seconds = 21600
  AND provider IN ('GREENHOUSE', 'LEVER', 'ASHBY', 'WORKABLE', 'RECRUITEE', 'PERSONIO');
