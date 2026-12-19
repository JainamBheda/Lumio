package com.lumio.auth.api;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.lumio.auth.domain.EmailAddress;
import com.lumio.auth.infrastructure.UserAccountRepository;
import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;
import com.lumio.common.events.AccountDeleting;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Export and deletion of everything held about one account. This reads other
 * modules' tables directly so that both stay complete in one place: a new table
 * holding candidate data must be added here.
 */
@Service
public class AccountDataService {

	/** Section name to a query with one parameter, the account id. */
	private static final Map<String, String> SECTIONS = new LinkedHashMap<>();

	static {
		SECTIONS.put("account", "SELECT id, email, email_verified_at, created_at FROM users WHERE id=?");
		SECTIONS.put("externalIdentities", "SELECT provider, created_at FROM external_identities WHERE user_id=?");
		SECTIONS.put("profile", "SELECT * FROM candidate_profiles WHERE user_id=?");
		SECTIONS.put("applicationAnswers", "SELECT phone, linkedin_url, github_url, portfolio_url, notice_period, expected_pay, "
				+ "current_pay, work_countries, willing_to_relocate, created_at, updated_at FROM application_answers WHERE user_id=?");
		SECTIONS.put("savedAnswers", "SELECT question, answer, created_at, updated_at FROM saved_answers WHERE user_id=?");
		// When the browser extension was connected; its key is kept only as a hash and never exported.
		SECTIONS.put("browserExtension", "SELECT created_at, last_used_at FROM extension_keys WHERE user_id=?");
		SECTIONS.put("resume", "SELECT original_filename, mime_type, file_size, extraction_status, extracted_text, created_at, updated_at FROM resumes WHERE user_id=?");
		SECTIONS.put("resumeReviews", "SELECT extraction_status, review_status, extracted_data, review_data, confirmed_data, confirmed_at FROM resume_extractions WHERE owner_id=?");
		SECTIONS.put("savedJobs", "SELECT s.job_id, j.title, j.source_url, s.created_at FROM saved_jobs s JOIN jobs j ON j.id=s.job_id WHERE s.user_id=?");
		SECTIONS.put("importedJobs", "SELECT title, location, description, source_url, first_seen_at FROM jobs WHERE owner_user_id=?");
		SECTIONS.put("applications", "SELECT a.id, j.title, j.source_url, a.stage, a.applied_at, a.notes, a.created_at FROM applications a JOIN jobs j ON j.id=a.job_id WHERE a.user_id=?");
		SECTIONS.put("applicationHistory", "SELECT e.application_id, e.from_stage, e.to_stage, e.note, e.created_at FROM application_events e JOIN applications a ON a.id=e.application_id WHERE a.user_id=?");
		SECTIONS.put("reminders", "SELECT application_id, due_at, timezone, status, note, created_at FROM application_reminders WHERE user_id=?");
		SECTIONS.put("reminderPreferences", "SELECT in_app_enabled, updated_at FROM reminder_preferences WHERE user_id=?");
		SECTIONS.put("drafts", "SELECT id, draft_type, style, status, subject, content, generator, ai_model, ai_consent_at, "
				+ "recipient_email, recipient_name, recipient_role, recipient_source, recipient_source_url, rewrite_count, "
				+ "ready_at, sent_at, sent_via, bounced_at, attach_cv, cv_filename, follow_up_to, follow_up_number, replied_at, "
				+ "created_at, updated_at FROM outreach_drafts WHERE user_id=?");
		// The connected Gmail account; its sealed tokens are never exported.
		SECTIONS.put("gmailConnection", "SELECT gmail_address, scopes, status, connected_at, updated_at FROM gmail_connections WHERE user_id=?");
		SECTIONS.put("emailSends", "SELECT draft_id, status, queued_at, attempted_at, finished_at, gmail_message_id, "
				+ "gmail_thread_id, message_id_header, error_code FROM email_sends WHERE user_id=?");
		SECTIONS.put("sendQueue", "SELECT paused_at, pause_code, next_at, updated_at FROM email_send_queues WHERE user_id=?");
		SECTIONS.put("aiUsage", "SELECT provider, model, feature, status, input_tokens, output_tokens, created_at FROM ai_usage WHERE user_id=?");
		SECTIONS.put("feedback", "SELECT category, rating, comment, created_at FROM candidate_feedback WHERE user_id=?");
		SECTIONS.put("jobReports", "SELECT job_id, reason, note, created_at FROM job_reports WHERE user_id=?");
		SECTIONS.put("contactReports", "SELECT reason, note, created_at FROM contact_reports WHERE user_id=?");
		SECTIONS.put("dismissedSuggestions", "SELECT item_key, created_at FROM readiness_dismissals WHERE user_id=?");
		SECTIONS.put("usageEvents", "SELECT name, created_at FROM product_events WHERE user_id=?");
		SECTIONS.put("credits", "SELECT plan, balance, created_at, updated_at FROM credit_accounts WHERE user_id=?");
		SECTIONS.put("creditHistory", "SELECT delta, kind, reason, draft_id, created_at FROM credit_transactions WHERE user_id=?");
		SECTIONS.put("creditHolds", "SELECT draft_id, reason, status, expires_at, created_at, settled_at, release_reason FROM credit_reservations WHERE user_id=?");
		SECTIONS.put("hiddenJobs", "SELECT h.job_id, j.title, j.source_url, h.created_at FROM hidden_jobs h JOIN jobs j ON j.id=h.job_id WHERE h.user_id=?");
		SECTIONS.put("jobMatches", "SELECT m.job_id, j.title, m.score, m.label, m.eligibility, m.summary, m.score_version, m.computed_at FROM job_matches m JOIN jobs j ON j.id=m.job_id WHERE m.user_id=?");
		SECTIONS.put("matchState", "SELECT score_version, computed_at, refreshed_at, viewed_at FROM job_match_state WHERE user_id=?");
		SECTIONS.put("jobAlerts", "SELECT frequency, next_at, searched_at, sent_at, created_at, updated_at FROM job_alerts WHERE user_id=?");
		SECTIONS.put("jobAlertsSent", "SELECT i.job_id, j.title, i.sent_at FROM job_alert_items i JOIN jobs j ON j.id=i.job_id WHERE i.user_id=?");
		// Addresses found in listings this account added privately (deleted with the account or the listing).
		SECTIONS.put("contactsFromYourListings", "SELECT c.job_id, j.title, c.email, c.name, c.role, c.contact_type, c.source_url, c.checked_at FROM company_contacts c JOIN jobs j ON j.id=c.job_id WHERE c.owner_user_id=?");
	}

