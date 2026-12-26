package com.lumio.jobs.api;

import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.lumio.jobs.domain.JobSourceType;
import com.lumio.jobs.infrastructure.BoardWebsiteReader;

/** What an employer says about itself on the job board it runs. */
@Service
public class EmployerBoardPage {

	private static final int BOARDS = 3;

	private final JdbcTemplate jdbc;
	private final BoardWebsiteReader reader;

	public EmployerBoardPage(JdbcTemplate jdbc, BoardWebsiteReader reader) {
		this.jdbc = jdbc;
		this.reader = reader;
	}

	private record Board(JobSourceType provider, String id) { }

	/** The website the employer links from one of its approved boards. Reads up to {@value #BOARDS} public pages. */
	public Optional<String> website(UUID companyId) {
		return jdbc.query("""
				SELECT provider, board_id FROM job_sources WHERE company_id = ? AND owner_user_id IS NULL AND enabled
				  AND policy_status = 'APPROVED' ORDER BY created_at, id LIMIT ?
				""", (rs, n) -> new Board(JobSourceType.valueOf(rs.getString(1)), rs.getString(2)), companyId, BOARDS).stream()
				.filter(board -> !board.provider().feed())
				.map(board -> reader.read(board.provider(), board.id())).flatMap(Optional::stream).findFirst();
	}
}
