package com.lumio.autofill;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.lumio.auth.api.AccountDataService;
import com.lumio.auth.api.AuthService;
import com.lumio.auth.domain.AuthTokenHasher;

import tools.jackson.databind.ObjectMapper;

/** The extension key and what it opens: its own API, nothing else, for one account, until it ends. */
@SpringBootTest(properties = {"lumio.extension.enabled=true", "lumio.tasks.workers=0",
		"lumio.extension.store-url=https://evil.example/extension"})
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Testcontainers
class BrowserExtensionIT {

	private static final String KEYS = "/api/v1/extension-key";
	private static final String API = "/api/v1/extension";
	private static final String LEVER = "https://jobs.lever.co/acme/29f8892c-e0fe-4bb0-a1c1-5c19be4698e9/apply?lever-source=x";

	@Container
	@ServiceConnection
	static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:18");

	@TempDir
	static Path storage;

	@DynamicPropertySource
	static void storage(DynamicPropertyRegistry registry) {
		registry.add("lumio.resume.storage.local-root", () -> storage.toString());
	}

	@Autowired private MockMvc mockMvc;
	@Autowired private JdbcTemplate jdbc;
	@Autowired private ObjectMapper mapper;
	@Autowired private AccountDataService accounts;
	@Autowired private AuthService auth;
	@Autowired private AuthTokenHasher hasher;

	private String owner;
	private String other;

	@BeforeEach
	void accounts() {
		jdbc.execute("TRUNCATE job_source_references, jobs, job_sources, users, companies CASCADE");
		// Fresh addresses: ending an account's sessions outlives the test that did it.
		owner = "owner-" + UUID.randomUUID() + "@example.com";
		other = "other-" + UUID.randomUUID() + "@example.com";
		jdbc.update("INSERT INTO users (email) VALUES (?), (?)", owner, other);
		jdbc.update("""
				INSERT INTO candidate_profiles (user_id, full_name, location, degree, graduation_year, verified_resume_facts)
				SELECT id, 'Asha Devi Rao', 'Pune', 'B.Tech', 2024, ?::jsonb FROM users WHERE email = ?
				""", """
				{"data":{"identity":{"phone":"+91 90000 00001","linkedIn":"linkedin.com/in/asha"},"skills":["Java"],
				"experience":[{"company":"Old Co","designation":"Intern","employmentType":"Internship","startDate":"2022-01","endDate":"2022-06"},
				{"company":"Beta Labs","designation":"Developer","employmentType":"Full-time","startDate":"2024-06","endDate":"Present"}]}}""", owner);
	}

	@Test
	void theKeyOpensOnlyTheFormHelper() throws Exception {
		String key = key(owner);
		with(get(API + "/me"), key).andExpect(status().isOk()).andExpect(jsonPath("$.account").value(owner));

		for (MockHttpServletRequestBuilder attempt : List.of(get("/api/v1/account/export"), get("/api/v1/applications"),
				get("/api/v1/application-answers"), get(KEYS), get("/api/v1/outreach/drafts"), get("/api/v1/auth/me"))) {
			with(attempt, key).andExpect(status().isUnauthorized());
		}
		// And the session opens none of the form helper, so another site can't use the cookie there.
		mockMvc.perform(get(API + "/me").with(user(owner).roles("USER"))).andExpect(status().isForbidden());
		mockMvc.perform(get(API + "/me")).andExpect(status().isUnauthorized());
		mockMvc.perform(get(API + "/cv")).andExpect(status().isUnauthorized());
		with(get(API + "/me"), "plx_" + "A".repeat(43)).andExpect(status().isUnauthorized());
		with(get(API + "/me"), "").andExpect(status().isUnauthorized());
		with(get(API + "/unknown"), "x").andExpect(status().isUnauthorized());
	}

