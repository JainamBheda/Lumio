package com.lumio.db;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** Verifies that the Flyway migrations build the intended application schema from scratch. */
@Testcontainers
class IdentitySchemaMigrationIT {

	@Container
	static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:18");

	private static String jdbcUrl;
	private static String username;
	private static String password;

	@BeforeAll
	static void migrateCleanDatabase() {
		jdbcUrl = postgres.getJdbcUrl();
		username = postgres.getUsername();
		password = postgres.getPassword();

		Flyway.configure()
				.dataSource(jdbcUrl, username, password)
				.locations("classpath:db/migration")
				.load()
				.migrate();
	}

	@Test
	void appliesInitialMigrationVersions() throws SQLException {
		assertThat(queryStrings("""
				SELECT version FROM flyway_schema_history
				WHERE success = true
				ORDER BY installed_rank
				""")).contains("1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11", "12", "13", "14", "15", "16", "17",
						"18", "19", "20", "21", "22", "23", "24", "25", "26", "27", "28", "29", "30", "31", "32", "33");
	}

	@Test
	void jobAlertsAreDueOnlyWhileTheyAreOnAndGoWithTheAccount() throws SQLException {
		assertThat(primaryKeyColumns("job_alerts")).containsExactly("user_id");
		assertThat(primaryKeyColumns("job_alert_items")).containsExactlyInAnyOrder("user_id", "job_id");
		try (Connection connection = DriverManager.getConnection(jdbcUrl, username, password);
				Statement statement = connection.createStatement()) {
			UUID account = UUID.randomUUID();
			statement.executeUpdate("INSERT INTO users (id, email) VALUES ('" + account + "', '" + account + "@example.com')");
			String insert = "INSERT INTO job_alerts (user_id, frequency, stop_token, next_at) VALUES ('" + account + "', %s)";
			String token = "'ja1." + "a".repeat(43) + "'";
			assertThatThrownBy(() -> statement.executeUpdate(insert.formatted("'DAILY', " + token + ", NULL"))).isInstanceOf(SQLException.class);
			assertThatThrownBy(() -> statement.executeUpdate(insert.formatted("'OFF', " + token + ", now()"))).isInstanceOf(SQLException.class);
			assertThatThrownBy(() -> statement.executeUpdate(insert.formatted("'HOURLY', " + token + ", now()"))).isInstanceOf(SQLException.class);
			statement.executeUpdate(insert.formatted("'DAILY', " + token + ", now()"));
			statement.executeUpdate("DELETE FROM users WHERE id = '" + account + "'");
			assertThat(queryStrings("SELECT frequency FROM job_alerts")).isEmpty();
		}
	}

	@Test
	void extensionKeysAreKeptOnlyAsHashesOnePerAccount() throws SQLException {
		assertThat(primaryKeyColumns("extension_keys")).containsExactly("user_id");
		try (Connection connection = DriverManager.getConnection(jdbcUrl, username, password);
				Statement statement = connection.createStatement()) {
			UUID account = UUID.randomUUID();
			statement.executeUpdate("INSERT INTO users (id, email) VALUES ('" + account + "', '" + account + "@example.com')");
			String insert = "INSERT INTO extension_keys (user_id, key_hash) VALUES ('" + account + "', '%s')";
			assertThatThrownBy(() -> statement.executeUpdate(insert.formatted("plx_raw-key"))).isInstanceOf(SQLException.class);
			statement.executeUpdate(insert.formatted("a".repeat(64)));
			assertThatThrownBy(() -> statement.executeUpdate(insert.formatted("b".repeat(64)))).isInstanceOf(SQLException.class);
			statement.executeUpdate("DELETE FROM users WHERE id = '" + account + "'");
			assertThat(queryStrings("SELECT key_hash FROM extension_keys")).isEmpty();
		}
	}

	@Test
	void savedAnswersKeepOnePerQuestionAndGoWithTheAccount() throws SQLException {
		assertThat(columns("application_answers").keySet()).contains("user_id", "phone", "expected_pay", "work_countries");
		try (Connection connection = DriverManager.getConnection(jdbcUrl, username, password);
				Statement statement = connection.createStatement()) {
			UUID account = UUID.randomUUID();
			statement.executeUpdate("INSERT INTO users (id, email) VALUES ('" + account + "', '" + account + "@example.com')");
			statement.executeUpdate("INSERT INTO application_answers (user_id) VALUES ('" + account + "')");
			String insert = "INSERT INTO saved_answers (id, user_id, question, question_key, answer) VALUES "
					+ "(gen_random_uuid(), '" + account + "', 'Why us?', 'why us', '%s')";
			statement.executeUpdate(insert.formatted("Because"));
			assertThatThrownBy(() -> statement.executeUpdate(insert.formatted("Again"))).isInstanceOf(SQLException.class);
			statement.executeUpdate("DELETE FROM users WHERE id = '" + account + "'");
			assertThat(queryStrings("SELECT user_id::text FROM saved_answers UNION SELECT user_id::text FROM application_answers"))
					.isEmpty();
		}
	}

	@Test
	void contactPresenceCountsOnlyUsableAddressesThatDidNotOptOut() throws SQLException {
		assertThat(columns("company_contact_presence").keySet()).containsExactlyInAnyOrder("company_id", "owner_user_id");
		assertThat(indexNames("contact_discovery_runs")).contains("idx_contact_discovery_runs_job");
		try (Connection connection = DriverManager.getConnection(jdbcUrl, username, password);
				Statement statement = connection.createStatement()) {
			UUID company = UUID.randomUUID();
			statement.executeUpdate("INSERT INTO companies (id, name, normalized_name) VALUES ('" + company
					+ "', 'Presence Check', 'presence check " + company + "')");
			String insert = "INSERT INTO company_contacts (company_id, email, email_hash, contact_type, source, source_url, "
					+ "confidence, verification_status) VALUES ('" + company + "', '%s', '%s', 'GENERIC_INBOX', 'COMPANY_SITE', "
					+ "'https://presence.example/careers', 0.6, '%s')";
			statement.executeUpdate(insert.formatted("old@presence.example", "b".repeat(64), "NO_MX"));
			assertThat(queryStrings("SELECT company_id::text FROM company_contact_presence WHERE company_id = '" + company + "'"))
					.isEmpty();
			statement.executeUpdate(insert.formatted("jobs@presence.example", "c".repeat(64), "PUBLISHED"));
			assertThat(queryStrings("SELECT company_id::text FROM company_contact_presence WHERE company_id = '" + company + "'"))
					.containsExactly(company.toString());
			statement.executeUpdate("INSERT INTO suppression_list (email_hash, reason) VALUES ('" + "c".repeat(64) + "', 'OPTED_OUT')");
			assertThat(queryStrings("SELECT company_id::text FROM company_contact_presence WHERE company_id = '" + company + "'"))
					.isEmpty();
			// Searches run ahead of time are recorded as such; anything else is refused.
			statement.executeUpdate("INSERT INTO contact_discovery_runs (company_id, trigger, outcome, steps, duration_ms) "
					+ "VALUES ('" + company + "', 'PREFETCH', 'NEEDS_USER', '[]', 0)");
			assertThatThrownBy(() -> statement.executeUpdate("INSERT INTO contact_discovery_runs (company_id, trigger, outcome, "
					+ "steps, duration_ms) VALUES ('" + company + "', 'GUESS', 'NEEDS_USER', '[]', 0)")).isInstanceOf(SQLException.class);
			statement.executeUpdate("DELETE FROM suppression_list WHERE email_hash = '" + "c".repeat(64) + "'");
			statement.executeUpdate("DELETE FROM companies WHERE id = '" + company + "'");
		}
	}

