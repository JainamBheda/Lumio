package com.lumio.jobs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.sun.net.httpserver.HttpServer;

import com.lumio.common.tasks.TaskQueue;
import com.lumio.common.tasks.TaskWorker;
import com.lumio.company.api.CompanyDirectoryService;
import com.lumio.company.api.CompanyInfoService;
import com.lumio.credits.api.CreditService;
import com.lumio.jobs.api.BoardCrawlService;
import com.lumio.jobs.api.IngestionOperations;
import com.lumio.jobs.api.JobSourceOperationsService;
import com.lumio.jobs.infrastructure.CommonCrawlIndex;
import com.lumio.jobs.infrastructure.CompanyInfoTask;
import com.lumio.jobs.infrastructure.CompanyLogoReader;
import com.lumio.jobs.infrastructure.JobIngestionService;
import com.lumio.jobs.infrastructure.JobRepository;
import com.lumio.jobs.infrastructure.JobRequirementsIndexer;
import com.lumio.jobs.infrastructure.JobSourceRepository;

import tools.jackson.databind.ObjectMapper;

/**
 * Phase 6 against PostgreSQL: the Common Crawl board search and dead-board re-check (the index and Lever replaced by a
 * local server), employer logos and Wikidata facts (Wikidata replaced by the same server), and the admin operations
 * panel. Every employer, board and address here is made up.
 */
@SpringBootTest(properties = {"lumio.admin-emails=operator@example.com", "lumio.jobs.min-request-interval-ms=0",
		"lumio.jobs.retry-backoff-ms=0", "lumio.jobs.allow-private-hosts=true", "lumio.tasks.workers=0",
		"lumio.jobs.import-registry-on-startup=false", "lumio.jobs.initial-delay-ms=3600000",
		"lumio.jobs.board-crawl.index-interval-ms=0", "lumio.jobs.board-crawl.max-added=2", "lumio.company-info.enabled=true",
		"lumio.company-info.contact=https://lumio.example/contact", "lumio.company-info.initial-delay-ms=3600000"})
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Testcontainers
class ScaleUpIT {