	@Test
	void creatingAKeyNeedsTheSessionAndACsrfTokenAndEndsTheOneBefore() throws Exception {
		mockMvc.perform(post(KEYS).with(csrf())).andExpect(status().isUnauthorized());
		mockMvc.perform(post(KEYS).with(user(owner))).andExpect(status().isForbidden());

		String first = key(owner);
		String second = key(owner);
		assertThat(first).matches("plx_[A-Za-z0-9_-]{43}").isNotEqualTo(second);
		with(get(API + "/me"), first).andExpect(status().isUnauthorized());
		with(get(API + "/me"), second).andExpect(status().isOk());
		assertThat(jdbc.queryForList("SELECT key_hash FROM extension_keys", String.class)).containsExactly(hasher.hash(second));

		mockMvc.perform(get(KEYS).with(user(owner))).andExpect(jsonPath("$.connected").value(true))
				.andExpect(jsonPath("$.lastUsedAt").isNotEmpty())
				// Only the Chrome Web Store is ever offered as the place to install from.
				.andExpect(jsonPath("$.storeUrl").value(nullValue()));
		mockMvc.perform(get(KEYS).with(user(other))).andExpect(jsonPath("$.connected").value(false));
		mockMvc.perform(delete(KEYS).with(user(owner)).with(csrf())).andExpect(status().isOk())
				.andExpect(jsonPath("$.connected").value(false));
		with(get(API + "/me"), second).andExpect(status().isUnauthorized());
	}

	@Test
	void aKeyEndsWithAPasswordResetWithDisuseAndWithTheAccount() throws Exception {
		String key = key(owner);
		jdbc.update("INSERT INTO auth_tokens (user_id, type, token_hash, expires_at) SELECT id, 'PASSWORD_RESET', ?, "
				+ "now() + interval '1 hour' FROM users WHERE email=?", hasher.hash("reset-token-for-the-extension-test-0001"), owner);
		auth.resetPassword("reset-token-for-the-extension-test-0001", "NewStudentPass123");
		with(get(API + "/me"), key).andExpect(status().isUnauthorized());

		String unused = key(other);
		jdbc.update("UPDATE extension_keys SET created_at = now() - interval '91 days'");
		with(get(API + "/me"), unused).andExpect(status().isUnauthorized());
		mockMvc.perform(get(KEYS).with(user(other))).andExpect(jsonPath("$.connected").value(false));

		String last = key(other);
		assertThat(accounts.export(other).get("browserExtension")).hasSize(1);
		assertThat(accounts.export(other).toString()).doesNotContain("key_hash", last, hasher.hash(last));
		accounts.delete(other, other);
		with(get(API + "/me"), last).andExpect(status().isUnauthorized());
		assertThat(jdbc.queryForObject("SELECT count(*) FROM extension_keys", Integer.class)).isZero();
	}

	@Test
	void extensionsMayCallItAndWebPagesMayNot() throws Exception {
		String key = key(owner);
		with(get(API + "/me").header("Origin", "chrome-extension://abcdefghijklmnopabcdefghijklmnop"), key)
				.andExpect(status().isOk()).andExpect(header().doesNotExist("Access-Control-Allow-Credentials"));
		mockMvc.perform(options(API + "/form").header("Origin", "chrome-extension://abcdefghijklmnopabcdefghijklmnop")
				.header("Access-Control-Request-Method", "POST").header("Access-Control-Request-Headers", "authorization,content-type"))
				.andExpect(status().isOk());
		with(get(API + "/me").header("Origin", "https://jobs.lever.co"), key).andExpect(status().isForbidden());
	}