	@Test
	void boardSearchCountsSoftwareRolesAndOnlyDefaultBoardIntervalsAreShortened() throws SQLException {
		assertThat(columns("board_crawl_candidates").keySet()).contains("software_listings", "fresher_software_listings");
		try (Connection connection = DriverManager.getConnection(jdbcUrl, username, password);
				Statement statement = connection.createStatement()) {
			statement.executeUpdate("INSERT INTO board_crawl_candidates (provider, board_id, outcome) VALUES ('LEVER', 'v26', 'LEFT_OUT')");
			assertThatThrownBy(() -> statement.executeUpdate("UPDATE board_crawl_candidates SET outcome = 'OTHER'"))
					.isInstanceOf(SQLException.class);
			assertThatThrownBy(() -> statement.executeUpdate("UPDATE board_crawl_candidates SET software_listings = -1"))
					.isInstanceOf(SQLException.class);
			statement.executeUpdate("DELETE FROM board_crawl_candidates");
			statement.executeUpdate("CREATE DATABASE before_v26");
		}
		String earlier = jdbcUrl.replaceFirst("/" + postgres.getDatabaseName() + "(?=\\?|$)", "/before_v26");
		Flyway.configure().dataSource(earlier, username, password).locations("classpath:db/migration").target("25").load().migrate();
		try (Connection connection = DriverManager.getConnection(earlier, username, password);
				Statement statement = connection.createStatement()) {
			statement.executeUpdate("INSERT INTO companies (id, name, normalized_name) VALUES "
					+ "('00000000-0000-0000-0000-000000000026', 'Interval Co', 'interval co')");
			for (String source : new String[] {"'LEVER', 'default', 21600", "'LEVER', 'daily', 86400", "'WORKDAY', 'default', 21600"}) {
				statement.executeUpdate("INSERT INTO job_sources (id, company_id, provider, board_id, ingestion_interval_seconds, enabled) "
						+ "VALUES (gen_random_uuid(), '00000000-0000-0000-0000-000000000026', " + source + ", true)");
			}
			Flyway.configure().dataSource(earlier, username, password).locations("classpath:db/migration").load().migrate();
			try (var rows = statement.executeQuery("SELECT string_agg(provider || ' ' || board_id || ' ' || "
					+ "ingestion_interval_seconds, ', ' ORDER BY provider, board_id) FROM job_sources")) {
				rows.next();
				assertThat(rows.getString(1)).isEqualTo("LEVER daily 86400, LEVER default 7200, WORKDAY default 21600");
			}
		}
	}

	@Test
	void scaleUpTablesKeepBoardSearchLogosAndFinderUseWithoutAddresses() throws SQLException {
		assertThat(columns("board_crawl_runs").keySet()).contains("requested_by", "providers", "revalidate", "status", "index_id",
				"urls_read", "boards_found", "boards_checked", "sources_added", "sources_disabled", "notes", "error");
		assertThat(indexNames("board_crawl_runs")).contains("board_crawl_runs_one_active");
		assertThat(primaryKeyColumns("board_crawl_candidates")).containsExactly("provider", "board_id");
		assertThat(primaryKeyColumns("company_logos")).containsExactly("company_id");
		assertThat(primaryKeyColumns("email_finder_usage")).containsExactly("provider", "month");
		assertThat(primaryKeyColumns("email_finder_checks")).containsExactly("company_id");
		assertThat(columns("email_finder_checks").keySet()).containsExactlyInAnyOrder("company_id", "provider", "outcome",
				"checked_at");
		assertThat(columns("companies").keySet()).contains("wikidata_id", "hq_location", "hq_country", "employee_count",
				"employee_count_as_of", "info_checked_at");
		try (Connection connection = DriverManager.getConnection(jdbcUrl, username, password);
				Statement statement = connection.createStatement()) {
			// Only one board search waits or runs at a time.
			statement.executeUpdate("INSERT INTO board_crawl_runs (id, requested_by, providers, status) "
					+ "VALUES (gen_random_uuid(), 'a@example.com', '{LEVER}', 'QUEUED')");
			assertThatThrownBy(() -> statement.executeUpdate("INSERT INTO board_crawl_runs (id, requested_by, providers, status) "
					+ "VALUES (gen_random_uuid(), 'b@example.com', '{ASHBY}', 'RUNNING')")).isInstanceOf(SQLException.class);
			statement.executeUpdate("DELETE FROM board_crawl_runs");
			UUID company = UUID.randomUUID();
			statement.executeUpdate("INSERT INTO companies (id, name, normalized_name) VALUES ('" + company
					+ "', 'Logo Check', 'logo check " + company + "')");
			// SVG is never stored, and a Wikidata id must look like one.
			assertThatThrownBy(() -> statement.executeUpdate("INSERT INTO company_logos (company_id, content_type, sha256, bytes, "
					+ "source_url) VALUES ('" + company + "', 'image/svg+xml', '" + "a".repeat(64) + "', '\\x3c737667', 'https://x.example/')"))
					.isInstanceOf(SQLException.class);
			assertThatThrownBy(() -> statement.executeUpdate("UPDATE companies SET wikidata_id = 'Acme' WHERE id = '" + company + "'"))
					.isInstanceOf(SQLException.class);
			assertThatThrownBy(() -> statement.executeUpdate("INSERT INTO email_finder_usage (provider, month) "
					+ "VALUES ('x', DATE '2026-12-08')")).isInstanceOf(SQLException.class);
			statement.executeUpdate("DELETE FROM companies WHERE id = '" + company + "'");
		}
	}

