package com.lumio.jobs.api;

import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.lumio.auth.api.AccountIdentityService;
import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;
import com.lumio.jobs.domain.AtsJobLink;

/**
 * Finds the listing behind an application page the candidate has open on Greenhouse, Lever or Ashby. The address is only
 * compared with stored listings; the page is never fetched.
 */
@Service
public class JobLinkService {

	public record Linked(UUID jobId, String title, String company) { }

	private record Own(Linked job, String url) { }

	private final AccountIdentityService identity;
	private final CandidateJobsService jobs;
	private final JdbcTemplate jdbc;

	public JobLinkService(AccountIdentityService identity, CandidateJobsService jobs, JdbcTemplate jdbc) {
		this.identity = identity;
		this.jobs = jobs;
		this.jdbc = jdbc;
	}

	/** The public listing from that board, or the candidate's own private copy; empty when Lumio has neither. */
	@Transactional(readOnly = true)
	public Optional<Linked> find(UUID owner, String pageUrl) {
		return AtsJobLink.parse(pageUrl).flatMap(link -> find(owner, link));
	}

	/** The listing for that page; one Lumio doesn't know is added as the candidate's own private link. */
	@Transactional
	public Linked findOrAdd(String email, String pageUrl, String title, String company) {
		UUID owner = identity.requireUserId(email);
		AtsJobLink link = AtsJobLink.parse(pageUrl).orElseThrow(() -> new ApiException(400, ErrorCodes.VALIDATION_FAILED,
				"Unknown page", "That isn't a job page on Greenhouse, Lever or Ashby."));
		return find(owner, link).orElseGet(() -> {
			var added = jobs.importJob(email, new CandidateJobsService.JobImportRequest(link.page(), title, company, null,
					"UNKNOWN", "UNKNOWN", null));
			return new Linked(added.id(), added.title(), added.company());
		});
	}

	private Optional<Linked> find(UUID owner, AtsJobLink link) {
		Optional<Linked> listed = jdbc.query("""
				SELECT j.id, j.title, c.name FROM job_source_references r JOIN job_sources s ON s.id = r.source_id
				JOIN jobs j ON j.id = r.job_id JOIN companies c ON c.id = j.company_id
				WHERE s.provider = ? AND lower(s.board_id) = lower(?) AND r.external_id = ?
				  AND j.owner_user_id IS NULL AND j.deduplication_status = 'CONFIRMED' LIMIT 1
				""", (rs, n) -> new Linked(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3)),
				link.provider().name(), link.boardId(), link.externalId()).stream().findFirst();
		if (listed.isPresent()) return listed;
		// Links the candidate added carry whatever address they pasted, so each is read the same way and compared.
		return jdbc.query("SELECT j.id, j.title, c.name, j.apply_url FROM jobs j JOIN companies c ON c.id = j.company_id "
				+ "WHERE j.owner_user_id = ? ORDER BY j.first_seen_at DESC",
				(rs, n) -> new Own(new Linked(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3)), rs.getString(4)), owner)
				.stream().filter(own -> AtsJobLink.parse(own.url()).filter(link::sameJob).isPresent()).map(Own::job).findFirst();
	}
}
