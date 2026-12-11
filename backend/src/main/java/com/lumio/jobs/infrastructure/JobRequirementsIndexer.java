package com.lumio.jobs.infrastructure;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Array;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.lumio.common.matching.TitleAliases;
import com.lumio.jobs.analysis.JobDescriptionAnalysisService;
import com.lumio.jobs.analysis.JobDescriptionAnalysisService.Analysis;
import com.lumio.jobs.domain.JobLevel;

import tools.jackson.databind.ObjectMapper;

/**
 * Analyses a listing once and stores the result on its row: the full analysis for matching, plus columns that
 * search filters on. A listing whose analysed fields have not changed since the last run is left alone, so
 * {@code analyzed_at} moves only when matches could come out differently.
 */
@Component
public class JobRequirementsIndexer {

	private static final int BACKFILL_BATCH = 200;

	private final JobDescriptionAnalysisService analysis;
	private final JdbcTemplate jdbc;
	private final ObjectMapper mapper;
	private final TransactionTemplate transaction;

	public JobRequirementsIndexer(JobDescriptionAnalysisService analysis, JdbcTemplate jdbc, ObjectMapper mapper,
			PlatformTransactionManager transactions) {
		this.analysis = analysis;
		this.jdbc = jdbc;
		this.mapper = mapper;
		this.transaction = new TransactionTemplate(transactions);
	}

	/** The job row must already be flushed. Returns false when nothing analysed had changed. */
	public boolean index(UUID jobId, String title, String location, String workMode, String employmentType,
			String description) {
		return index(jobId, title, location, workMode, employmentType, description, false);
	}

	private boolean index(UUID jobId, String title, String location, String workMode, String employmentType,
			String description, boolean force) {
		String hash = inputHash(title, location, workMode, employmentType, description);
		if (!force) {
			Boolean unchanged = jdbc.query("SELECT analysis_hash=? AND requirements_version=? AND analysis IS NOT NULL "
					+ "FROM jobs WHERE id=?", rs -> rs.next() && rs.getBoolean(1), hash, JobDescriptionAnalysisService.VERSION, jobId);
			if (Boolean.TRUE.equals(unchanged)) return false;
		}
		Analysis result = analysis.analyze(title, location, employmentType, description);
		var experience = result.experience();
		Integer minimum = experience == null || !experience.mandatory() ? null : experience.minimumYears();
		Integer maximum = experience == null ? null : experience.maximumYears();
		JobLevel level = JobLevel.of(result.seniority() == null ? null : result.seniority().value(), employmentType,
				experience == null ? null : experience.minimumYears());
		TitleAliases.Family family = TitleAliases.family(title);
		String json = mapper.writeValueAsString(result);
		var graduation = result.graduation();
		jdbc.update(connection -> {
			var statement = connection.prepareStatement("UPDATE jobs SET min_experience_years=?, graduation_years=?, "
					+ "graduation_from=?, requirements_version=?, analysis=?::jsonb, analysis_hash=?, max_experience_years=?, "
					+ "seniority=?, role_family=?, analyzed_at=CASE WHEN analysis_hash IS DISTINCT FROM ? OR analysis IS NULL "
					+ "THEN clock_timestamp() ELSE analyzed_at END WHERE id=?");
			statement.setObject(1, minimum);
			Array years = graduation == null ? null
					: connection.createArrayOf("integer", graduation.years().toArray());
			statement.setArray(2, years);
			statement.setObject(3, graduation == null ? null : graduation.fromYear());
			statement.setString(4, JobDescriptionAnalysisService.VERSION);
			statement.setString(5, json);
			statement.setString(6, hash);
			statement.setObject(7, maximum);
			statement.setString(8, level == null ? null : level.name());
			statement.setString(9, family == null ? null : family.name());
			statement.setString(10, hash);
			statement.setObject(11, jobId);
			return statement;
		});
		jdbc.update("DELETE FROM job_skills WHERE job_id=?", jobId);
		insertSkills(jobId, result.requiredSkills(), "REQUIRED");
		insertSkills(jobId, result.preferredSkills(), "PREFERRED");
		insertSkills(jobId, result.mentionedSkills(), "MENTIONED");
		return true;
	}

	/** The stored analysis of a listing, or null if it has not been analysed. */
	public Analysis read(String json) {
		return json == null ? null : mapper.readValue(json, Analysis.class);
	}

	private void insertSkills(UUID jobId, List<JobDescriptionAnalysisService.Fact> facts, String importance) {
		for (var fact : facts) {
			String evidence = fact.evidence().length() <= 300 ? fact.evidence() : fact.evidence().substring(0, 300);
			jdbc.update("INSERT INTO job_skills(job_id,skill,importance,evidence) VALUES (?,?,?,?) ON CONFLICT DO NOTHING",
					jobId, fact.value(), importance, evidence);
		}
	}

	/** Reads listings stored before this analyser version or without a stored analysis, including users' own imports. */
	@EventListener(ApplicationReadyEvent.class)
	public void backfill() {
		while (Boolean.TRUE.equals(transaction.execute(status -> backfillBatch()))) {
			// Continue until nothing is out of date.
		}
	}

	private boolean backfillBatch() {
		record Row(UUID id, String title, String location, String workMode, String type, String description) { }
		List<Row> rows = jdbc.query("SELECT id,title,location,work_mode,employment_type,description FROM jobs "
						+ "WHERE requirements_version IS DISTINCT FROM ? OR analysis IS NULL LIMIT ?",
				(rs, n) -> new Row(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4),
						rs.getString(5), rs.getString(6)),
				JobDescriptionAnalysisService.VERSION, BACKFILL_BATCH);
		rows.forEach(row -> index(row.id(), row.title(), row.location(), row.workMode(), row.type(), row.description(), true));
		return rows.size() == BACKFILL_BATCH;
	}

	/** Everything that changes the analysis or a match: the analyser version and the fields it reads. */
	static String inputHash(String title, String location, String workMode, String employmentType, String description) {
		try {
			var digest = MessageDigest.getInstance("SHA-256");
			for (String part : new String[] {JobDescriptionAnalysisService.VERSION, title, location, workMode,
					employmentType, description}) {
				digest.update((part == null ? "\u0001" : part).getBytes(StandardCharsets.UTF_8));
				digest.update((byte) 0);
			}
			return HexFormat.of().formatHex(digest.digest());
		}
		catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("SHA-256 is required by the Java runtime", exception);
		}
	}
}