	@Test
	void gmailSendingKeepsSealedTokensAndOneOpenSendPerDraft() throws SQLException {
		assertThat(columns("gmail_connections").keySet()).containsExactlyInAnyOrder("user_id", "gmail_address", "scopes",
				"refresh_token_enc", "access_token_enc", "access_expires_at", "key_id", "status", "connected_at", "updated_at");
		assertThat(primaryKeyColumns("gmail_connections")).containsExactly("user_id");
		assertThat(columns("email_sends").keySet()).containsExactlyInAnyOrder("id", "user_id", "draft_id", "recipient_hash",
				"status", "queued_at", "attempted_at", "finished_at", "gmail_message_id", "gmail_thread_id", "error_code", "seq",
				"cv_object_key", "message_id_header");
		assertThat(indexNames("email_sends")).contains("email_sends_one_open_per_draft", "idx_email_sends_queued",
				"idx_email_sends_user_attempts", "idx_email_sends_recipient");
		assertThat(primaryKeyColumns("email_send_queues")).containsExactly("user_id");
		assertThat(columns("outreach_drafts").keySet()).contains("sent_via", "bounced_at");
		try (Connection connection = openConnection(); Statement statement = connection.createStatement()) {
			UUID userId = UUID.randomUUID();
			UUID company = UUID.randomUUID();
			UUID source = UUID.randomUUID();
			UUID job = UUID.randomUUID();
			UUID draftId = UUID.randomUUID();
			insertUser(connection, userId, "sending-" + userId + "@example.com");
			statement.executeUpdate("INSERT INTO companies (id, name, normalized_name) VALUES ('" + company + "', 'Send Co', "
					+ "'send co " + company + "')");
			statement.executeUpdate("INSERT INTO job_sources (id, company_id, provider, board_id, enabled) VALUES ('" + source
					+ "', '" + company + "', 'LEVER', 'send-" + source + "', false)");
			statement.executeUpdate("INSERT INTO jobs (id, company_id, source_id, external_id, title, description, apply_url, "
					+ "source_url, normalized_title, normalized_company, normalized_location, normalized_description) VALUES ('"
					+ job + "', '" + company + "', '" + source + "', 'x', 'T', 'D', 'https://a.example', 'https://a.example', "
					+ "'t', 'c', '', 'd')");
			String hash = "'" + "b".repeat(64) + "'";
			// A styled email waiting to be sent has someone to send it to.
			assertThatThrownBy(() -> statement.executeUpdate("INSERT INTO outreach_drafts (id, user_id, job_id, draft_type, content, "
					+ "style, status) VALUES (gen_random_uuid(), '" + userId + "', '" + job + "', 'EMAIL', 'x', 'GAP_PROOF', 'SENDING')"))
					.isInstanceOf(SQLException.class);
			statement.executeUpdate("INSERT INTO outreach_drafts (id, user_id, job_id, draft_type, content, style, status, "
					+ "recipient_email, recipient_hash, recipient_source) VALUES ('" + draftId + "', '" + userId + "', '" + job
					+ "', 'EMAIL', 'x', 'GAP_PROOF', 'SENDING', 'a@b.example', " + hash + ", 'CANDIDATE')");
			// Sent says how, and a bounce comes only after a send.
			assertThatThrownBy(() -> statement.executeUpdate("UPDATE outreach_drafts SET sent_at = now() WHERE id = '" + draftId + "'"))
					.isInstanceOf(SQLException.class);
			assertThatThrownBy(() -> statement.executeUpdate("UPDATE outreach_drafts SET bounced_at = now() WHERE id = '" + draftId
					+ "'")).isInstanceOf(SQLException.class);
			assertThatThrownBy(() -> statement.executeUpdate("UPDATE outreach_drafts SET sent_via = 'PIGEON', sent_at = now() "
					+ "WHERE id = '" + draftId + "'")).isInstanceOf(SQLException.class);

			String send = "INSERT INTO email_sends (id, user_id, draft_id, recipient_hash, status, attempted_at, gmail_message_id) "
					+ "VALUES (gen_random_uuid(), '" + userId + "', '" + draftId + "', " + hash + ", '%s', %s, %s)";
			statement.executeUpdate(send.formatted("QUEUED", "NULL", "NULL"));
			// One waiting or running send per draft; a send under way was attempted; a sent one has Gmail's id.
			assertThatThrownBy(() -> statement.executeUpdate(send.formatted("QUEUED", "NULL", "NULL"))).isInstanceOf(SQLException.class);
			statement.executeUpdate("UPDATE email_sends SET status = 'CANCELLED' WHERE draft_id = '" + draftId + "'");
			assertThatThrownBy(() -> statement.executeUpdate(send.formatted("SENDING", "NULL", "NULL"))).isInstanceOf(SQLException.class);
			assertThatThrownBy(() -> statement.executeUpdate(send.formatted("SENT", "now()", "NULL"))).isInstanceOf(SQLException.class);
			statement.executeUpdate(send.formatted("SENT", "now()", "'msg-1'"));
			assertThatThrownBy(() -> statement.executeUpdate(send.formatted("LOST", "now()", "NULL"))).isInstanceOf(SQLException.class);

			// Tokens and the queue: an address in lower case, an access token with its expiry, a pause with its reason.
			String connection1 = "INSERT INTO gmail_connections (user_id, gmail_address, scopes, refresh_token_enc, key_id%s) "
					+ "VALUES ('" + userId + "', '%s', 's', 'gt1.k.x', 'k'%s)";
			assertThatThrownBy(() -> statement.executeUpdate(connection1.formatted("", "Asha@Gmail.com", "")))
					.isInstanceOf(SQLException.class);
			assertThatThrownBy(() -> statement.executeUpdate(connection1.formatted(", access_token_enc", "asha@gmail.com",
					", 'gt1.k.y'"))).isInstanceOf(SQLException.class);
			statement.executeUpdate(connection1.formatted("", "asha@gmail.com", ""));
			assertThatThrownBy(() -> statement.executeUpdate("UPDATE gmail_connections SET status = 'BROKEN' WHERE user_id = '"
					+ userId + "'")).isInstanceOf(SQLException.class);
			assertThatThrownBy(() -> statement.executeUpdate("INSERT INTO email_send_queues (user_id, paused_at) VALUES ('" + userId
					+ "', now())")).isInstanceOf(SQLException.class);
			statement.executeUpdate("INSERT INTO email_send_queues (user_id, paused_at, pause_code) VALUES ('" + userId
					+ "', now(), 'GMAIL_RATE_LIMITED')");

			// Removing the draft keeps its sends for the limits; deleting the account removes everything.
			statement.executeUpdate("DELETE FROM outreach_drafts WHERE id = '" + draftId + "'");
			assertThat(queryStrings("SELECT count(*)::text FROM email_sends WHERE user_id = '" + userId + "' AND draft_id IS NULL"))
					.containsExactly("2");
			statement.executeUpdate("DELETE FROM users WHERE id = '" + userId + "'");
			assertThat(queryStrings("SELECT count(*)::text FROM email_sends WHERE user_id = '" + userId + "'")).containsExactly("0");
			assertThat(queryStrings("SELECT count(*)::text FROM gmail_connections WHERE user_id = '" + userId + "'"))
					.containsExactly("0");
			assertThat(queryStrings("SELECT count(*)::text FROM email_send_queues WHERE user_id = '" + userId + "'"))
					.containsExactly("0");
			statement.executeUpdate("DELETE FROM jobs WHERE id = '" + job + "'");
			statement.executeUpdate("DELETE FROM job_sources WHERE id = '" + source + "'");
			statement.executeUpdate("DELETE FROM companies WHERE id = '" + company + "'");
		}
	}

	@Test
	void aFollowUpBelongsToOneEmailAndEachNumberIsUsedOnce() throws SQLException {
		assertThat(columns("outreach_drafts").keySet()).contains("attach_cv", "cv_filename", "follow_up_to", "follow_up_number",
				"replied_at");
		assertThat(indexNames("outreach_drafts")).contains("outreach_drafts_one_email_per_job",
				"outreach_drafts_one_follow_up_each", "idx_outreach_drafts_follow_ups");
		try (Connection connection = openConnection(); Statement statement = connection.createStatement()) {
			UUID userId = UUID.randomUUID();
			UUID company = UUID.randomUUID();
			UUID source = UUID.randomUUID();
			UUID job = UUID.randomUUID();
			UUID first = UUID.randomUUID();
			insertUser(connection, userId, "follow-ups-" + userId + "@example.com");
			statement.executeUpdate("INSERT INTO companies (id, name, normalized_name) VALUES ('" + company + "', 'Follow Co', "
					+ "'follow co " + company + "')");
			statement.executeUpdate("INSERT INTO job_sources (id, company_id, provider, board_id, enabled) VALUES ('" + source
					+ "', '" + company + "', 'LEVER', 'follow-" + source + "', false)");
			statement.executeUpdate("INSERT INTO jobs (id, company_id, source_id, external_id, title, description, apply_url, "
					+ "source_url, normalized_title, normalized_company, normalized_location, normalized_description) VALUES ('"
					+ job + "', '" + company + "', '" + source + "', 'x', 'T', 'D', 'https://a.example', 'https://a.example', "
					+ "'t', 'c', '', 'd')");
			String draft = "INSERT INTO outreach_drafts (id, user_id, job_id, draft_type, content, style, status, recipient_email, "
					+ "recipient_hash, recipient_source, follow_up_to, follow_up_number) VALUES (%s, '" + userId + "', '" + job
					+ "', 'EMAIL', 'x', 'GAP_PROOF', 'READY', 'a@b.example', '" + "c".repeat(64) + "', 'CANDIDATE', %s, %s)";
			statement.executeUpdate(draft.formatted("'" + first + "'", "NULL", "NULL"));
			assertThat(queryStrings("SELECT attach_cv::text FROM outreach_drafts WHERE id = '" + first + "'"))
					.as("the CV goes with a new email unless the candidate turns it off").containsExactly("true");
			// Only a sent email has an attached file's name or an answer.
			assertThatThrownBy(() -> statement.executeUpdate("UPDATE outreach_drafts SET cv_filename = 'cv.pdf' WHERE id = '"
					+ first + "'")).isInstanceOf(SQLException.class);
			assertThatThrownBy(() -> statement.executeUpdate("UPDATE outreach_drafts SET replied_at = now() WHERE id = '" + first
					+ "'")).isInstanceOf(SQLException.class);

			String next = "gen_random_uuid()";
			String to = "'" + first + "'";
			assertThatThrownBy(() -> statement.executeUpdate(draft.formatted(next, "NULL", "NULL")))
					.as("one application email per listing").isInstanceOf(SQLException.class);
			assertThatThrownBy(() -> statement.executeUpdate(draft.formatted(next, to, "NULL"))).isInstanceOf(SQLException.class);
			assertThatThrownBy(() -> statement.executeUpdate(draft.formatted(next, "NULL", "1"))).isInstanceOf(SQLException.class);
			statement.executeUpdate(draft.formatted(next, to, "1"));
			assertThatThrownBy(() -> statement.executeUpdate(draft.formatted(next, to, "1"))).isInstanceOf(SQLException.class);
			statement.executeUpdate("UPDATE outreach_drafts SET status = 'CLOSED' WHERE follow_up_to = " + to);
			statement.executeUpdate(draft.formatted(next, to, "1"));

			// Removing the email removes its follow-ups.
			statement.executeUpdate("DELETE FROM outreach_drafts WHERE id = " + to);
			assertThat(queryStrings("SELECT count(*)::text FROM outreach_drafts WHERE user_id = '" + userId + "'"))
					.containsExactly("0");
			statement.executeUpdate("DELETE FROM users WHERE id = '" + userId + "'");
			statement.executeUpdate("DELETE FROM jobs WHERE id = '" + job + "'");
			statement.executeUpdate("DELETE FROM job_sources WHERE id = '" + source + "'");
			statement.executeUpdate("DELETE FROM companies WHERE id = '" + company + "'");
		}
	}

