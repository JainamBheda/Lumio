package com.lumio.jobs;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.lumio.auth.infrastructure.UserAccountEntity;
import com.lumio.auth.infrastructure.UserAccountRepository;
import com.lumio.jobs.api.CandidateJobsService;
import com.lumio.jobs.api.CandidateJobsService.SearchRequest;
import com.lumio.jobs.infrastructure.JobRequirementsIndexer;

/**
 * Opt-in timing of job search over synthetic listings in a throwaway database.
 * Run with {@code -Dlumio.perf=true -Dit.test=JobSearchPerformanceIT}.
 */
@SpringBootTest
@Testcontainers
@EnabledIfSystemProperty(named = "lumio.perf", matches = "true")
class JobSearchPerformanceIT {

	private static final int LISTINGS = 5_000;

	@Container
	@ServiceConnection
	static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:18");

	@Autowired private CandidateJobsService jobs;
	@Autowired private JobRequirementsIndexer indexer;
	@Autowired private UserAccountRepository users;
	@Autowired private JdbcTemplate jdbc;

	@Test
	void measureSearch() {
		String email = "perf@example.com";
		users.save(new UserAccountEntity(UUID.randomUUID(), email, null, Instant.now()));
		seed();
		indexer.backfill();
		jdbc.execute("ANALYZE");

		time("newest, no filter", () -> jobs.search(email, request(null, null, "NEWEST")));
		time("text and location", () -> jobs.search(email, request("java developer", "Pune", "NEWEST")));
		time("best match, first call", () -> jobs.search(email, request(null, null, "BEST_MATCH")));
		time("best match, analysis cached", () -> jobs.search(email, request(null, null, "BEST_MATCH")));

		assertThat(jobs.search(email, request(null, null, "NEWEST")).total()).isEqualTo(LISTINGS);
	}

	private void seed() {
		UUID company = UUID.randomUUID();
		UUID source = UUID.randomUUID();
		jdbc.update("INSERT INTO companies(id, name, normalized_name) VALUES (?, 'Synthetic', 'synthetic')", company);
		jdbc.update("INSERT INTO job_sources(id, company_id, provider, board_id, terms_reviewed) VALUES (?, ?, 'LEVER', 'synthetic', false)",
				source, company);
		jdbc.update("""
				INSERT INTO jobs(id, company_id, source_id, external_id, title, location, work_mode, employment_type,
				  description, apply_url, source_url, normalized_title, normalized_company, normalized_location,
				  normalized_description)
				SELECT gen_random_uuid(), ?, ?, 'synthetic-' || n,
				  (ARRAY['Java Developer','Data Analyst','Frontend Engineer','QA Engineer','Product Intern'])[1 + n % 5] || ' ' || n,
				  (ARRAY['Pune','Bengaluru','Mumbai','Hyderabad','Remote India'])[1 + n % 7 % 5], 'ONSITE', 'FULL_TIME',
				  repeat('We build products for customers and work in small teams. ', 40) || E'\\nRequirements\\n- '
				    || (n % 6) || '+ years of experience\\n- Java, SQL and Git\\nResponsibilities\\n- Build and test services ' || n,
				  'https://example.invalid/' || n, 'https://example.invalid/' || n, 'role', 'synthetic', 'pune', 'text'
				FROM generate_series(1, ?) AS n
				""", company, source, LISTINGS);
	}

	private static SearchRequest request(String query, String location, String sort) {
		return new SearchRequest(query, location, null, null, null, null, null, null, null, sort, 0, 20);
	}

	private static void time(String label, Supplier<?> search) {
		long start = System.nanoTime();
		search.get();
		System.out.printf("PERF %-30s %d ms%n", label, (System.nanoTime() - start) / 1_000_000);
	}
}