	private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0x0D, 'I', 'H', 'D', 'R'};
	private static final Map<String, String> LEVER = new ConcurrentHashMap<>();
	private static final List<String> INDEX_LINES = new CopyOnWriteArrayList<>();
	private static final List<String> WIKIDATA_AGENTS = new CopyOnWriteArrayList<>();
	private static final List<String> WIKIDATA_QUERIES = new CopyOnWriteArrayList<>();
	private static final HttpServer STUB = start();

	@Container
	@ServiceConnection
	static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:18");

	@DynamicPropertySource
	static void stubs(DynamicPropertyRegistry registry) {
		String origin = "http://127.0.0.1:" + STUB.getAddress().getPort();
		registry.add("lumio.jobs.lever-url", () -> origin);
		registry.add("lumio.jobs.board-crawl.index-url", () -> origin);
		registry.add("lumio.company-info.wikidata-url", () -> origin + "/sparql");
	}

	@AfterAll
	static void stop() {
		STUB.stop(0);
	}

	@MockitoBean private CompanyLogoReader logos;

	@Autowired private MockMvc mockMvc;
	@Autowired private JdbcTemplate jdbc;
	@Autowired private TaskWorker worker;
	@Autowired private CompanyInfoTask companyInfo;
	@Autowired private CompanyInfoService info;
	@Autowired private CreditService credits;
	@Autowired private BoardCrawlService boardSearch;
	@Autowired private TaskQueue tasks;
	@Autowired private CommonCrawlIndex index;
	@Autowired private JobIngestionService ingestion;
	@Autowired private JobRequirementsIndexer requirements;
	@Autowired private JobSourceRepository sources;
	@Autowired private CompanyDirectoryService companies;
	@Autowired private JobRepository jobRows;
	@Autowired private IngestionOperations ingestionRuns;
	@Autowired private ObjectMapper mapper;

	private final RequestPostProcessor operator = user("operator@example.com");
	private final RequestPostProcessor candidate = user("scale-candidate@example.com");

	@BeforeEach
	void reset() {
		jdbc.update("DELETE FROM board_crawl_candidates");
		jdbc.update("DELETE FROM board_crawl_runs");
		jdbc.update("INSERT INTO users (email, email_verified_at) VALUES ('operator@example.com', now()) ON CONFLICT DO NOTHING");
		jdbc.update("INSERT INTO users (email, email_verified_at) VALUES ('scale-candidate@example.com', now()) ON CONFLICT DO NOTHING");
		INDEX_LINES.clear();
		LEVER.clear();
	}

	@Test
	void boardSearchAddsBoardsWithIndiaListingsAsPendingSourcesOnly() throws Exception {
		INDEX_LINES.addAll(List.of(
				"{\"url\":\"https://jobs.lever.co/acme-india/1a2b\",\"status\":\"200\"}",
				"{\"url\":\"https://jobs.lever.co/acme-india\",\"status\":\"200\"}",
				"{\"url\":\"https://jobs.lever.co/acme-us\",\"status\":\"200\"}",
				"{\"url\":\"https://jobs.lever.co/acme-empty\",\"status\":\"200\"}",
				"{\"url\":\"https://jobs.lever.co/acme-gone\",\"status\":\"404\"}"));
		LEVER.put("acme-india", "[" + posting("l1", "Backend Engineer", "Bengaluru") + "," + posting("l2", "Sales", "Austin, TX") + "]");
		LEVER.put("acme-us", "[" + posting("l3", "Account Executive", "Austin, TX") + "]");
		LEVER.put("acme-empty", "[]");
		String search = "/api/v1/admin/job-sources/board-search";

		mockMvc.perform(json(post(search).with(candidate).with(csrf()), "{\"providers\":[\"LEVER\"]}"))
				.andExpect(status().isForbidden());
		mockMvc.perform(json(post(search).with(operator).with(csrf()), "{\"providers\":[\"JOBICY\"]}"))
				.andExpect(status().isBadRequest());
		mockMvc.perform(json(post(search).with(operator).with(csrf()), "{\"providers\":[\"LEVER\"]}"))
				.andExpect(status().isAccepted()).andExpect(jsonPath("$.status").value("QUEUED"));
		mockMvc.perform(json(post(search).with(operator).with(csrf()), "{\"providers\":[\"LEVER\"]}"))
				.andExpect(status().isConflict());

		worker.drain();

		mockMvc.perform(get(search).with(operator)).andExpect(status().isOk())
				.andExpect(jsonPath("$.runs[0].status").value("COMPLETED"))
				.andExpect(jsonPath("$.runs[0].indexId").value("CC-MAIN-2026-47"))
				.andExpect(jsonPath("$.runs[0].urlsRead").value(4))
				.andExpect(jsonPath("$.runs[0].boardsFound").value(3))
				.andExpect(jsonPath("$.runs[0].boardsChecked").value(3))
				.andExpect(jsonPath("$.runs[0].sourcesAdded").value(1))
				.andExpect(jsonPath("$.outcomes.ADDED").value(1))
				.andExpect(jsonPath("$.outcomes.NO_INDIA").value(1))
				.andExpect(jsonPath("$.outcomes.EMPTY").value(1));
		mockMvc.perform(get(search).with(candidate)).andExpect(status().isForbidden());

		// Added, limited to India, and still waiting for a person's review: nothing syncs from it yet.
		assertThat(jdbc.queryForMap("SELECT policy_status, india_only, careers_url FROM job_sources "
				+ "WHERE provider = 'LEVER' AND board_id = 'acme-india'")).containsEntry("policy_status", "PENDING")
				.containsEntry("india_only", true).containsEntry("careers_url", "https://jobs.lever.co/acme-india");
		assertThat(jdbc.queryForObject("SELECT actor FROM job_source_audit a JOIN job_sources s ON s.id = a.source_id "
				+ "WHERE s.board_id = 'acme-india' AND a.action = 'DISCOVERED'", String.class)).isEqualTo(BoardCrawlService.ACTOR);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM job_sources WHERE board_id IN ('acme-us', 'acme-empty', 'acme-gone')",
				Integer.class)).isZero();
		assertThat(jdbc.queryForObject("SELECT count(*) FROM ingestion_runs r JOIN job_sources s ON s.id = r.source_id "
				+ "WHERE s.board_id = 'acme-india'", Integer.class)).isZero();

		// A second run right away reads nothing again: one board is a source, the others were checked recently.
		mockMvc.perform(json(post(search).with(operator).with(csrf()), "{\"providers\":[\"LEVER\"]}"))
				.andExpect(status().isAccepted());
		worker.drain();
		mockMvc.perform(get(search).with(operator)).andExpect(jsonPath("$.runs[0].boardsChecked").value(0))
				.andExpect(jsonPath("$.runs[0].notes").value(containsString("1 board is already a source.")));
	}

	@Test
	void boardSearchAddsBoardsWithSoftwareRolesForFreshersFirstAndOffersTheRestToTheNextRun() throws Exception {
		for (String board : List.of("rank-sales", "rank-senior", "rank-fresher")) {
			INDEX_LINES.add("{\"url\":\"https://jobs.lever.co/" + board + "\",\"status\":\"200\"}");
		}
		LEVER.put("rank-sales", "[" + posting("s1", "Sales Executive", "Pune") + "," + posting("s2", "Sales Intern", "Pune")
				+ "," + posting("s3", "HR Executive", "Delhi") + "," + posting("s4", "Accountant", "Delhi") + "]");
		LEVER.put("rank-senior", "[" + posting("b1", "Senior Backend Engineer", "Bengaluru") + ","
				+ posting("b2", "Staff Software Engineer", "Bengaluru") + "]");
		// The role abroad counts for nothing, whatever its level.
		LEVER.put("rank-fresher", "[" + posting("f1", "Software Engineer Intern", "Hyderabad") + ","
				+ posting("f2", "Software Engineer Intern", "Austin, TX") + "]");

		search();

		assertThat(jdbc.queryForList("SELECT board_id || ' ' || outcome || ' ' || india_listings || ' ' || software_listings "
				+ "|| ' ' || fresher_software_listings FROM board_crawl_candidates ORDER BY board_id", String.class))
				.containsExactly("rank-fresher ADDED 1 1 1", "rank-sales LEFT_OUT 4 0 0", "rank-senior ADDED 2 2 0");
		assertThat(sourceCount("rank-sales")).isZero();
		mockMvc.perform(get("/api/v1/admin/job-sources/board-search").with(operator))
				.andExpect(jsonPath("$.runs[0].sourcesAdded").value(2))
				.andExpect(jsonPath("$.runs[0].notes").value(containsString("1 of 2 added have software roles a fresher")))
				.andExpect(jsonPath("$.runs[0].notes").value(containsString("left out 1")))
				.andExpect(jsonPath("$.recent[?(@.boardId == 'rank-fresher')].fresherSoftwareListings").value(1));

		search();

		assertThat(sourceCount("rank-sales")).isEqualTo(1);
		// Boards read in a few requests start on a two hour interval.
		assertThat(jdbc.queryForList("SELECT DISTINCT ingestion_interval_seconds FROM job_sources WHERE board_id LIKE 'rank-%'",
				Integer.class)).containsExactly(7200);
	}

	@Test
	void theRegularBoardSearchCoversApprovedPlatformsOnceAWeekAndWaitsADayAfterAFailure() {
		// No provider is approved as a whole, so nothing starts by itself.
		assertThat(boardSearch.startIfDue()).isFalse();
		assertThat(regularSearch("JOBICY", 7).startIfDue()).isFalse();
		assertThat(regularSearch("LEVER,JOBICY", 0).startIfDue()).isFalse();
		assertThat(jdbc.queryForObject("SELECT count(*) FROM board_crawl_runs", Integer.class)).isZero();
		BoardCrawlService weekly = regularSearch("LEVER,JOBICY", 7);

		assertThat(weekly.startIfDue()).isTrue();
		assertThat(weekly.startIfDue()).isFalse();
		assertThat(jdbc.queryForMap("SELECT requested_by, providers::text AS providers, revalidate, status FROM board_crawl_runs"))
				.containsEntry("requested_by", BoardCrawlService.SCHEDULE_ACTOR).containsEntry("providers", "{LEVER}")
				.containsEntry("revalidate", false).containsEntry("status", "QUEUED");

		INDEX_LINES.add("{\"url\":\"https://jobs.lever.co/weekly-empty\",\"status\":\"200\"}");
		LEVER.put("weekly-empty", "[]");
		worker.drain();
		assertThat(jdbc.queryForObject("SELECT status FROM board_crawl_runs", String.class)).isEqualTo("COMPLETED");
		jdbc.update("UPDATE board_crawl_runs SET created_at = now() - interval '6 days'");
		assertThat(weekly.startIfDue()).isFalse();
		jdbc.update("UPDATE board_crawl_runs SET created_at = now() - interval '8 days'");
		assertThat(weekly.startIfDue()).isTrue();

		// A run that failed, or that the index gave nothing to, is tried again the next day instead of the next week.
		jdbc.update("DELETE FROM board_crawl_runs WHERE status = 'COMPLETED'");
		jdbc.update("UPDATE board_crawl_runs SET status = 'FAILED', created_at = now() - interval '20 hours'");
		assertThat(weekly.startIfDue()).isFalse();
		jdbc.update("UPDATE board_crawl_runs SET created_at = now() - interval '25 hours'");
		assertThat(weekly.startIfDue()).isTrue();
		jdbc.update("UPDATE board_crawl_runs SET status = 'COMPLETED', boards_found = 0, created_at = now() - interval '25 hours'");
		assertThat(weekly.startIfDue()).isTrue();
	}

	@Test
	void aBoardThatKeepsAnswering404IsDisabledOnlyWhenItIsStillGone() throws Exception {
		UUID gone = failingSource("gone-board");
		UUID back = failingSource("back-board");
		LEVER.put("back-board", "[]");

		mockMvc.perform(json(post("/api/v1/admin/job-sources/board-search").with(operator).with(csrf()),
				"{\"providers\":[\"LEVER\"],\"revalidate\":true}")).andExpect(status().isAccepted());
		worker.drain();

		assertThat(jdbc.queryForMap("SELECT status, sources_disabled FROM board_crawl_runs ORDER BY created_at DESC LIMIT 1"))
				.containsEntry("status", "COMPLETED").containsEntry("sources_disabled", 1);
		assertThat(jdbc.queryForObject("SELECT enabled FROM job_sources WHERE id = ?", Boolean.class, gone)).isFalse();
		assertThat(jdbc.queryForObject("SELECT enabled FROM job_sources WHERE id = ?", Boolean.class, back)).isTrue();
		assertThat(jdbc.queryForList("SELECT action FROM job_source_audit WHERE source_id = ? ORDER BY created_at", String.class,
				gone)).contains("BOARD_GONE");
		assertThat(jdbc.queryForList("SELECT action FROM job_source_audit WHERE source_id = ?", String.class, back))
				.contains("BOARD_RECHECKED").doesNotContain("BOARD_GONE");
	}

	@Test
	void employerLogosAndWikidataFactsAppearOnlyOnceFoundAndAreServedSafely() throws Exception {
		UUID company = company("Logo Labs", "https://www.logolabs.example");
		UUID job = job(company, "Data Engineer");
		when(logos.read("logolabs.example")).thenReturn(Optional.of(new CompanyLogoReader.Logo("image/png", PNG,
				"a".repeat(64), "https://logolabs.example/apple-touch-icon.png")));

		mockMvc.perform(get("/api/v1/jobs/" + job).with(candidate)).andExpect(status().isOk())
				.andExpect(jsonPath("$.job.companyId").value(company.toString()))
				.andExpect(jsonPath("$.job.companyLogo").value(false))
				.andExpect(jsonPath("$.company.website").value("https://www.logolabs.example"))
				.andExpect(jsonPath("$.company.hqLocation").value(nullValue()));
		mockMvc.perform(get("/api/v1/companies/" + company + "/logo").with(candidate)).andExpect(status().isNotFound());

		assertThat(companyInfo.sweep()).isGreaterThanOrEqualTo(1);
		worker.drain();

		assertThat(WIKIDATA_AGENTS).contains("LumioCompanyInfo/1.0 (https://lumio.example/contact)");
		assertThat(WIKIDATA_QUERIES).anyMatch(query -> query.contains("https://logolabs.example")
				&& query.contains("https://www.logolabs.example/"));
		mockMvc.perform(get("/api/v1/jobs/" + job).with(candidate)).andExpect(status().isOk())
				.andExpect(jsonPath("$.job.companyLogo").value(true))
				.andExpect(jsonPath("$.company.hqLocation").value("Pune"))
				.andExpect(jsonPath("$.company.hqCountry").value("India"))
				.andExpect(jsonPath("$.company.employees").value(250))
				.andExpect(jsonPath("$.company.employeesAsOf").value("2025-04-01"))
				.andExpect(jsonPath("$.company.wikidataId").value("Q4242"));
		String tag = "\"" + "a".repeat(64) + "\"";
		mockMvc.perform(get("/api/v1/companies/" + company + "/logo").with(candidate)).andExpect(status().isOk())
				.andExpect(header().string("Content-Type", "image/png"))
				.andExpect(header().string("X-Content-Type-Options", "nosniff"))
				.andExpect(header().string("Content-Security-Policy", containsString("default-src 'none'")))
				.andExpect(header().string("ETag", tag));
		mockMvc.perform(get("/api/v1/companies/" + company + "/logo").with(candidate).header("If-None-Match", tag))
				.andExpect(status().isNotModified());
		mockMvc.perform(get("/api/v1/companies/" + company + "/logo")).andExpect(status().isUnauthorized());
		// Looked up now, so not again until the refresh period has passed.
		assertThat(info.due(List.of(company), Duration.ofDays(30), 10)).isEmpty();
	}

	@Test
	void aWebsiteOnAJobPlatformIsNeverLookedUpAsTheEmployers() {
		UUID company = company("Board Only Co", "https://jobs.lever.co/board-only-co");

		assertThat(info.target(company)).isEmpty();
		assertThat(info.due(List.of(company), Duration.ofDays(30), 10)).isEmpty();
	}

	@Test
	void theOperationsPanelIsForOperatorsAndSumsEachPart() throws Exception {
		UUID account = jdbc.queryForObject("SELECT id FROM users WHERE email = 'scale-candidate@example.com'", UUID.class);
		credits.balance(account);
		String panel = "/api/v1/admin/outreach/operations";

		mockMvc.perform(get(panel).with(candidate)).andExpect(status().isForbidden());
		mockMvc.perform(get(panel)).andExpect(status().isUnauthorized());
		mockMvc.perform(get(panel).param("days", "0").with(operator)).andExpect(status().isBadRequest());
		mockMvc.perform(get(panel).param("days", "30").with(operator)).andExpect(status().isOk())
				.andExpect(jsonPath("$.days").value(30))
				.andExpect(jsonPath("$.contacts.steps.length()").value(7))
				.andExpect(jsonPath("$.contacts.steps[4].step").value("FINDER"))
				.andExpect(jsonPath("$.drafting.readyP50Ms").value(0))
				.andExpect(jsonPath("$.ai.calls").value(0))
				.andExpect(jsonPath("$.ai.costPerReadyDraft").value(nullValue()))
				.andExpect(jsonPath("$.credits.granted").value(greaterThanOrEqualTo(15)))
				.andExpect(jsonPath("$.credits.spent").value(0));
	}

	/** Queues a Lever board search as the operator and runs it. */
	private void search() throws Exception {
		mockMvc.perform(json(post("/api/v1/admin/job-sources/board-search").with(operator).with(csrf()),
				"{\"providers\":[\"LEVER\"]}")).andExpect(status().isAccepted());
		worker.drain();
	}

	private Integer sourceCount(String board) {
		return jdbc.queryForObject("SELECT count(*) FROM job_sources WHERE board_id = ?", Integer.class, board);
	}

	/** The board search as it runs where the operator approved these providers as a whole. */
	private BoardCrawlService regularSearch(String approvedProviders, int everyDays) {
		var operations = new JobSourceOperationsService(sources, companies, ingestion, jobRows, jdbc, mapper, ingestionRuns,
				approvedProviders);
		return new BoardCrawlService(jdbc, tasks, index, ingestion, operations, requirements, 100, 10, 10, 30, everyDays);
	}

	private UUID failingSource(String board) {
		UUID company = company("Failing " + board, null);
		UUID source = UUID.randomUUID();
		jdbc.update("INSERT INTO job_sources (id, company_id, provider, board_id, enabled, last_error) VALUES (?, ?, 'LEVER', ?, true, 'HTTP_404')",
				source, company, board);
		for (int i = 1; i <= 3; i++) {
			jdbc.update("""
					INSERT INTO ingestion_runs(id, source_id, source_name, trigger_type, status, retry_count, max_retries, created_at,
					    updated_at, started_at, completed_at, error_summary)
					VALUES (?, ?, ?, 'SCHEDULED', 'FAILED', 0, 3, now() - make_interval(hours => ?), now(), now() - make_interval(hours => ?),
					    now() - make_interval(hours => ?), 'HTTP_404')
					""", UUID.randomUUID(), source, board, i, i, i);
		}
		return source;
	}

	private UUID company(String name, String website) {
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO companies (id, name, normalized_name, website) VALUES (?, ?, ?, ?)", id, name,
				name.toLowerCase(Locale.ROOT) + " " + id, website);
		return id;
	}

	private UUID job(UUID company, String title) {
		UUID source = UUID.randomUUID();
		jdbc.update("INSERT INTO job_sources (id, company_id, provider, board_id, enabled) VALUES (?, ?, 'LEVER', ?, false)",
				source, company, "it-" + source);
		UUID id = UUID.randomUUID();
		jdbc.update("""
				INSERT INTO jobs (id, company_id, source_id, external_id, title, description, apply_url, source_url,
				    normalized_title, normalized_company, normalized_location, normalized_description)
				VALUES (?, ?, ?, ?, ?, 'Build pipelines.', ?, ?, ?, 'it', '', 'build pipelines.')
				""", id, company, source, id.toString(), title, "https://listings.example/" + id, "https://listings.example/" + id,
				title.toLowerCase(Locale.ROOT));
		return id;
	}

	private static String posting(String id, String title, String location) {
		return "{\"id\":\"" + id + "\",\"text\":\"" + title + "\",\"categories\":{\"location\":\"" + location
				+ "\",\"commitment\":\"Full-time\"},\"hostedUrl\":\"https://jobs.lever.co/x/" + id + "\",\"applyUrl\":\"https://jobs.lever.co/x/"
				+ id + "/apply\",\"createdAt\":1796000000000,\"descriptionPlain\":\"Work.\"}";
	}

	private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder json(
			org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request, String body) {
		return request.contentType(MediaType.APPLICATION_JSON).content(body);
	}

	/** The Common Crawl index, Lever's postings API and the Wikidata query service, as one local server. */
	private static HttpServer start() {
		try {
			HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
			String origin = "http://127.0.0.1:" + server.getAddress().getPort();
			server.createContext("/", exchange -> {
				String path = exchange.getRequestURI().getPath();
				String query = exchange.getRequestURI().getRawQuery() == null ? "" : exchange.getRequestURI().getRawQuery();
				int status = 200;
				String type = "application/json";
				String body;
				if (path.equals("/collinfo.json")) {
					body = "[{\"id\":\"CC-MAIN-2026-47\",\"cdx-api\":\"" + origin + "/cdx\"}]";
				}
				else if (path.equals("/cdx") && query.contains("showNumPages")) {
					body = "{\"pages\":1}";
				}
				else if (path.equals("/cdx") && query.contains("jobs.lever.co") && !INDEX_LINES.isEmpty()) {
					body = String.join("\n", INDEX_LINES) + "\n";
					type = "text/x-ndjson";
				}
				else if (path.startsWith("/v0/postings/") && LEVER.containsKey(path.substring("/v0/postings/".length()))) {
					body = LEVER.get(path.substring("/v0/postings/".length()));
				}
				else if (path.equals("/sparql")) {
					WIKIDATA_AGENTS.add(exchange.getRequestHeaders().getFirst("User-Agent"));
					WIKIDATA_QUERIES.add(java.net.URLDecoder.decode(query, StandardCharsets.UTF_8));
					type = "application/sparql-results+json";
					body = """
							{"head":{"vars":["item","hqLabel","countryLabel","employees","when"]},"results":{"bindings":[
							 {"item":{"type":"uri","value":"http://www.wikidata.org/entity/Q4242"},"hqLabel":{"type":"literal","value":"Pune"},
							  "countryLabel":{"type":"literal","value":"India"},"employees":{"type":"literal","value":"250"},
							  "when":{"type":"literal","value":"2025-04-01T00:00:00Z"}}]}}""";
				}
				else {
					status = 404;
					body = "{\"error\":\"not found\"}";
				}
				byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
				exchange.getResponseHeaders().add("Content-Type", type);
				exchange.sendResponseHeaders(status, bytes.length);
				try (var out = exchange.getResponseBody()) {
					out.write(bytes);
				}
			});
			server.start();
			return server;
		}
		catch (IOException exception) {
			throw new UncheckedIOException(exception);
		}
	}
}