	@Test
	void styledDraftsKeepTheirStateAndACompleteCopyOfTheirRecipient() throws SQLException {
		assertThat(columns("outreach_drafts").keySet()).contains("status", "status_changed_at", "style", "batch_id",
				"reservation_id", "contact_id", "recipient_email", "recipient_hash", "recipient_name", "recipient_role",
				"recipient_source", "recipient_source_url", "recipient_confidence", "error_code", "notice", "rewrite_count",
				"ready_at", "sent_at");
		assertThat(indexNames("outreach_drafts")).contains("outreach_drafts_one_email_per_job",
				"idx_outreach_drafts_in_progress", "idx_outreach_drafts_recipient");
		assertThat(columns("candidate_profiles").keySet()).contains("outreach_style");
		assertThat(columns("ai_usage").keySet()).contains("cached_input_tokens");
		try (Connection connection = openConnection(); Statement statement = connection.createStatement()) {
			UUID userId = UUID.randomUUID();
			UUID company = UUID.randomUUID();
			UUID source = UUID.randomUUID();
			UUID job = UUID.randomUUID();
			insertUser(connection, userId, "drafts-" + userId + "@example.com");
			statement.executeUpdate("INSERT INTO companies (id, name, normalized_name) VALUES ('" + company + "', 'Drafts Co', "
					+ "'drafts co " + company + "')");
			statement.executeUpdate("INSERT INTO job_sources (id, company_id, provider, board_id, enabled) VALUES ('" + source
					+ "', '" + company + "', 'LEVER', 'drafts-" + source + "', false)");
			statement.executeUpdate("INSERT INTO jobs (id, company_id, source_id, external_id, title, description, apply_url, "
					+ "source_url, normalized_title, normalized_company, normalized_location, normalized_description) VALUES ('"
					+ job + "', '" + company + "', '" + source + "', 'x', 'T', 'D', 'https://a.example', 'https://a.example', "
					+ "'t', 'c', '', 'd')");
			String draft = "INSERT INTO outreach_drafts (id, user_id, job_id, draft_type, content, style, status, recipient_email, "
					+ "recipient_hash, recipient_source) VALUES (gen_random_uuid(), '" + userId + "', '" + job + "', 'EMAIL', 'x', %s, "
					+ "'%s', %s, %s, %s)";
			String hash = "'" + "a".repeat(64) + "'";
			// A ready styled email has someone to go to; the copy of the address is complete and lower-cased.
			assertThatThrownBy(() -> statement.executeUpdate(draft.formatted("'GAP_PROOF'", "READY", "NULL", "NULL", "NULL")))
					.isInstanceOf(SQLException.class);
			assertThatThrownBy(() -> statement.executeUpdate(draft.formatted("'GAP_PROOF'", "READY", "'a@b.example'", "NULL",
					"'CANDIDATE'"))).isInstanceOf(SQLException.class);
			assertThatThrownBy(() -> statement.executeUpdate(draft.formatted("'GAP_PROOF'", "READY", "'A@b.example'", hash,
					"'CANDIDATE'"))).isInstanceOf(SQLException.class);
			assertThatThrownBy(() -> statement.executeUpdate(draft.formatted("'LETTER'", "QUEUED", "NULL", "NULL", "NULL")))
					.isInstanceOf(SQLException.class);
			statement.executeUpdate(draft.formatted("'GAP_PROOF'", "READY", "'a@b.example'", hash, "'CANDIDATE'"));
			// One styled email per listing; drafts written on request are not limited.
			assertThatThrownBy(() -> statement.executeUpdate(draft.formatted("'FOUR_LINES'", "QUEUED", "NULL", "NULL", "NULL")))
					.isInstanceOf(SQLException.class);
			statement.executeUpdate(draft.formatted("NULL", "READY", "NULL", "NULL", "NULL"));
			statement.executeUpdate(draft.formatted("NULL", "READY", "NULL", "NULL", "NULL"));
			// A sent email may lose its recipient when the person asks for their data to be deleted.
			statement.executeUpdate("UPDATE outreach_drafts SET status = 'SENT' WHERE style IS NOT NULL");
			statement.executeUpdate("UPDATE outreach_drafts SET recipient_email = NULL, recipient_hash = NULL, "
					+ "recipient_source = NULL WHERE style IS NOT NULL");
			statement.executeUpdate("DELETE FROM outreach_drafts WHERE user_id = '" + userId + "'");
			statement.executeUpdate("DELETE FROM jobs WHERE id = '" + job + "'");
			statement.executeUpdate("DELETE FROM job_sources WHERE id = '" + source + "'");
			statement.executeUpdate("DELETE FROM companies WHERE id = '" + company + "'");
		}
	}

	@Test
	void publishedContactsKeepTheirSourceAndSuppressionHoldsOnlyHashes() throws SQLException {
		assertThat(columns("companies").keySet()).contains("domain", "domain_source");
		assertThat(columns("company_contacts").keySet()).contains("company_id", "owner_user_id", "job_id",
				"operator_contact_id", "email", "email_hash", "contact_type", "source", "source_url", "evidence", "confidence",
				"verification_status", "flags", "checked_at", "discovered_at");
		assertThat(columns("company_contacts").get("source_url").nullable()).isEqualTo("NO");
		assertThat(columns("suppression_list").keySet()).containsExactlyInAnyOrder("email_hash", "reason", "created_at");
		assertThat(columns("opt_out_requests").keySet()).containsExactlyInAnyOrder("email_hash", "created_at");
		assertThat(primaryKeyColumns("email_domains")).containsExactly("domain");
		assertThat(primaryKeyColumns("contact_site_checks")).containsExactly("company_id");
		assertThat(indexNames("contact_discovery_runs")).contains("idx_contact_discovery_runs_created",
				"idx_contact_discovery_runs_company");
		try (Connection connection = openConnection(); Statement statement = connection.createStatement()) {
			UUID company = UUID.randomUUID();
			statement.executeUpdate("INSERT INTO companies (id, name, normalized_name) VALUES ('" + company
					+ "', 'Contacts Co', 'contacts co " + company + "')");
			// A domain always says where it came from.
			assertThatThrownBy(() -> statement.executeUpdate(
					"UPDATE companies SET domain = 'acme.com' WHERE id = '" + company + "'")).isInstanceOf(SQLException.class);
			statement.executeUpdate("UPDATE companies SET domain = 'acme.com', domain_source = 'OPERATOR' WHERE id = '" + company + "'");
			String site = "INSERT INTO company_contacts (company_id, email, email_hash, contact_type, source, source_url, "
					+ "confidence, verification_status) VALUES ('" + company + "', '%s', '%s', 'GENERIC_INBOX', '%s', "
					+ "'https://acme.com/careers', 0.8, 'PUBLISHED')";
			statement.executeUpdate(site.formatted("jobs@acme.com", "a".repeat(64), "COMPANY_SITE"));
			// One row per address and source for an employer, even with no owner or listing (nulls count as equal).
			assertThatThrownBy(() -> statement.executeUpdate(site.formatted("jobs@acme.com", "a".repeat(64), "COMPANY_SITE")))
					.isInstanceOf(SQLException.class);
			// Addresses are stored lower-cased; a posting contact needs its listing.
			assertThatThrownBy(() -> statement.executeUpdate(site.formatted("Jobs@acme.com", "b".repeat(64), "COMPANY_SITE")))
					.isInstanceOf(SQLException.class);
			assertThatThrownBy(() -> statement.executeUpdate(site.formatted("hr@acme.com", "d".repeat(64), "JOB_POSTING")))
					.isInstanceOf(SQLException.class);
			assertThatThrownBy(() -> statement.executeUpdate(
					"INSERT INTO suppression_list (email_hash, reason) VALUES ('" + "c".repeat(64) + "', 'BORED')"))
					.isInstanceOf(SQLException.class);
			statement.executeUpdate("DELETE FROM companies WHERE id = '" + company + "'");
		}
	}

