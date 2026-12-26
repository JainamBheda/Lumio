# Data

PostgreSQL is the only system of record. Flyway owns the schema. Hibernate runs with `spring.jpa.hibernate.ddl-auto=validate` in every profile, including `prod`; it never creates, updates, or drops tables. `backend/src/main/resources/application-prod.yml` repeats the `validate`, `clean-disabled`, and `baseline-on-migrate` settings so an environment override cannot silently change them. The identity tables `external_identities` and `oidc_link_requests` follow the same rule: Flyway creates them and Hibernate only validates the mapped entities.

Local connection defaults match Docker Compose:

- host `localhost`
- port `5432`
- database `lumio`
- user `lumio`

Override `LUMIO_DB_URL`, `LUMIO_DB_USERNAME`, and `LUMIO_DB_PASSWORD` outside local development. Do not commit real passwords.

## Applied schema

- `V1__baseline.sql` records the starting schema version and creates no product tables.
- `V2__identity_tables.sql` creates the initial identity schema only:
  - `users`: `id uuid` primary key, unique `email`, `created_at` and `updated_at` timestamps.
  - `external_identities`: `id uuid` primary key, `user_id uuid` foreign key to `users(id)` with `ON DELETE CASCADE`, `provider`, `subject`, timestamps, and a unique `(provider, subject)` constraint.
  - Unique constraints back the `users.email` and `(provider, subject)` lookups; `idx_external_identities_user_id` supports foreign-key lookups and queries by user.
  - `updated_at` is advanced by a trigger on each table when a row is updated.

- `V3__auth_credentials.sql` adds email/password identity:
   - `users.password_hash text` holds a BCrypt hash (cost 11; a hash at another cost is remade at 11 when its owner next signs in) and is nullable for external-identity-only accounts.
   - `users.email_verified_at timestamptz` records successful verification.
   - `auth_tokens` stores `id uuid`, `user_id uuid` with `ON DELETE CASCADE`, `type`, a 64-character `token_hash`, `expires_at`, `consumed_at`, and timestamps. `token_hash` is unique; indexes support lookups by user/type and expiry. The same `set_updated_at()` trigger advances `updated_at`.

- `V4__oidc_link_requests.sql` adds explicit Google account linking:
    - `oidc_link_requests` stores `id uuid`, `user_id uuid` with `ON DELETE CASCADE`, `provider`, a 64-character `token_hash`, `expires_at`, `consumed_at`, and timestamps.
    - `token_hash` is unique; indexes support lookups by user and expiry. The `set_updated_at()` trigger advances `updated_at`.
    - Only a hash is stored: the raw link token lives in the server-side session and is consumed once before expiry. `external_identities` records each linked `(provider, subject)` pair.

`V5__candidate_profiles.sql` stores each user's candidate onboarding fields, optional values, preference arrays, saved step, and timestamps. The account's UUID is the profile primary key.

`V6__resume_files.sql` adds private resume metadata, durable upload intents, and a cleanup outbox:

- `resumes` holds at most one active file per user and records only its sanitized filename, private object key, verified type/size, storage provider, availability, scan status, and timestamps.
- `resume_upload_intents` stages replacements before object storage completes. Stale intent cleanup removes orphaned uploads after interruption.
- `resume_storage_cleanup` records file deletions and retries failures with backoff. A database trigger also queues objects when a user/resume row is deleted.
- All object keys are server-generated; constraints limit file types, sizes, and key shape.

V9 adds company and source-board configuration, normalized jobs, private saved jobs, candidate-owned applications and stage history, and editable outreach drafts. V11 adds deterministic normalized job identity fields and `job_source_references`, which stores each provider's external ID, original URL, canonical URL, publication time, and verification window while multiple sources share one canonical job row. Uncertain candidates remain stored with `deduplication_status = NEEDS_REVIEW`; confirmed duplicate references attach to the existing job and preserve its application associations. Job data is populated only from explicitly configured, terms-reviewed Greenhouse, Lever, or Ashby boards. Draft records capture the time of the candidate's per-request Gemini consent. Contact, reminder, and analytics tables remain out of scope.

`V19__matching_profile_and_credits.sql`:

- `candidate_profiles.preferred_locations text[]` and `match_overrides jsonb` hold the candidate's own changes to the matching profile (added and removed skills, years, level, hidden and added achievements). Values derived from the resume are never stored here.
- `credit_accounts` (one row per user, `balance >= 0`), `credit_transactions` (an append-only ledger; every change carries a unique `idempotency_key`) and `credit_reservations` (credits held for work in progress, `RESERVED` → `COMMITTED` or `RELEASED`, with `expires_at`). All three cascade on account deletion and are included in the account export. The ledger sum always equals the balance.

`V20__apply_jobs_matches.sql`:

- `jobs` gains `analysis jsonb`, `analysis_hash`, `analyzed_at` (indexed for active listings), `max_experience_years`, `seniority` (`INTERN`, `ENTRY`, `JUNIOR`, `MID`, `SENIOR`) and `role_family`. Each listing is analysed once and shared by every candidate.
- `background_tasks`: a Postgres work queue (`PENDING`, `RUNNING`, `FAILED`) with one pending row per `(kind, dedupe_key)`, `run_after`, attempts and a lease (`locked_until`). Only exception class names are stored in `last_error`.
- `job_matches`: precomputed `score` (0–100), `label` (`STRONG`, `GOOD`, `FAIR`), eligibility and `summary` jsonb per `(user_id, job_id)`, indexed by `(user_id, score DESC, job_id)` for keyset paging.
- `job_match_state`: per candidate, the hash of facts and settings last scored, scorer version, last full and last refresh, and `viewed_at`.
- `hidden_jobs`: listings a candidate hid. `candidate_profiles.checklist_dismissed_at` hides the getting-started checklist.
- The candidate tables cascade on account deletion and are in the export; waiting tasks for the account are deleted with it.

`V21__published_contacts.sql`:

- `companies` gains `domain` and `domain_source` (`OPERATOR`, `WEBSITE`, `CAREERS_PAGE`, `APPLY_URL`, `POSTING_EMAIL`), both set or both null.
- `company_contacts`: addresses an employer published, or the Lumio team checked, with `source` (`JOB_POSTING`, `COMPANY_SITE`, `OPERATOR`), a required `source_url`, a short `evidence` quote, type, confidence, `verification_status` and `flags`. A posting contact keeps its `job_id`; an operator contact its `operator_contact_id` (both cascade). `owner_user_id` is set when the address came from a listing a candidate added privately; those rows cascade with the account and are in its export. Addresses are stored lower-case with a SHA-256 `email_hash`.
- `suppression_list`: SHA-256 hashes of addresses never to be returned or emailed again, with a reason (`OPTED_OUT`, `BOUNCED`, `COMPLAINT`, `REMOVAL`). No addresses.
- `email_domains` (whether a mail domain receives mail), `contact_site_checks` (when each employer's site was last read and the outcome), `contact_discovery_runs` (steps, counts and timing per search; no addresses) and `opt_out_requests` (hashes, kept a day, to limit link requests).
- Retention, purged daily: runs 90 days, mail domains 30 days, site contacts 180 days after last seen, posting contacts 90 days after the listing closed. See [job-outreach.md](../job-outreach.md).

`V22__outreach_drafting.sql`:

- `outreach_drafts` gains `status` (`QUEUED`, `FINDING_CONTACT`, `DRAFTING`, `READY`, `NEEDS_USER`, `FAILED`, `SENT`, `CLOSED`; existing rows are `READY`), `status_changed_at`, `style` (null for drafts written on request), `batch_id`, `reservation_id` (the credit hold), `error_code`, `notice`, `rewrite_count`, `ready_at` and `sent_at`.
- A copy of the recipient: `contact_id` (set null if the contact is deleted), `recipient_email` (lower-case), `recipient_hash` (SHA-256), `recipient_name`, `recipient_role`, `recipient_source` (`JOB_POSTING`, `COMPANY_SITE`, `OPERATOR`, `CANDIDATE`), `recipient_source_url` and `recipient_confidence`. Address, hash and source are all set or all null. A `READY` styled draft must have a recipient; a sent one may lose it when the person asks for deletion.
- One styled draft per `(user_id, job_id)` (partial unique index); indexes on drafts in progress and on `recipient_hash` (for opt-outs).
- `candidate_profiles.outreach_style` and `ai_usage.cached_input_tokens`.
- Drafts cascade on account deletion and are in the export with their status, style and recipient copy.

`V23__gmail_sending.sql`:

- `gmail_connections`: one row per user who connected Gmail. `gmail_address` (lower-case), the granted `scopes`, `refresh_token_enc` and `access_token_enc` (AES-256-GCM, `gt1.<keyId>.<…>`, bound to the user and token kind; never stored in the clear), `access_expires_at` (set together with the access token), `key_id`, `status` (`CONNECTED`, `RECONNECT`), `connected_at`. Cascades on account deletion; the export lists the address, scopes and dates, never the tokens.
- `email_sends`: one row per email the candidate chose to send. `draft_id` (set null if the draft is removed), `recipient_hash` (SHA-256, no address), `status` (`QUEUED`, `SENDING`, `SENT`, `UNKNOWN`, `CANCELLED`), `queued_at`, `attempted_at` (set once it left the queue), `finished_at`, Gmail's `gmail_message_id` and `gmail_thread_id` (required for `SENT`), `error_code`. At most one open (`QUEUED` or `SENDING`) send per draft. Cascades on account deletion.
- `email_send_queues`: per user, `paused_at` with `pause_code` (both set or both null) and `next_at`, the earliest time the next email may go.
- `outreach_drafts` gains status `SENDING` (a `SENDING` styled draft must have a recipient), `sent_via` (`GMAIL`, `MANUAL`; set exactly when `sent_at` is; earlier sent drafts become `MANUAL`) and `bounced_at` (only after `sent_at`), indexed by `recipient_hash` for bounce counts.

`V24__sources_discovery_company_info.sql`:

- `job_sources.provider` also allows `SMARTRECRUITERS`, `WORKABLE`, `RECRUITEE`, `PERSONIO`, `WORKDAY`, `ADZUNA` and `JOOBLE`.
- `board_crawl_runs`: one row per board search, with who started it (`system:board-schedule` for the weekly one), the providers, whether failing sources were re-checked, `status` (`QUEUED`, `RUNNING`, `COMPLETED`, `FAILED`; at most one queued or running), the Common Crawl index used, counts, notes and error. `board_crawl_candidates`: each board checked, keyed by provider and board, with its outcome (`ADDED`, `EXISTS`, `NO_INDIA`, `EMPTY`, `FAILED`) and listing counts. No candidate data.
- `companies` gains `wikidata_id` (`Q` and digits only), `hq_location`, `hq_country`, `employee_count` (positive), `employee_count_as_of` and `info_checked_at`. `company_logos`: one icon per employer read from its own site (PNG, JPEG, GIF, WebP or ICO, at most 256 KB, with its SHA-256 and source address); cascades with the employer.
- `email_finder_usage` (calls per address-finder provider per calendar month) and `email_finder_checks` (when each employer was last asked, by which provider, and `FOUND`, `NONE` or `FAILED`). No addresses.
- `email_sends.seq`: an identity column, so emails chosen in one click (which share `queued_at`) go out in the order they were chosen.

`V26__board_search_ranking_and_intervals.sql`:

- `board_crawl_candidates` gains `software_listings` and `fresher_software_listings` (counts among the listings open to India; null when not counted) and the outcome `LEFT_OUT` (suitable, but over the run's limit).
- `job_sources.ingestion_interval_seconds` drops from the old default of six hours to two for Greenhouse, Lever, Ashby, Workable, Recruitee and Personio. Any other interval is kept. New sources get their provider's default from `JobSourceType`.

`V27__cv_attachment_and_follow_ups.sql`:

- `outreach_drafts` gains `attach_cv` (on for new emails; off for those already queued, sent or closed), `cv_filename` (only once sent), `follow_up_to` with `follow_up_number` (both or neither; removing the first email removes its follow-ups) and `replied_at` (only once sent).
- The one-email-per-listing index no longer counts follow-ups; another allows each follow-up number once unless it was closed.
- `email_sends` gains `cv_object_key` (the stored CV approved with the click) and `message_id_header`.

`V28__linkedin_link_requests.sql`:

- `oidc_link_requests.provider` also accepts `linkedin`. `external_identities` already accepted any provider, so signing in with LinkedIn needed no change.

## Creating a migration

1. Add `backend/src/main/resources/db/migration/V<n>__short_snake_case_description.sql`, using the next integer after the highest committed version. For example, `V3__resume_documents.sql`.
2. Write plain PostgreSQL DDL that is safe for the currently deployed schema. Do not generate DDL from Hibernate entities.
3. Never edit or delete a migration that has been applied anywhere. Flyway validates checksums; add a new versioned migration instead.
4. Add or update a Testcontainers migration test under `backend/src/test/java/com/lumio/db`. It should migrate a clean PostgreSQL container and assert the resulting tables, types, constraints, and indexes.
5. Run `cd backend && ./mvnw verify`. This runs the unit tests, ArchUnit rules, and `*IT` integration tests. Docker is required for the integration tests; `./mvnw test` skips them.

## Applying migrations

Flyway runs on application startup before JPA initializes, so starting the app applies every pending migration:

```bash
docker compose up -d
cd backend
./mvnw spring-boot:run
```

For an explicit migration step, the Flyway Maven plugin is configured with the same local defaults as the app:

```bash
cd backend
./mvnw flyway:info
./mvnw flyway:validate
./mvnw flyway:migrate
```

Override the connection for another environment with `-Dflyway.url`, `-Dflyway.user`, and `-Dflyway.password`, preferably supplied by CI secrets rather than shell history. Activate the production profile with `SPRING_PROFILES_ACTIVE=prod` so the explicit schema-safety settings are applied. Never run `flyway:clean` against a deployed database.

V13 adds source policy review, verification and region settings to `job_sources`; `website` and `industry` to `companies`; `compensation` to `jobs`; and the `job_source_audit`, `job_status_history` (written by a trigger) and `job_skills` tables. Existing reviewed sources are marked approved.

V14 adds a generated full-text column and requirement columns to `jobs` (filled at ingestion and backfilled at startup when the analyser version changes; the backfill runs next to job syncs, so it commits one listing at a time and logs a listing that fails instead of stopping the application), `readiness_rubrics`, `readiness_dismissals`, `reminder_preferences` and `reminder_notifications`.

### Application answers

V29 adds `application_answers` (one row per account: phone, profile links, notice period, expected and current pay, countries the candidate may work in, relocation) and `saved_answers` (other questions, unique per account by `question_key`). Both hold only what the candidate typed or chose to keep, are exported, and go with the account. See [autofill.md](../autofill.md).

V30 adds `extension_keys`: one browser extension key per account, kept only as a SHA-256 hash. It ends when the candidate removes it, creates another, resets their password or deletes the account, and after 90 days without use.

V31 adds `job_alerts` (each candidate's choice of `OFF`, `DAILY` or `WEEKLY`, the token that stops alerts, when the next email is due, and when the last was prepared and sent) and `job_alert_items` (which listing was emailed when, kept for 30 days so none is sent twice). Both cascade on account deletion and are in the export, without the token. See [job-alerts.md](../job-alerts.md).

V33 adds `companies.website_checked_at` (when the employer's job board page was last read for its website) and the domain source `POSTING_LINK`, and deletes stored accommodation and accessibility inboxes that had been kept as recruiters.

### Search timing

Measured on 2026-12-04 on a developer laptop with a Dockerised PostgreSQL and 5,000 synthetic listings, single call each, including application warm-up: newest 2.1 s (first request of the run), text plus location 0.8 s, best match 1.8 s and then 1.3 s with analysis cached. These are not production figures and several exceed the 0.7 s p95 goal; measure warm, repeated calls before beta. Indexing 5,000 listings in the startup backfill took several minutes. Re-run with `./mvnw verify -Dlumio.perf=true -Dit.test=JobSearchPerformanceIT -DargLine="-Duser.timezone=UTC -Dlumio.perf=true"`.

## Ingestion operations

V12 adds `ingestion_runs` for durable per-source execution history and `ingestion_source_locks` for database leases that prevent overlapping work across instances. Runs move from `QUEUED` to `RUNNING`, then to `COMPLETED` or `FAILED`; interrupted work without a live lease is marked failed during scheduler recovery. Retryable failures use exponential delays (30 seconds doubling to a one-hour cap), bounded by `LUMIO_JOB_MAX_RETRIES`. Source polling uses `job_sources.ingestion_interval_seconds` (six hours by default), while `LUMIO_JOB_SYNC_DELAY_MS` controls scheduler polling. `LUMIO_JOB_LOCK_SECONDS` controls lease duration. Admin routes under `/api/v1/admin/job-sources` expose paginated run listing, run detail, manual trigger, retry, and source enable/disable operations; every route checks the configured admin email allowlist. Actuator's `metrics` endpoint exposes Micrometer ingestion attempt counters and source latency timers. A source fetch exception exits before stale references are closed, so an unavailable board cannot close existing jobs.