	@Test
	void offersTheCandidatesOwnAnswersWithWhereEachCameFrom() throws Exception {
		String key = key(owner);
		jdbc.update("INSERT INTO application_answers(user_id, phone, notice_period, work_countries, willing_to_relocate) "
				+ "SELECT id, '+91 90000 00002', '30 days', '{India}', true FROM users WHERE email=?", owner);
		with(json(post(API + "/answers"), "{\"question\":\"Why us?\",\"answer\":\"I like your product\"}"), key).andExpect(status().isOk());
		with(json(post(API + "/answers"), "{\"question\":\"Gender\",\"answer\":\"x\"}"), key).andExpect(status().isBadRequest());

		String form = with(json(post(API + "/form"), "{\"pageUrl\":\"" + LEVER + "\"}"), key).andExpect(status().isOk())
				.andExpect(jsonPath("$.account").value(owner)).andExpect(jsonPath("$.workCountries[0]").value("India"))
				.andExpect(jsonPath("$.saved[0].answer").value("I like your product"))
				.andExpect(jsonPath("$.cv").value(nullValue())).andExpect(jsonPath("$.job").value(nullValue()))
				.andReturn().getResponse().getContentAsString();
		var answers = new java.util.TreeMap<String, String>();
		mapper.readTree(form).path("answers").forEach(answer -> answers.put(answer.path("key").asString(),
				answer.path("value").asString() + " | " + answer.path("source").asString()));
		assertThat(answers).containsEntry("PHONE", "+91 90000 00002 | ANSWERS")
				.containsEntry("LINKEDIN", "https://linkedin.com/in/asha | CV")
				.containsEntry("FIRST_NAME", "Asha Devi | PROFILE").containsEntry("LAST_NAME", "Rao | PROFILE")
				.containsEntry("CURRENT_COMPANY", "Beta Labs | CV").containsEntry("EMAIL", owner + " | ACCOUNT")
				.containsEntry("RELOCATE", "Yes | ANSWERS").doesNotContainKeys("GITHUB", "EXPECTED_PAY");

		with(json(post(API + "/form"), "{\"pageUrl\":\"" + LEVER + "\"}"), key(other)).andExpect(status().isOk())
				.andExpect(jsonPath("$.saved").isEmpty()).andExpect(jsonPath("$.workCountries").isEmpty());
	}

	@Test
	void handsOverTheCandidatesOwnCv() throws Exception {
		String key = key(owner);
		with(get(API + "/cv"), key).andExpect(status().isNotFound());
		byte[] pdf = onePage();
		mockMvc.perform(multipart("/api/v1/resume/me").file(new MockMultipartFile("file", "Asha CV.pdf", "application/pdf",
				pdf)).with(user(owner)).with(csrf())).andExpect(status().is2xxSuccessful());

		with(json(post(API + "/form"), "{\"pageUrl\":\"" + LEVER + "\"}"), key).andExpect(jsonPath("$.cv.filename").value("Asha CV.pdf"));
		with(get(API + "/cv"), key).andExpect(status().isOk()).andExpect(jsonPath("$.filename").value("Asha CV.pdf"))
				.andExpect(jsonPath("$.mimeType").value("application/pdf"))
				.andExpect(jsonPath("$.base64").value(Base64.getEncoder().encodeToString(pdf)));
		with(get(API + "/cv"), key(other)).andExpect(status().isNotFound());
	}

	@Test
	void tracksAnApplicationAgainstTheListingLumioHas() throws Exception {
		String key = key(owner);
		UUID job = listing("LEVER", "Acme", "29f8892c-e0fe-4bb0-a1c1-5c19be4698e9");
		with(json(post(API + "/form"), "{\"pageUrl\":\"" + LEVER + "\"}"), key)
				.andExpect(jsonPath("$.job.id").value(job.toString())).andExpect(jsonPath("$.job.stage").value(nullValue()));

		// The thank-you page is the same job; what the page calls it doesn't replace what Lumio knows.
		applied(key, LEVER.replace("/apply", "/thanks"), "Thank you", "Someone").andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(job.toString())).andExpect(jsonPath("$.title").value("Java Developer"))
				.andExpect(jsonPath("$.stage").value("APPLIED"));
		applied(key, LEVER, "Again", "Again").andExpect(status().isOk());
		assertThat(jdbc.queryForObject("SELECT count(*) FROM applications", Integer.class)).isEqualTo(1);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM application_events", Integer.class)).isEqualTo(1);