	@Test
	void listingsKeepTheirAnalysisAndCandidatesTheirPrecomputedMatches() throws SQLException {
		assertThat(columns("jobs").keySet()).contains("analysis", "analysis_hash", "analyzed_at", "max_experience_years",
				"seniority", "role_family");
		assertThat(columns("jobs").get("analysis").dataType()).isEqualTo("jsonb");
		assertThat(primaryKeyColumns("job_matches")).containsExactly("user_id", "job_id");
		assertThat(indexNames("job_matches")).contains("idx_job_matches_ranked", "idx_job_matches_job");
		assertThat(primaryKeyColumns("hidden_jobs")).containsExactly("user_id", "job_id");
		assertThat(columns("job_match_state").keySet()).contains("profile_hash", "score_version", "computed_at",
				"refreshed_at", "viewed_at");
		assertThat(columns("candidate_profiles").keySet()).contains("checklist_dismissed_at");
		try (Connection connection = DriverManager.getConnection(jdbcUrl, username, password);
				Statement statement = connection.createStatement()) {
			UUID userId = UUID.randomUUID();
			insertUser(connection, userId, "matches-" + userId + "@example.com");
			// Match state records both refresh times; only one task per kind and key may wait, however many run.
			assertThatThrownBy(() -> statement.executeUpdate("INSERT INTO job_match_state (user_id, profile_hash, "
					+ "score_version, computed_at, refreshed_at) VALUES ('" + userId + "', 'h', 'v', now(), NULL)"))
					.isInstanceOf(SQLException.class);
			statement.executeUpdate("INSERT INTO background_tasks (id, kind, dedupe_key) VALUES (gen_random_uuid(), 'K', 'a')");
			assertThatThrownBy(() -> statement.executeUpdate(
					"INSERT INTO background_tasks (id, kind, dedupe_key) VALUES (gen_random_uuid(), 'K', 'a')"))
					.isInstanceOf(SQLException.class);
			statement.executeUpdate("UPDATE background_tasks SET status = 'RUNNING' WHERE kind = 'K'");
			statement.executeUpdate("INSERT INTO background_tasks (id, kind, dedupe_key) VALUES (gen_random_uuid(), 'K', 'a')");
			assertThatThrownBy(() -> statement.executeUpdate("UPDATE background_tasks SET status = 'DONE'"))
					.isInstanceOf(SQLException.class);
			statement.executeUpdate("DELETE FROM background_tasks WHERE kind = 'K'");
		}
	}

	@Test
	void matchingProfileEditsAreStoredApartFromConfirmedFacts() throws SQLException {
		Map<String, ColumnInfo> profiles = columns("candidate_profiles");
		assertThat(profiles.get("match_overrides").dataType()).isEqualTo("jsonb");
		assertThat(profiles.get("match_overrides").nullable()).isEqualTo("NO");
		assertThat(profiles.get("preferred_locations").nullable()).isEqualTo("NO");
	}

	@Test
	void creditLedgerRefusesNegativeBalancesAndReusedKeys() throws SQLException {
		assertThat(columns("credit_transactions").keySet()).contains("user_id", "delta", "kind", "reason", "draft_id",
				"reservation_id", "idempotency_key", "created_at");
		assertThat(columns("credit_reservations").keySet()).contains("user_id", "draft_id", "status", "expires_at",
				"settled_at", "release_reason", "idempotency_key");
		assertThat(indexNames("credit_reservations")).contains("idx_credit_reservations_active", "idx_credit_reservations_expiry");
		try (Connection connection = DriverManager.getConnection(jdbcUrl, username, password)) {
			UUID userId = UUID.randomUUID();
			insertUser(connection, userId, "ledger-" + userId + "@example.com");
			try (Statement statement = connection.createStatement()) {
				statement.executeUpdate("INSERT INTO credit_accounts (user_id, balance) VALUES ('" + userId + "', 1)");
				assertThatThrownBy(() -> statement.executeUpdate(
						"UPDATE credit_accounts SET balance = -1 WHERE user_id = '" + userId + "'"))
						.isInstanceOf(SQLException.class);
				statement.executeUpdate("INSERT INTO credit_transactions (id, user_id, delta, kind, reason, idempotency_key) "
						+ "VALUES (gen_random_uuid(), '" + userId + "', 1, 'GRANT', 'Free plan', 'k-1')");
				assertThatThrownBy(() -> statement.executeUpdate(
						"INSERT INTO credit_transactions (id, user_id, delta, kind, reason, idempotency_key) "
								+ "VALUES (gen_random_uuid(), '" + userId + "', 1, 'GRANT', 'Free plan', 'k-1')"))
						.isInstanceOf(SQLException.class);
				assertThatThrownBy(() -> statement.executeUpdate(
						"INSERT INTO credit_reservations (id, user_id, reason, idempotency_key, status, expires_at, settled_at) "
								+ "VALUES (gen_random_uuid(), '" + userId + "', 'Draft', 'r-1', 'RESERVED', now(), now())"))
						.isInstanceOf(SQLException.class);
			}
		}
	}

	@Test
	void createsTheIdentityProfileAndResumeTables() throws SQLException {
		assertThat(queryStrings("""
				SELECT table_name
				FROM information_schema.tables
				WHERE table_schema = 'public' AND table_type = 'BASE TABLE'
				ORDER BY table_name
				""")).containsExactly("ai_usage", "application_answers", "application_events", "application_reminders", "applications", "auth_tokens", "background_tasks", "board_crawl_candidates", "board_crawl_runs", "candidate_feedback", "candidate_profiles", "careers_page_readings", "companies", "company_contacts", "company_logos", "contact_discovery_runs", "contact_reports", "contact_site_checks",
					"credit_accounts", "credit_reservations", "credit_transactions", "email_domains", "email_finder_checks", "email_finder_usage", "email_send_queues", "email_sends", "extension_keys", "external_identities", "flyway_schema_history", "gmail_connections", "hidden_jobs", "ingestion_runs", "ingestion_source_locks", "job_alert_items", "job_alerts", "job_match_state", "job_matches", "job_reports", "job_skills", "job_source_audit", "job_source_references", "job_sources", "job_status_history", "jobs", "oidc_link_requests", "opt_out_requests", "outreach_drafts", "product_events",
					"public_hiring_contacts", "readiness_dismissals", "readiness_rubrics", "reminder_notifications", "reminder_preferences", "resume_extractions", "resume_storage_cleanup", "resume_upload_intents", "resumes", "saved_answers", "saved_jobs", "suppression_list", "users");
	}

	@Test
	void careerWorkspaceTablesKeepSourceAndCandidateOwnershipMetadata() throws SQLException {
		assertThat(columns("jobs").keySet()).contains("source_id", "external_id", "apply_url", "source_url", "owner_user_id", "first_seen_at", "last_verified_at", "status");
		assertThat(indexNames("jobs")).contains("jobs_source_id_external_id_key", "idx_jobs_active_title", "idx_jobs_freshness");
		assertThat(columns("jobs").keySet()).contains("normalized_title", "normalized_company", "normalized_location", "normalized_description", "canonical_url", "content_fingerprint", "deduplication_status");
		assertThat(columns("job_source_references").keySet()).contains("job_id", "source_id", "external_id", "original_url", "canonical_url", "first_seen_at", "last_verified_at", "status");
		assertThat(indexNames("job_source_references")).contains("job_source_references_source_id_external_id_key", "idx_job_source_refs_job", "idx_job_source_refs_canonical_url");
		assertThat(columns("applications").keySet()).contains("user_id", "job_id", "stage", "applied_at", "notes");
		assertThat(primaryKeyColumns("saved_jobs")).containsExactly("user_id", "job_id");
		assertThat(columns("outreach_drafts").keySet()).contains("user_id", "job_id", "content", "ai_consent_at", "ai_model", "prompt_version");
	}

