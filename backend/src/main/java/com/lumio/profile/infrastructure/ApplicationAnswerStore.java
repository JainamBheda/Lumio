package com.lumio.profile.infrastructure;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** The candidate's saved application answers. */
@Repository
public class ApplicationAnswerStore {

	public record Details(String phone, String linkedinUrl, String githubUrl, String portfolioUrl, String noticePeriod,
			String expectedPay, String currentPay, List<String> workCountries, Boolean willingToRelocate) { }

	public record Saved(UUID id, String question, String questionKey, String answer, Instant updatedAt) { }

	private final JdbcTemplate jdbc;

	public ApplicationAnswerStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	public Optional<Details> details(UUID user) {
		return jdbc.query("SELECT phone, linkedin_url, github_url, portfolio_url, notice_period, expected_pay, current_pay, "
				+ "work_countries, willing_to_relocate FROM application_answers WHERE user_id=?",
				(rs, n) -> new Details(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5),
						rs.getString(6), rs.getString(7), Arrays.asList((String[]) rs.getArray(8).getArray()),
						(Boolean) rs.getObject(9)), user).stream().findFirst();
	}

	public void save(UUID user, Details details) {
		jdbc.update("""
				INSERT INTO application_answers(user_id, phone, linkedin_url, github_url, portfolio_url, notice_period,
				    expected_pay, current_pay, work_countries, willing_to_relocate)
				VALUES (?,?,?,?,?,?,?,?,?,?)
				ON CONFLICT (user_id) DO UPDATE SET phone=excluded.phone, linkedin_url=excluded.linkedin_url,
				    github_url=excluded.github_url, portfolio_url=excluded.portfolio_url, notice_period=excluded.notice_period,
				    expected_pay=excluded.expected_pay, current_pay=excluded.current_pay,
				    work_countries=excluded.work_countries, willing_to_relocate=excluded.willing_to_relocate, updated_at=now()
				""", user, details.phone(), details.linkedinUrl(), details.githubUrl(), details.portfolioUrl(),
				details.noticePeriod(), details.expectedPay(), details.currentPay(),
				details.workCountries().toArray(String[]::new), details.willingToRelocate());
	}

	public List<Saved> saved(UUID user) {
		return jdbc.query("SELECT id, question, question_key, answer, updated_at FROM saved_answers WHERE user_id=? "
				+ "ORDER BY updated_at DESC, id", (rs, n) -> row(rs), user);
	}

	/** Serialises saves for one account, so the limit holds when two arrive together. */
	public int lockAndCountOthers(UUID user, String questionKey) {
		jdbc.queryForObject("SELECT id FROM users WHERE id=? FOR UPDATE", UUID.class, user);
		Integer count = jdbc.queryForObject("SELECT count(*) FROM saved_answers WHERE user_id=? AND question_key<>?",
				Integer.class, user, questionKey);
		return count == null ? 0 : count;
	}

	/** Adds the answer, or replaces the one already saved for the same question. */
	public Saved put(UUID user, String question, String questionKey, String answer) {
		return jdbc.query("""
				INSERT INTO saved_answers(id, user_id, question, question_key, answer) VALUES (?,?,?,?,?)
				ON CONFLICT ON CONSTRAINT saved_answers_one_per_question
				DO UPDATE SET question=excluded.question, answer=excluded.answer, updated_at=now()
				RETURNING id, question, question_key, answer, updated_at
				""", (rs, n) -> row(rs), UUID.randomUUID(), user, question, questionKey, answer).getFirst();
	}

	public boolean delete(UUID user, UUID id) {
		return jdbc.update("DELETE FROM saved_answers WHERE id=? AND user_id=?", id, user) == 1;
	}

	private static Saved row(ResultSet rs) throws SQLException {
		return new Saved(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4),
				rs.getObject(5, OffsetDateTime.class).toInstant());
	}
}
