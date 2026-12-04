package com.lumio.resume.api;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.lumio.auth.api.AccountIdentityService;
import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;
import com.lumio.jobs.api.JobCatalogService;
import com.lumio.profile.api.CandidateProfileService;
import com.lumio.resume.domain.ReadinessRubric;
import com.lumio.resume.infrastructure.ResumeEntity;
import com.lumio.resume.infrastructure.ResumeRepository;

import tools.jackson.databind.JsonNode;

/** Versioned readiness estimate for the signed-in candidate's confirmed resume facts. */
@Service
public class ResumeReadinessService {

	private static final String DISCLAIMER = "An internal checklist about completeness and clarity. It is not a universal "
			+ "ATS score and does not predict selection, interviews or whether a recruiter will read your resume.";
	private static final int MAX_DISMISSALS = 500;

	private final CandidateProfileService profiles;
	private final AccountIdentityService identity;
	private final ResumeRepository resumes;
	private final JobCatalogService jobs;
	private final JdbcTemplate jdbc;
	private final ReadinessRubric rubric = new ReadinessRubric();

	public ResumeReadinessService(CandidateProfileService profiles, AccountIdentityService identity,
			ResumeRepository resumes, JobCatalogService jobs, JdbcTemplate jdbc) {
		this.profiles = profiles;
		this.identity = identity;
		this.resumes = resumes;
		this.jobs = jobs;
		this.jdbc = jdbc;
	}

	/** {@code report} is null until the candidate has confirmed their resume details. */
	public record ReadinessResponse(boolean confirmed, ReadinessRubric.Report report, int dismissed, String disclaimer) { }

	@Transactional(readOnly = true)
	public ReadinessResponse get(String email, UUID jobId) {
		UUID owner = identity.requireUserId(email);
		JsonNode data = profiles.getVerifiedResumeFacts(email).path("data");
		List<String> jobSkills = jobId == null ? null : jobs.skills(jobId, owner);
		if (data.isMissingNode() || data.isEmpty()) return new ReadinessResponse(false, null, 0, DISCLAIMER);

		boolean readable = resumes.findByOwnerId(owner).map(ResumeEntity::extractionStatus)
				.map("COMPLETED"::equals).orElse(false);
		var report = rubric.assess(new ReadinessRubric.Input(facts(data, readable), jobSkills));
		Set<String> hidden = new HashSet<>(jdbc.queryForList(
				"SELECT item_key FROM readiness_dismissals WHERE user_id=?", String.class, owner));
		int[] dismissed = {0};
		// Dismissing hides a recommendation. It never raises the score.
		var dimensions = report.dimensions().stream().map(d -> new ReadinessRubric.Dimension(d.key(), d.name(),
				d.weight(), d.percent(), d.positives(), d.deductions().stream().filter(item -> {
					boolean keep = !hidden.contains(item.key());
					if (!keep) dismissed[0]++;
					return keep;
				}).toList())).toList();
		return new ReadinessResponse(true, new ReadinessRubric.Report(report.version(), report.total(), dimensions),
				dismissed[0], DISCLAIMER);
	}

	@Transactional
	public void dismiss(String email, String key) {
		UUID owner = identity.requireUserId(email);
		if (key == null || !key.matches("[a-z]{1,20}:[a-f0-9]{24}")) {
			throw new ApiException(400, ErrorCodes.VALIDATION_FAILED, "Invalid recommendation", "Choose a listed recommendation.");
		}
		Integer count = jdbc.queryForObject("SELECT count(*) FROM readiness_dismissals WHERE user_id=?", Integer.class, owner);
		if (count != null && count >= MAX_DISMISSALS) {
			throw new ApiException(429, ErrorCodes.RATE_LIMITED, "Too many dismissals", "Restore dismissed recommendations first.");
		}
		jdbc.update("INSERT INTO readiness_dismissals(user_id,item_key) VALUES (?,?) ON CONFLICT DO NOTHING", owner, key);
	}

	@Transactional
	public void restoreAll(String email) {
		jdbc.update("DELETE FROM readiness_dismissals WHERE user_id=?", identity.requireUserId(email));
	}

	static ReadinessRubric.Facts facts(JsonNode data, boolean readable) {
		JsonNode person = data.path("identity");
		List<String> dates = new ArrayList<>();
		List<ReadinessRubric.Study> education = new ArrayList<>();
		data.path("education").forEach(e -> {
			education.add(new ReadinessRubric.Study(text(e, "degree"), text(e, "institution"), text(e, "startDate"), text(e, "endDate")));
			addDates(dates, e);
		});
		List<ReadinessRubric.Entry> experience = new ArrayList<>();
		data.path("experience").forEach(e -> {
			experience.add(new ReadinessRubric.Entry(text(e, "designation"),
					strings(e.path("responsibilities"), e.path("accomplishments")), strings(e.path("technologies"))));
			addDates(dates, e);
		});
		List<ReadinessRubric.Entry> projects = new ArrayList<>();
		data.path("projects").forEach(p -> projects.add(new ReadinessRubric.Entry(
				(text(p, "name") + " " + text(p, "description")).strip(), strings(p.path("contributions")),
				strings(p.path("technologies")))));
		return new ReadinessRubric.Facts(!text(person, "fullName").isEmpty(), !text(person, "email").isEmpty(), readable,
				education, experience, projects, strings(data.path("skills")), dates);
	}

	private static void addDates(List<String> dates, JsonNode entry) {
		for (String field : List.of("startDate", "endDate")) {
			if (!text(entry, field).isEmpty()) dates.add(text(entry, field));
		}
	}

	private static String text(JsonNode node, String field) {
		JsonNode value = node.path(field);
		return value.isTextual() ? value.asString().strip() : "";
	}

	/** Distinct non-blank strings; a repeated accomplishment is not counted twice. */
	private static List<String> strings(JsonNode... arrays) {
		var values = new java.util.LinkedHashSet<String>();
		for (JsonNode array : arrays) {
			array.forEach(item -> {
				if (item.isTextual() && !item.asString().isBlank()) values.add(item.asString().strip());
			});
		}
		return List.copyOf(values);
	}
}