	@Test
	void jobSourcesCarryPolicyReviewVerificationAndHistory() throws SQLException {
		assertThat(columns("companies").keySet()).contains("website", "industry");
		assertThat(columns("job_sources").keySet()).contains("careers_url", "india_only", "policy_status", "policy_note",
				"terms_reviewed_at", "permitted_fields", "requests_per_minute", "verification_status", "last_verified_at");
		assertThat(columns("job_sources").get("policy_status").nullable()).isEqualTo("NO");
		assertThat(columns("ingestion_runs").keySet()).contains("closed", "rate_limit_responses");
		assertThat(primaryKeyColumns("job_skills")).containsExactly("job_id", "skill");
		assertThat(indexNames("job_status_history")).contains("idx_job_status_history_job");
		assertThat(indexNames("job_source_audit")).contains("idx_job_source_audit_source");
		assertThat(queryStrings("""
				SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = 'job_sources_provider_check'
				""")).singleElement().asString().contains("'JOBICY'", "'REMOTE_OK'", "'CAREERS_PAGE'", "'USER_SUBMITTED'",
						"'SMARTRECRUITERS'", "'WORKABLE'", "'RECRUITEE'", "'PERSONIO'", "'WORKDAY'", "'ADZUNA'", "'JOOBLE'",
						"'KEKA'", "'ZOHO_RECRUIT'", "'ORACLE'");
		assertThat(columns("ai_usage").get("user_id").nullable()).isEqualTo("YES");
	}

	@Test
	void candidateProfilesStoreOnlyConfirmedResumeFactsSeparately() throws SQLException {
		Map<String, ColumnInfo> profiles = columns("candidate_profiles");
		assertThat(profiles.get("verified_resume_facts").dataType()).isEqualTo("jsonb");
		assertThat(profiles.get("verified_resume_facts").nullable()).isEqualTo("NO");
		Map<String, ColumnInfo> extractions = columns("resume_extractions");
		assertThat(extractions.keySet()).contains("schema_version", "extraction_status", "review_status",
				"extracted_data", "review_data", "confirmed_data", "source_object_key", "owner_id");
	}

	@Test
	void resumeTablesEnforceSingleOwnerAndBoundedPrivateObjectMetadata() throws SQLException {
		Map<String, ColumnInfo> resumes = columns("resumes");
		assertThat(resumes.keySet()).containsExactlyInAnyOrder("id", "user_id", "original_filename",
				"object_key", "file_extension", "mime_type", "file_size", "upload_status",
				"storage_provider", "malware_scan_status", "extraction_status", "extracted_text",
				"extraction_error_code", "extraction_started_at", "extraction_completed_at",
				"created_at", "updated_at", "version");
		assertThat(resumes.get("user_id").nullable()).isEqualTo("NO");
		assertThat(resumes.get("object_key").nullable()).isEqualTo("NO");
		assertThat(indexNames("resumes")).contains("resumes_user_id_key", "resumes_object_key_key");
		assertThat(indexNames("resume_upload_intents")).contains("resume_upload_intents_user_id_key",
				"resume_upload_intents_object_key_key", "idx_resume_upload_intents_created_at");
		assertThat(indexNames("resume_storage_cleanup")).contains("resume_storage_cleanup_object_key_key",
				"idx_resume_storage_cleanup_due");

		UUID userId = UUID.randomUUID();
		try (Connection connection = openConnection()) {
			insertUser(connection, userId, "resume-migration-" + UUID.randomUUID() + "@example.com");
			insertResume(connection, userId, "resume/" + UUID.randomUUID() + ".pdf");
			assertThatThrownBy(() -> insertResume(connection, userId, "resume/" + UUID.randomUUID() + ".pdf"))
					.isInstanceOf(SQLException.class);
		}
	}

	@Test
	void usersTableHasUuidKeyUniqueEmailAndTimestamps() throws SQLException {
		Map<String, ColumnInfo> columns = columns("users");

		assertThat(columns.keySet()).containsExactlyInAnyOrder(
				"id", "email", "password_hash", "email_verified_at", "created_at", "updated_at");
		assertThat(columns.get("id").dataType()).isEqualTo("uuid");
		assertThat(columns.get("id").nullable()).isEqualTo("NO");
		assertThat(columns.get("id").defaultValue()).contains("gen_random_uuid()");
		assertThat(columns.get("email").dataType()).isEqualTo("text");
		assertThat(columns.get("email").nullable()).isEqualTo("NO");
		assertThat(columns.get("password_hash").dataType()).isEqualTo("text");
		assertThat(columns.get("password_hash").nullable()).isEqualTo("YES");
		assertThat(columns.get("email_verified_at").dataType()).isEqualTo("timestamp with time zone");
		assertThat(columns.get("email_verified_at").nullable()).isEqualTo("YES");
		assertThat(columns.get("created_at").dataType()).isEqualTo("timestamp with time zone");
		assertThat(columns.get("created_at").nullable()).isEqualTo("NO");
		assertThat(columns.get("created_at").defaultValue()).contains("now()");
		assertThat(columns.get("updated_at").dataType()).isEqualTo("timestamp with time zone");
		assertThat(columns.get("updated_at").nullable()).isEqualTo("NO");
		assertThat(primaryKeyColumns("users")).containsExactly("id");
		assertThat(indexNames("users")).contains("users_email_key");
	}

	@Test
	void authTokensTableStoresHashedSingleUseExpiringTokens() throws SQLException {
		Map<String, ColumnInfo> columns = columns("auth_tokens");

		assertThat(columns.keySet()).containsExactlyInAnyOrder(
				"id", "user_id", "type", "token_hash", "expires_at", "consumed_at", "created_at", "updated_at");
		assertThat(columns.get("id").dataType()).isEqualTo("uuid");
		assertThat(columns.get("id").defaultValue()).contains("gen_random_uuid()");
		assertThat(columns.get("user_id").dataType()).isEqualTo("uuid");
		assertThat(columns.get("user_id").nullable()).isEqualTo("NO");
		assertThat(columns.get("type").nullable()).isEqualTo("NO");
		assertThat(columns.get("token_hash").dataType()).isEqualTo("text");
		assertThat(columns.get("token_hash").nullable()).isEqualTo("NO");
		assertThat(columns.get("expires_at").nullable()).isEqualTo("NO");
		assertThat(columns.get("consumed_at").nullable()).isEqualTo("YES");
		assertThat(primaryKeyColumns("auth_tokens")).containsExactly("id");
		assertThat(indexNames("auth_tokens")).contains(
				"idx_auth_tokens_user_id_type", "idx_auth_tokens_expires_at", "uq_auth_tokens_token_hash");
		assertThat(queryStrings("""
				SELECT ccu.table_name
				FROM information_schema.table_constraints tc
				JOIN information_schema.referential_constraints rc
				  ON rc.constraint_name = tc.constraint_name
				JOIN information_schema.constraint_column_usage ccu
				  ON ccu.constraint_name = rc.unique_constraint_name
				WHERE tc.table_schema = 'public'
				  AND ccu.table_schema = 'public'
				  AND tc.table_name = 'auth_tokens'
				  AND tc.constraint_type = 'FOREIGN KEY'
				""")).containsExactly("users");
		assertThat(queryStrings("""
				SELECT rc.delete_rule
				FROM information_schema.table_constraints tc
				JOIN information_schema.referential_constraints rc
				  ON rc.constraint_name = tc.constraint_name
				WHERE tc.table_schema = 'public'
				  AND tc.table_name = 'auth_tokens'
				  AND tc.constraint_type = 'FOREIGN KEY'
				""")).containsExactly("CASCADE");
	}

	@Test
	void authTokensOnlyAcceptKnownTypesAndFixedLengthHashes() throws SQLException {
		UUID userId = UUID.randomUUID();

		try (Connection connection = openConnection()) {
			insertUser(connection, userId, "token-check-" + UUID.randomUUID() + "@example.com");

			assertThatThrownBy(() -> insertAuthToken(connection, userId, "UNKNOWN_TYPE", "a".repeat(64)))
					.isInstanceOf(SQLException.class)
					.hasMessageContaining("auth_tokens_type_check");
			assertThatThrownBy(() -> insertAuthToken(connection, userId, "PASSWORD_RESET", "short"))
					.isInstanceOf(SQLException.class)
					.hasMessageContaining("auth_tokens_token_hash_check");
		}
	}

	@Test
	void tokenHashIsUnique() throws SQLException {
		UUID userId = UUID.randomUUID();
		String hash = "b".repeat(64);

		try (Connection connection = openConnection()) {
			insertUser(connection, userId, "token-unique-" + UUID.randomUUID() + "@example.com");
			insertAuthToken(connection, userId, "EMAIL_VERIFICATION", hash);

			assertThatThrownBy(() -> insertAuthToken(connection, userId, "PASSWORD_RESET", hash))
					.isInstanceOf(SQLException.class)
					.hasMessageContaining("uq_auth_tokens_token_hash");
		}
	}