	private final JdbcTemplate jdbc;
	private final ObjectMapper mapper;
	private final UserAccountRepository users;
	private final PasswordEncoder passwords;
	private final AuthSessionService sessions;
	private final ApplicationEventPublisher events;

	public AccountDataService(JdbcTemplate jdbc, ObjectMapper mapper, UserAccountRepository users,
			PasswordEncoder passwords, AuthSessionService sessions, ApplicationEventPublisher events) {
		this.jdbc = jdbc;
		this.mapper = mapper;
		this.users = users;
		this.passwords = passwords;
		this.sessions = sessions;
		this.events = events;
	}

	@Transactional(readOnly = true)
	public Map<String, JsonNode> export(String email) {
		UUID id = account(email).id();
		Map<String, JsonNode> result = new LinkedHashMap<>();
		SECTIONS.forEach((name, query) -> {
			String json = jdbc.queryForObject(
					"SELECT coalesce(jsonb_agg(to_jsonb(t)), '[]'::jsonb)::text FROM (" + query + ") t", String.class, id);
			result.put(name, mapper.readTree(json));
		});
		return result;
	}

	/**
	 * Deletes the account and its data. A password account confirms with the
	 * password; a Google-only account confirms by typing its email address.
	 */
	@Transactional
	public void delete(String email, String confirmation) {
		var user = account(email);
		boolean confirmed = confirmation != null && (user.passwordHash() == null
				? EmailAddress.normalize(confirmation).equals(user.email())
				: passwords.matches(confirmation, user.passwordHash()));
		if (!confirmed) {
			throw new ApiException(400, ErrorCodes.PASSWORD_MISMATCH, "Not confirmed",
					"That confirmation does not match this account.");
		}
		UUID id = user.id();
		// Modules undo what lives outside the database (the Gmail grant at Google) once this commits.
		events.publishEvent(new AccountDeleting(id));
		// Files are removed by the existing storage cleanup queue.
		jdbc.update("INSERT INTO resume_storage_cleanup(storage_provider, object_key) SELECT storage_provider, object_key "
				+ "FROM resume_upload_intents WHERE user_id=? ON CONFLICT (object_key) DO NOTHING", id);
		jdbc.update("DELETE FROM resume_upload_intents WHERE user_id=?", id);
		// Rows that point at this account's private listings must go before the listings.
		jdbc.update("DELETE FROM applications WHERE user_id=?", id);
		jdbc.update("DELETE FROM outreach_drafts WHERE user_id=?", id);
		jdbc.update("DELETE FROM jobs WHERE owner_user_id=?", id);
		jdbc.update("DELETE FROM job_sources WHERE owner_user_id=?", id);
		jdbc.update("UPDATE job_reports SET note=NULL WHERE user_id=?", id);
		jdbc.update("UPDATE contact_reports SET note=NULL WHERE user_id=?", id);
		jdbc.update("UPDATE job_source_audit SET actor='deleted account' WHERE actor=?", user.email());
		// Waiting background work for this account (match refreshes, the send queue and job alerts are keyed by account id).
		// Matches, match state, hidden listings, saved application answers, job alerts, the Gmail connection, sends and the
		// send queue go with the account row.
		jdbc.update("DELETE FROM background_tasks WHERE dedupe_key=? AND status<>'RUNNING'", id.toString());
		jdbc.update("DELETE FROM users WHERE id=?", id);
		sessions.revokeAll(user.email());
	}

	private com.lumio.auth.infrastructure.UserAccountEntity account(String email) {
		return users.findByEmail(email == null ? "" : email)
				.orElseThrow(() -> new ApiException(401, ErrorCodes.UNAUTHORIZED, "Unauthorized", "Authentication is required."));
	}
}
