package com.lumio.jobs.infrastructure;

import java.sql.Array;
import java.util.List;
import java.util.UUID;

import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.lumio.jobs.analysis.JobDescriptionAnalysisService;

/** Stores the requirements read from a listing so they can be filtered in the database. */
@Component
public class JobRequirementsIndexer {

	private static final int BACKFILL_BATCH = 200;

	private final JobDescriptionAnalysisService analysis;
	private final JdbcTemplate jdbc;
	private final TransactionTemplate transaction;

	public JobRequirementsIndexer(JobDescriptionAnalysisService analysis, JdbcTemplate jdbc,
			PlatformTransactionManager transactions) {
		this.analysis = analysis;
		this.jdbc = jdbc;
		this.transaction = new TransactionTemplate(transactions);
	}

	/** The job row must already be flushed. */
	public void index(UUID jobId, String title, String location, String employmentType, String description) {
		var result = analysis.analyze(title, location, employmentType, description);
		Integer experience = result.experience() == null || !result.experience().mandatory()
				? null : result.experience().minimumYears();
		var graduation = result.graduation();
		jdbc.update(connection -> {
			var statement = connection.prepareStatement("UPDATE jobs SET min_experience_years=?, graduation_years=?, "
					+ "graduation_from=?, requirements_version=? WHERE id=?");
			statement.setObject(1, experience);
			Array years = graduation == null ? null
					: connection.createArrayOf("integer", graduation.years().toArray());
			statement.setArray(2, years);
			statement.setObject(3, graduation == null ? null : graduation.fromYear());
			statement.setString(4, JobDescriptionAnalysisService.VERSION);
			statement.setObject(5, jobId);
			return statement;
		});
		jdbc.update("DELETE FROM job_skills WHERE job_id=?", jobId);
		insertSkills(jobId, result.requiredSkills(), "REQUIRED");
		insertSkills(jobId, result.preferredSkills(), "PREFERRED");
		insertSkills(jobId, result.mentionedSkills(), "MENTIONED");
	}

	private void insertSkills(UUID jobId, List<JobDescriptionAnalysisService.Fact> facts, String importance) {
		for (var fact : facts) {
			String evidence = fact.evidence().length() <= 300 ? fact.evidence() : fact.evidence().substring(0, 300);
			jdbc.update("INSERT INTO job_skills(job_id,skill,importance,evidence) VALUES (?,?,?,?) ON CONFLICT DO NOTHING",
					jobId, fact.value(), importance, evidence);
		}
	}

	/** Reads listings stored before this analyser version, including users' own imports. */
	@EventListener(ApplicationReadyEvent.class)
	public void backfill() {
		while (Boolean.TRUE.equals(transaction.execute(status -> backfillBatch()))) {
			// Continue until nothing is out of date.
		}
	}

	private boolean backfillBatch() {
		record Row(UUID id, String title, String location, String type, String description) { }
		List<Row> rows = jdbc.query("SELECT id,title,location,employment_type,description FROM jobs "
						+ "WHERE requirements_version IS DISTINCT FROM ? LIMIT ?",
				(rs, n) -> new Row(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5)),
				JobDescriptionAnalysisService.VERSION, BACKFILL_BATCH);
		rows.forEach(row -> index(row.id(), row.title(), row.location(), row.type(), row.description()));
		return rows.size() == BACKFILL_BATCH;
	}
}
