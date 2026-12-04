package com.lumio.jobs.api;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.lumio.auth.api.AccountIdentityService;
import com.lumio.common.analytics.ProductEvents;
import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;

/** Candidate reports of expired, duplicate, fraudulent or inaccurate listings. */
@Service
public class JobReportService {

	private static final int REPORTS_PER_DAY = 20;

	private final JdbcTemplate jdbc;
	private final AccountIdentityService identity;
	private final JobVisibilityService visibility;
	private final ProductEvents events;

	public JobReportService(JdbcTemplate jdbc, AccountIdentityService identity, JobVisibilityService visibility,
			ProductEvents events) {
		this.jdbc = jdbc;
		this.identity = identity;
		this.visibility = visibility;
		this.events = events;
	}

	public record Report(UUID id, UUID jobId, String title, String sourceUrl, String reason, String note, Instant createdAt) { }

	@Transactional
	public void report(String email, UUID jobId, String reason, String note) {
		UUID owner = identity.requireUserId(email);
		if (!List.of("EXPIRED", "DUPLICATE", "FRAUD", "INACCURATE").contains(reason) || (note != null && note.length() > 500)) {
			throw new ApiException(400, ErrorCodes.VALIDATION_FAILED, "Invalid report", "Choose a reason for the report.");
		}
		if (!visibility.visibleTo(jobId, owner)) {
			throw new ApiException(404, ErrorCodes.NOT_FOUND, "Job not found", "The requested job is unavailable.");
		}
		Integer recent = jdbc.queryForObject("SELECT count(*) FROM job_reports WHERE user_id=? AND created_at>?",
				Integer.class, owner, Timestamp.from(Instant.now().minus(Duration.ofDays(1))));
		if (recent != null && recent >= REPORTS_PER_DAY) {
			throw new ApiException(429, ErrorCodes.RATE_LIMITED, "Too many reports", "Try again tomorrow.");
		}
		jdbc.update("INSERT INTO job_reports(job_id,user_id,reason,note) VALUES (?,?,?,?) ON CONFLICT DO NOTHING",
				jobId, owner, reason, note == null || note.isBlank() ? null : note.strip());
		events.record(owner, ProductEvents.Name.JOB_REPORTED);
	}

	/** Public listings only; a private import is its owner's business. */
	@Transactional(readOnly = true)
	public List<Report> open() {
		return jdbc.query("""
				SELECT r.id, r.job_id, j.title, j.source_url, r.reason, r.note, r.created_at
				FROM job_reports r JOIN jobs j ON j.id = r.job_id
				WHERE r.status = 'OPEN' AND j.owner_user_id IS NULL ORDER BY r.created_at LIMIT 100
				""", (rs, n) -> new Report(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3),
				rs.getString(4), rs.getString(5), rs.getString(6), rs.getTimestamp(7).toInstant()));
	}

	/** Removing hides the listing by closing it; a later sync reopens it only if the board still lists it. */
	@Transactional
	public void resolve(UUID reportId, boolean remove) {
		List<UUID> job = jdbc.query("SELECT job_id FROM job_reports WHERE id=? AND status='OPEN'",
				(rs, n) -> rs.getObject(1, UUID.class), reportId);
		if (job.isEmpty()) throw new ApiException(404, ErrorCodes.NOT_FOUND, "Report not found", "The report is unavailable.");
		jdbc.update("UPDATE job_reports SET status=? WHERE id=?", remove ? "REMOVED" : "DISMISSED", reportId);
		if (remove) jdbc.update("UPDATE jobs SET status='CLOSED' WHERE id=? AND owner_user_id IS NULL", job.get(0));
	}
}