		jdbc.update("UPDATE applications SET stage='INTERVIEW'");
		applied(key, LEVER, "Again", "Again").andExpect(jsonPath("$.stage").value("INTERVIEW"));
	}

	@Test
	void aListingLumioDoesNotHaveIsAddedOnceAndPrivately() throws Exception {
		String key = key(owner);
		String page = "https://job-boards.greenhouse.io/acme/jobs/4970739101/confirmation?gh_src=abc";
		String body = applied(key, page, "Data Analyst", "Acme").andExpect(status().isOk())
				.andExpect(jsonPath("$.stage").value("APPLIED")).andReturn().getResponse().getContentAsString();
		applied(key, "https://boards.greenhouse.io/embed/job_app?for=acme&token=4970739101", "Data Analyst", "Acme")
				.andExpect(jsonPath("$.id").value(mapper.readTree(body).path("id").asString()));
		assertThat(jdbc.queryForObject("SELECT apply_url FROM jobs", String.class))
				.isEqualTo("https://job-boards.greenhouse.io/acme/jobs/4970739101");
		assertThat(jdbc.queryForObject("SELECT u.email FROM jobs j JOIN users u ON u.id=j.owner_user_id", String.class)).isEqualTo(owner);

		with(json(post(API + "/form"), "{\"pageUrl\":\"" + page + "\"}"), key(other)).andExpect(jsonPath("$.job").value(nullValue()));
		applied(key, "https://www.linkedin.com/jobs/view/1", "Data Analyst", "Acme").andExpect(status().isBadRequest());
		applied(key, page, " ", "Acme").andExpect(status().isBadRequest());
	}

	private static byte[] onePage() throws Exception {
		try (PDDocument document = new PDDocument(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
			document.addPage(new PDPage());
			document.save(output);
			return output.toByteArray();
		}
	}

	private UUID listing(String provider, String company, String externalId) {
		UUID companyId = UUID.randomUUID();
		UUID source = UUID.randomUUID();
		UUID job = UUID.randomUUID();
		jdbc.update("INSERT INTO companies(id, name, normalized_name) VALUES (?,?,?)", companyId, company, company.toLowerCase());
		jdbc.update("INSERT INTO job_sources(id, company_id, provider, board_id) VALUES (?,?,?,?)", source, companyId, provider, company);
		jdbc.update("""
				INSERT INTO jobs(id, company_id, source_id, external_id, title, description, apply_url, source_url, first_seen_at,
				    last_verified_at, status, normalized_title, normalized_company, normalized_location, normalized_description,
				    deduplication_status, work_mode, employment_type)
				VALUES (?,?,?,?,'Java Developer','Java','https://jobs.lever.co/x','https://jobs.lever.co/x',now(),now(),'ACTIVE',
				    'java developer',?,'','java','CONFIRMED','UNKNOWN','UNKNOWN')
				""", job, companyId, source, externalId, company.toLowerCase());
		jdbc.update("INSERT INTO job_source_references(id, job_id, source_id, external_id, original_url, first_seen_at, last_verified_at) "
				+ "VALUES (gen_random_uuid(),?,?,?,'https://jobs.lever.co/x',now(),now())", job, source, externalId);
		return job;
	}

	private String key(String account) throws Exception {
		String body = mockMvc.perform(post(KEYS).with(user(account)).with(csrf())).andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();
		return mapper.readTree(body).path("key").asString();
	}

	private ResultActions applied(String key, String page, String title, String company) throws Exception {
		return with(json(post(API + "/applied"), "{\"pageUrl\":\"" + page + "\",\"title\":\"" + title + "\",\"company\":\"" + company + "\"}"), key);
	}

	private ResultActions with(MockHttpServletRequestBuilder request, String key) throws Exception {
		return mockMvc.perform(request.header("Authorization", "Bearer " + key));
	}

	private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
		return request.contentType(MediaType.APPLICATION_JSON).content(body);
	}
}