	@Test
	void deletingUserCascadesToAuthTokens() throws SQLException {
		UUID userId = UUID.randomUUID();

		try (Connection connection = openConnection()) {
			insertUser(connection, userId, "token-cascade-" + UUID.randomUUID() + "@example.com");
			insertAuthToken(connection, userId, "EMAIL_VERIFICATION", "c".repeat(64));
			assertThat(countAuthTokens(connection, userId)).isEqualTo(1);

			try (PreparedStatement statement = connection.prepareStatement("DELETE FROM users WHERE id = ?")) {
				statement.setObject(1, userId);
				statement.executeUpdate();
			}

			assertThat(countAuthTokens(connection, userId)).isZero();
		}
	}

	@Test
	void authTokenUpdatedAtChangesWhenRowIsUpdated() throws SQLException {
		UUID userId = UUID.randomUUID();
		String hash = "d".repeat(64);

		try (Connection connection = openConnection()) {
			insertUser(connection, userId, "token-time-" + UUID.randomUUID() + "@example.com");
			insertAuthToken(connection, userId, "PASSWORD_RESET", hash);
			OffsetDateTime before = authTokenUpdatedAt(connection, hash);

			try (PreparedStatement statement = connection.prepareStatement(
					"UPDATE auth_tokens SET consumed_at = now() WHERE token_hash = ?")) {
				statement.setString(1, hash);
				statement.executeUpdate();
			}

			assertThat(authTokenUpdatedAt(connection, hash)).isAfter(before);
		}
	}

	@Test
	void externalIdentitiesTableHasUuidKeyForeignKeyIndexesAndTimestamps() throws SQLException {
		Map<String, ColumnInfo> columns = columns("external_identities");

		assertThat(columns.keySet()).containsExactlyInAnyOrder(
				"id", "user_id", "provider", "subject", "created_at", "updated_at");
		assertThat(columns.get("id").dataType()).isEqualTo("uuid");
		assertThat(columns.get("id").defaultValue()).contains("gen_random_uuid()");
		assertThat(columns.get("user_id").dataType()).isEqualTo("uuid");
		assertThat(columns.get("user_id").nullable()).isEqualTo("NO");
		assertThat(columns.get("provider").dataType()).isEqualTo("text");
		assertThat(columns.get("subject").dataType()).isEqualTo("text");
		assertThat(columns.get("created_at").dataType()).isEqualTo("timestamp with time zone");
		assertThat(columns.get("updated_at").dataType()).isEqualTo("timestamp with time zone");
		assertThat(primaryKeyColumns("external_identities")).containsExactly("id");
		assertThat(indexNames("external_identities")).contains(
				"idx_external_identities_user_id", "uq_external_identities_provider_subject");
		assertThat(queryStrings("""
				SELECT ccu.table_name
				FROM information_schema.table_constraints tc
				JOIN information_schema.referential_constraints rc
				  ON rc.constraint_name = tc.constraint_name
				JOIN information_schema.constraint_column_usage ccu
				  ON ccu.constraint_name = rc.unique_constraint_name
				WHERE tc.table_schema = 'public'
				  AND ccu.table_schema = 'public'
				  AND tc.table_name = 'external_identities'
				  AND tc.constraint_type = 'FOREIGN KEY'
				""")).containsExactly("users");
		assertThat(queryStrings("""
				SELECT rc.delete_rule
				FROM information_schema.table_constraints tc
				JOIN information_schema.referential_constraints rc
				  ON rc.constraint_name = tc.constraint_name
				WHERE tc.table_schema = 'public'
				  AND tc.table_name = 'external_identities'
				  AND tc.constraint_type = 'FOREIGN KEY'
				""")).containsExactly("CASCADE");
	}

	@Test
	void providerAndSubjectPairIsUnique() throws SQLException {
		UUID userId = UUID.randomUUID();
		String subject = "subject-" + UUID.randomUUID();

		try (Connection connection = openConnection()) {
			insertUser(connection, userId, "unique-" + UUID.randomUUID() + "@example.com");
			insertIdentity(connection, userId, "linkedin", subject);

			assertThatThrownBy(() -> insertIdentity(connection, userId, "linkedin", subject))
					.isInstanceOf(SQLException.class)
					.hasMessageContaining("uq_external_identities_provider_subject");
		}
	}

	@Test
	void deletingUserCascadesToExternalIdentities() throws SQLException {
		UUID userId = UUID.randomUUID();

		try (Connection connection = openConnection()) {
			insertUser(connection, userId, "cascade-" + UUID.randomUUID() + "@example.com");
			insertIdentity(connection, userId, "linkedin", "cascade-" + UUID.randomUUID());
			assertThat(countIdentities(connection, userId)).isEqualTo(1);

			try (PreparedStatement statement = connection.prepareStatement("DELETE FROM users WHERE id = ?")) {
				statement.setObject(1, userId);
				statement.executeUpdate();
			}

			assertThat(countIdentities(connection, userId)).isZero();
		}
	}

	@Test
	void oidcLinkRequestsTableStoresHashedSingleUseExpiringRequests() throws SQLException {
		Map<String, ColumnInfo> columns = columns("oidc_link_requests");

		assertThat(columns.keySet()).containsExactlyInAnyOrder(
				"id", "user_id", "provider", "token_hash", "expires_at", "consumed_at",
				"created_at", "updated_at");
		assertThat(columns.get("id").dataType()).isEqualTo("uuid");
		assertThat(columns.get("id").defaultValue()).contains("gen_random_uuid()");
		assertThat(columns.get("user_id").nullable()).isEqualTo("NO");
		assertThat(columns.get("provider").nullable()).isEqualTo("NO");
		assertThat(columns.get("token_hash").nullable()).isEqualTo("NO");
		assertThat(columns.get("expires_at").nullable()).isEqualTo("NO");
		assertThat(columns.get("consumed_at").nullable()).isEqualTo("YES");
		assertThat(primaryKeyColumns("oidc_link_requests")).containsExactly("id");
		assertThat(indexNames("oidc_link_requests")).contains(
				"idx_oidc_link_requests_user_id", "idx_oidc_link_requests_expires_at",
				"uq_oidc_link_requests_token_hash");
		assertThat(queryStrings("""
				SELECT ccu.table_name
				FROM information_schema.table_constraints tc
				JOIN information_schema.referential_constraints rc
				  ON rc.constraint_name = tc.constraint_name
				JOIN information_schema.constraint_column_usage ccu
				  ON ccu.constraint_name = rc.unique_constraint_name
				WHERE tc.table_schema = 'public'
				  AND ccu.table_schema = 'public'
				  AND tc.table_name = 'oidc_link_requests'
				  AND tc.constraint_type = 'FOREIGN KEY'
				""")).containsExactly("users");
		assertThat(queryStrings("""
				SELECT rc.delete_rule
				FROM information_schema.table_constraints tc
				JOIN information_schema.referential_constraints rc
				  ON rc.constraint_name = tc.constraint_name
				WHERE tc.table_schema = 'public'
				  AND tc.table_name = 'oidc_link_requests'
				  AND tc.constraint_type = 'FOREIGN KEY'
				""")).containsExactly("CASCADE");
	}

	@Test
	void linkRequestsOnlyAcceptKnownProvidersAndFixedLengthHashes() throws SQLException {
		UUID userId = UUID.randomUUID();

		try (Connection connection = openConnection()) {
			insertUser(connection, userId, "link-check-" + UUID.randomUUID() + "@example.com");

			assertThatThrownBy(() -> insertLinkRequest(connection, userId, "other", "e".repeat(64)))
					.isInstanceOf(SQLException.class)
					.hasMessageContaining("oidc_link_requests_provider_check");
			insertLinkRequest(connection, userId, "google", "1".repeat(64));
			insertLinkRequest(connection, userId, "linkedin", "2".repeat(64));
			assertThat(countLinkRequests(connection, userId)).isEqualTo(2);
			assertThatThrownBy(() -> insertLinkRequest(connection, userId, "google", "short"))
					.isInstanceOf(SQLException.class)
					.hasMessageContaining("oidc_link_requests_token_hash_check");
		}
	}

	@Test
	void linkRequestHashIsUnique() throws SQLException {
		UUID userId = UUID.randomUUID();
		String hash = "f".repeat(64);

		try (Connection connection = openConnection()) {
			insertUser(connection, userId, "link-unique-" + UUID.randomUUID() + "@example.com");
			insertLinkRequest(connection, userId, "google", hash);

			assertThatThrownBy(() -> insertLinkRequest(connection, userId, "google", hash))
					.isInstanceOf(SQLException.class)
					.hasMessageContaining("uq_oidc_link_requests_token_hash");
		}
	}

	@Test
	void deletingUserCascadesToLinkRequests() throws SQLException {
		UUID userId = UUID.randomUUID();

		try (Connection connection = openConnection()) {
			insertUser(connection, userId, "link-cascade-" + UUID.randomUUID() + "@example.com");
			insertLinkRequest(connection, userId, "google", "a".repeat(64));
			assertThat(countLinkRequests(connection, userId)).isEqualTo(1);

			try (PreparedStatement statement = connection.prepareStatement("DELETE FROM users WHERE id = ?")) {
				statement.setObject(1, userId);
				statement.executeUpdate();
			}

			assertThat(countLinkRequests(connection, userId)).isZero();
		}
	}

	@Test
	void updatedAtChangesWhenRowIsUpdated() throws SQLException {
		UUID userId = UUID.randomUUID();

		try (Connection connection = openConnection()) {
			insertUser(connection, userId, "before-" + UUID.randomUUID() + "@example.com");
			OffsetDateTime before = updatedAt(connection, userId);

			try (PreparedStatement statement = connection.prepareStatement(
					"UPDATE users SET email = ? WHERE id = ?")) {
				statement.setString(1, "after-" + UUID.randomUUID() + "@example.com");
				statement.setObject(2, userId);
				statement.executeUpdate();
			}

			assertThat(updatedAt(connection, userId)).isAfter(before);
		}
	}

	private record ColumnInfo(String dataType, String nullable, String defaultValue) {
	}

	private static Connection openConnection() throws SQLException {
		return DriverManager.getConnection(jdbcUrl, username, password);
	}

	private static List<String> queryStrings(String sql) throws SQLException {
		try (Connection connection = openConnection();
				Statement statement = connection.createStatement();
				ResultSet resultSet = statement.executeQuery(sql)) {
			List<String> values = new ArrayList<>();
			while (resultSet.next()) {
				values.add(resultSet.getString(1));
			}
			return values;
		}
	}

	private static Map<String, ColumnInfo> columns(String table) throws SQLException {
		Map<String, ColumnInfo> columns = new HashMap<>();
		try (Connection connection = openConnection();
				PreparedStatement statement = connection.prepareStatement("""
						SELECT column_name, data_type, is_nullable, column_default
						FROM information_schema.columns
						WHERE table_schema = 'public' AND table_name = ?
						""")) {
			statement.setString(1, table);
			try (ResultSet resultSet = statement.executeQuery()) {
				while (resultSet.next()) {
					columns.put(resultSet.getString("column_name"), new ColumnInfo(
							resultSet.getString("data_type"),
							resultSet.getString("is_nullable"),
							resultSet.getString("column_default")));
				}
			}
		}
		return columns;
	}

	private static List<String> primaryKeyColumns(String table) throws SQLException {
		return queryStrings("""
				SELECT kcu.column_name
				FROM information_schema.table_constraints tc
				JOIN information_schema.key_column_usage kcu
				  ON kcu.constraint_catalog = tc.constraint_catalog
				 AND kcu.constraint_schema = tc.constraint_schema
				 AND kcu.constraint_name = tc.constraint_name
				WHERE tc.table_schema = 'public'
				  AND tc.table_name = '%s'
				  AND tc.constraint_type = 'PRIMARY KEY'
				ORDER BY kcu.ordinal_position
				""".formatted(table));
	}

	private static List<String> indexNames(String table) throws SQLException {
		return queryStrings("""
				SELECT indexname
				FROM pg_indexes
				WHERE schemaname = 'public' AND tablename = '%s'
				ORDER BY indexname
				""".formatted(table));
	}

	private static void insertUser(Connection connection, UUID id, String email) throws SQLException {
		try (PreparedStatement statement = connection.prepareStatement(
				"INSERT INTO users (id, email) VALUES (?, ?)")) {
			statement.setObject(1, id);
			statement.setString(2, email);
			statement.executeUpdate();
		}
	}

	private static void insertResume(Connection connection, UUID userId, String objectKey) throws SQLException {
		try (PreparedStatement statement = connection.prepareStatement("""
				INSERT INTO resumes (user_id, original_filename, object_key, file_extension, mime_type,
					file_size, upload_status, storage_provider, malware_scan_status)
				VALUES (?, 'resume.pdf', ?, 'pdf', 'application/pdf', 100, 'AVAILABLE', 'local', 'NOT_CONFIGURED')
				""")) {
			statement.setObject(1, userId);
			statement.setString(2, objectKey);
			statement.executeUpdate();
		}
	}

	private static void insertIdentity(Connection connection, UUID userId, String provider, String subject)
			throws SQLException {
		try (PreparedStatement statement = connection.prepareStatement("""
				INSERT INTO external_identities (user_id, provider, subject)
				VALUES (?, ?, ?)
				""")) {
			statement.setObject(1, userId);
			statement.setString(2, provider);
			statement.setString(3, subject);
			statement.executeUpdate();
		}
	}

	private static void insertAuthToken(Connection connection, UUID userId, String type, String tokenHash)
			throws SQLException {
		try (PreparedStatement statement = connection.prepareStatement("""
				INSERT INTO auth_tokens (user_id, type, token_hash, expires_at)
				VALUES (?, ?, ?, now() + interval '1 hour')
				""")) {
			statement.setObject(1, userId);
			statement.setString(2, type);
			statement.setString(3, tokenHash);
			statement.executeUpdate();
		}
	}

	private static int countAuthTokens(Connection connection, UUID userId) throws SQLException {
		try (PreparedStatement statement = connection.prepareStatement(
				"SELECT count(*) FROM auth_tokens WHERE user_id = ?")) {
			statement.setObject(1, userId);
			try (ResultSet resultSet = statement.executeQuery()) {
				resultSet.next();
				return resultSet.getInt(1);
			}
		}
	}

	private static OffsetDateTime authTokenUpdatedAt(Connection connection, String tokenHash) throws SQLException {
		try (PreparedStatement statement = connection.prepareStatement(
				"SELECT updated_at FROM auth_tokens WHERE token_hash = ?")) {
			statement.setString(1, tokenHash);
			try (ResultSet resultSet = statement.executeQuery()) {
				if (resultSet.next()) {
					return resultSet.getObject(1, OffsetDateTime.class);
				}
				throw new SQLException("Auth token not found");
			}
		}
	}

	private static int countIdentities(Connection connection, UUID userId) throws SQLException {
		try (PreparedStatement statement = connection.prepareStatement(
				"SELECT count(*) FROM external_identities WHERE user_id = ?")) {
			statement.setObject(1, userId);
			try (ResultSet resultSet = statement.executeQuery()) {
				resultSet.next();
				return resultSet.getInt(1);
			}
		}
	}

	private static void insertLinkRequest(Connection connection, UUID userId, String provider, String tokenHash)
			throws SQLException {
		try (PreparedStatement statement = connection.prepareStatement("""
				INSERT INTO oidc_link_requests (user_id, provider, token_hash, expires_at)
				VALUES (?, ?, ?, now() + interval '10 minutes')
				""")) {
			statement.setObject(1, userId);
			statement.setString(2, provider);
			statement.setString(3, tokenHash);
			statement.executeUpdate();
		}
	}

	private static int countLinkRequests(Connection connection, UUID userId) throws SQLException {
		try (PreparedStatement statement = connection.prepareStatement(
				"SELECT count(*) FROM oidc_link_requests WHERE user_id = ?")) {
			statement.setObject(1, userId);
			try (ResultSet resultSet = statement.executeQuery()) {
				resultSet.next();
				return resultSet.getInt(1);
			}
		}
	}

	private static OffsetDateTime updatedAt(Connection connection, UUID userId) throws SQLException {
		try (PreparedStatement statement = connection.prepareStatement(
				"SELECT updated_at FROM users WHERE id = ?")) {
			statement.setObject(1, userId);
			try (ResultSet resultSet = statement.executeQuery()) {
				if (resultSet.next()) {
					return resultSet.getObject(1, OffsetDateTime.class);
				}
				throw new SQLException("User not found: " + userId);
			}
		}
	}

}
