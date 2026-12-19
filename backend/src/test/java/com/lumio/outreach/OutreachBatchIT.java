package com.lumio.outreach;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.lumio.common.error.ApiException;
import com.lumio.common.privacy.EmailHash;
import com.lumio.common.tasks.TaskWorker;
import com.lumio.contacts.api.SuppressionService;
import com.lumio.contacts.domain.MailDomainChecker;
import com.lumio.contacts.domain.SiteReader;
import com.lumio.credits.api.CreditService;
import com.lumio.outreach.api.DraftBatchService;
import com.lumio.outreach.api.EmailDraftService;
import com.lumio.outreach.api.OutreachDraftService;
import com.lumio.outreach.api.OutreachRequests.BatchRequest;
import com.lumio.outreach.api.OutreachRequests.GenerateRequest;
import com.lumio.outreach.api.OutreachRequests.RegenerateRequest;
import com.lumio.outreach.api.OutreachRequests.RecipientRequest;
import com.lumio.outreach.api.OutreachRequests.RewriteRequest;
import com.lumio.outreach.api.OutreachResponses;
import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.json.JsonMapper;

/**
 * Styled emails end to end against PostgreSQL: credits held and spent, published addresses, the candidate's actions,
 * opt-outs and the live stream. Employer sites, DNS and the AI provider are local fakes; every name and address is
 * made up, on reserved .example domains.
 */
@SpringBootTest(properties = {"lumio.ai.enabled=true", "lumio.ai.provider=groq", "lumio.ai.groq-api-key=stub-key",
		"lumio.ai.groq-data-terms-reviewed=true", "lumio.ai.groq-privacy-reviewed=true", "lumio.ai.monthly-quota=50",
		"lumio.contacts.opt-out-secret=outreach-batch-it-secret-0123456789abcdef", "lumio.contacts.prefetch.top=50"})
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Testcontainers
@Import(OutreachBatchIT.Fakes.class)
class OutreachBatchIT {

	/** Confirmed resume facts, dated in the past so the experience figure never changes. */
	private static final String FACTS = """
			{"schemaVersion":"1.0.0","data":{
			  "skills":["Java","Postgres","Docker"],
			  "experience":[
			    {"company":"Acme","designation":"Backend Engineer","employmentType":"Full-time",
			     "startDate":"2023-01","endDate":"2023-12","technologies":["Java","Kafka"],
			     "responsibilities":["Built billing APIs","Cut p95 latency by 40%"],
			     "accomplishments":["Shipped invoicing used by 200 customers"]},
			    {"company":"Beta","designation":"Software Intern","employmentType":"Internship",
			     "startDate":"2022-05","endDate":"2022-07","technologies":["React"],
			     "responsibilities":[],"accomplishments":[]}],
			  "projects":[{"name":"Job board","technologies":["Next.js"],"contributions":["Reached 1,000 users"],
			     "description":"A job board"}],
			  "achievements":[{"title":"Smart India Hackathon","description":"Won 2nd place","organization":"AICTE"}]
			}}
			""";
	private static final String GROUNDED = """
			Subject: Java and Kafka for your Backend Engineer role

			[[GREETING]]

			Your Backend Engineer listing asks for Java and Kafka. At Acme, I shipped invoicing used by 200 customers.

			I'm Asha Rao. I have 1 year of experience, and I also work with PostgreSQL, Docker and React.

			I'd be glad to walk you through this work in more detail, and to answer questions about how I approach \
			problems, how I test what I build and how I learn a new codebase. I'm looking for a team where I can keep \
			learning while shipping work that people use. Thank you for reading, and for considering my application. If \
			the role has already been filled, I'd still be grateful to hear about similar openings on the team.

			Best regards,
			Asha Rao""";

	private static final AtomicReference<String> REPLY = new AtomicReference<>();
	private static final List<String> REQUESTS = new CopyOnWriteArrayList<>();
	private static final HttpServer PROVIDER = start();

	@Container
	@ServiceConnection
	static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:18");

	@DynamicPropertySource
	static void provider(DynamicPropertyRegistry registry) {
		registry.add("lumio.ai.groq-url", () -> "http://127.0.0.1:" + PROVIDER.getAddress().getPort() + "/chat");
	}

	@AfterAll
	static void stop() {
		PROVIDER.stop(0);
	}

	@MockitoBean
	private JavaMailSender mailSender;

	@Autowired private DraftBatchService batches;
	@Autowired private EmailDraftService emails;
	@Autowired private OutreachDraftService drafts;
	@Autowired private CreditService credits;
	@Autowired private SuppressionService suppression;
	@Autowired private TaskWorker worker;
	@Autowired private JdbcTemplate jdbc;
	@Autowired private MockMvc mockMvc;
	@Autowired private FakeSite site;

	private String email;
	private UUID owner;

	@BeforeEach
	void candidate() {
		jdbc.execute("TRUNCATE background_tasks, outreach_drafts, company_contacts, contact_discovery_runs, contact_site_checks, "
				+ "suppression_list, email_domains, job_source_references, jobs, job_sources, companies, users CASCADE");
		REQUESTS.clear();
		REPLY.set(GROUNDED);
		site.clear();
		email = "candidate-" + UUID.randomUUID() + "@example.com";
		owner = account(email, FACTS);
	}

	@Test
	void queuesOneDraftPerListingUntilCreditsRunOut() {
		UUID company = company("Brightpath Analytics", null);
		UUID source = source(company);
		UUID first = job(company, source, "Data Engineer", "Build pipelines.");
		UUID second = job(company, source, "Platform Engineer", "Run clusters.");
		UUID third = job(company, source, "Backend Engineer", "Build APIs.");
		credits.balance(owner);
		jdbc.update("UPDATE credit_accounts SET balance = 2 WHERE user_id = ?", owner);

		var batch = batches.batch(email, new BatchRequest(List.of(first, second, third, UUID.randomUUID()), "gap_proof",
				false, false));

		assertThat(batch.queued()).extracting(OutreachResponses.Queued::jobId).containsExactly(first, second);
		assertThat(batch.skipped()).extracting(OutreachResponses.Skipped::reason).containsExactly("NO_CREDITS", "NO_CREDITS");
		assertThat(credits.balance(owner).held()).isEqualTo(2);
		assertThat(credits.balance(owner).available()).isZero();
		assertThat(drafts.list(email)).extracting(OutreachResponses.Draft::status).containsOnly("QUEUED");
		assertThat(jdbc.queryForObject("SELECT outreach_style FROM candidate_profiles WHERE user_id = ?", String.class, owner))
				.isEqualTo("GAP_PROOF");

		jdbc.update("UPDATE credit_accounts SET balance = 10 WHERE user_id = ?", owner);
		var again = batches.batch(email, new BatchRequest(List.of(first, UUID.randomUUID()), "FOUR_LINES", false, false));

		assertThat(again.queued()).isEmpty();
		assertThat(again.skipped()).extracting(OutreachResponses.Skipped::reason).containsExactly("ALREADY_DRAFTED", "UNAVAILABLE");
		// The listing's existing email is named, so Apply Jobs can open it.
		UUID firstDraft = batch.queued().getFirst().draftId();
		assertThat(again.skipped()).extracting(OutreachResponses.Skipped::draftId).containsExactly(firstDraft, null);
		assertThat(emails.draftedJobs(email)).extracting(OutreachResponses.DraftedJob::jobId, OutreachResponses.DraftedJob::draftId)
				.containsExactlyInAnyOrder(tuple(first, firstDraft), tuple(second, batch.queued().get(1).draftId()));
		assertThatThrownBy(() -> batches.batch(email, new BatchRequest(List.of(first), "LONG_LETTER", false, false)))
				.isInstanceOf(ApiException.class).hasMessageContaining("email styles");
		assertThatThrownBy(() -> batches.batch(email, new BatchRequest(List.of(first), "FOUR_LINES", true, false)))
				.isInstanceOf(ApiException.class).hasMessageContaining("Confirm what may be shared");
		String unconfirmed = "new-" + UUID.randomUUID() + "@example.com";
		account(unconfirmed, "{}");
		assertThatThrownBy(() -> batches.batch(unconfirmed, new BatchRequest(List.of(first), "FOUR_LINES", false, false)))
				.isInstanceOf(ApiException.class).hasMessageContaining("Confirm your resume details");
	}

	@Test
	void readsTheEmployersSiteOnceAndSpendsEachCreditWhenItsDraftIsReady() {
		UUID company = company("Northwind Labs", "https://northwind.example");
		site.page("https://northwind.example/", "<a href='/careers'>Careers</a>");
		site.page("https://northwind.example/careers", "<p>Send your CV to careers@northwind.example.</p>");
		UUID source = source(company);
		UUID first = job(company, source, "Backend Engineer", "Northwind Labs builds routing software for delivery fleets.");
		UUID second = job(company, source, "Data Engineer", "Build pipelines.");

		batches.batch(email, new BatchRequest(List.of(first, second), "GAP_PROOF", false, false));
		assertThat(credits.balance(owner).held()).isEqualTo(2);
		worker.drain();

		List<OutreachResponses.Draft> ready = drafts.list(email);
		assertThat(ready).hasSize(2).allSatisfy(draft -> {
			assertThat(draft.status()).isEqualTo("READY");
			assertThat(draft.group()).isEqualTo("READY");
			assertThat(draft.style()).isEqualTo("GAP_PROOF");
			assertThat(draft.generator()).isEqualTo("TEMPLATE");
			assertThat(draft.recipient().email()).isEqualTo("careers@northwind.example");
			assertThat(draft.recipient().source()).isEqualTo("COMPANY_SITE");
			assertThat(draft.recipient().sourceUrl()).isEqualTo("https://northwind.example/careers");
			assertThat(draft.content()).startsWith("Hello Northwind Labs team,").endsWith("Asha Rao").doesNotContain("[");
			assertThat(draft.footer()).contains("on your organisation's website", "/opt-out?t=");
			assertThat(draft.readyAt()).isNotNull();
			assertThat(draft.freeRewritesLeft()).isEqualTo(3);
		});
		assertThat(site.requests("northwind.example")).isEqualTo(2);
		assertThat(credits.balance(owner).balance()).isEqualTo(13);
		assertThat(credits.balance(owner).held()).isZero();
	}

	@Test
	void theTextShowsWhileTheEmployersSiteIsStillRead() {
		UUID company = company("Northwind Labs", "https://northwind.example");
		site.page("https://northwind.example/", "<p>Questions: Priya Shah, Recruiter, priya.shah@northwind.example</p>");
		UUID job = job(company, source(company), "Backend Engineer", "Build APIs.");
		AtomicReference<OutreachResponses.Draft> meanwhile = new AtomicReference<>();
		site.onRead(() -> meanwhile.compareAndSet(null, drafts.list(email).getFirst()));

		batches.batch(email, new BatchRequest(List.of(job), "GAP_PROOF", false, false));
		worker.drain();

		assertThat(meanwhile.get().status()).isEqualTo("FINDING_CONTACT");
		assertThat(meanwhile.get().content()).startsWith("Hello Northwind Labs team,\n").endsWith("Asha Rao");
		OutreachResponses.Draft ready = drafts.list(email).getFirst();
		assertThat(ready.status()).isEqualTo("READY");
		assertThat(ready.recipient().email()).isEqualTo("priya.shah@northwind.example");
		// Only the greeting waits for the person who was found.
		assertThat(ready.subject()).isEqualTo(meanwhile.get().subject());
		assertThat(ready.content()).isEqualTo(meanwhile.get().content().replace("Hello Northwind Labs team,", "Hi Priya,"));
	}

	@Test
	void theSiteIsReadWhileAStyleIsChosenSoTheDraftDoesNotWaitForIt() throws Exception {
		UUID company = company("Northwind Labs", "https://northwind.example");
		site.page("https://northwind.example/", "<p>Questions: Priya Shah, Recruiter, priya.shah@northwind.example</p>");
		UUID job = job(company, source(company), "Backend Engineer", "Build APIs.");
		String body = "{\"jobIds\":[\"" + job + "\"]}";

		mockMvc.perform(post("/api/v1/outreach/prepare").with(user(email)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isAccepted());
		worker.drain();

		assertThat(site.requests("northwind.example")).isEqualTo(1);
		assertThat(drafts.list(email)).isEmpty();
		assertThat(credits.balance(owner).held()).isZero();

		batches.batch(email, new BatchRequest(List.of(job), "GAP_PROOF", false, false));
		worker.drain();
		OutreachResponses.Draft ready = drafts.list(email).getFirst();
		assertThat(ready.status()).isEqualTo("READY");
		assertThat(ready.recipient().email()).isEqualTo("priya.shah@northwind.example");
		assertThat(site.requests("northwind.example")).isEqualTo(1);

		// The address is known now, so there is nothing to look for.
		batches.prepare(email, List.of(job));
		assertThat(searchesWaiting()).isZero();
	}

	@Test
	void onlyOpenListingsTheCandidateMaySeeAreLookedUpAheadAndNotBehindALongQueue() throws Exception {
		UUID company = company("Northwind Labs", "https://northwind.example");
		UUID source = source(company);
		UUID open = job(company, source, "Backend Engineer", "Build APIs.");
		UUID closed = job(company, source, "Data Analyst", "Build reports.");
		jdbc.update("UPDATE jobs SET status = 'CLOSED' WHERE id = ?", closed);
		UUID someoneElses = job(company, source, "Private role", "Saved by someone else.");
		UUID other = jdbc.queryForObject("INSERT INTO users (email, email_verified_at) VALUES (?, now()) RETURNING id", UUID.class,
				"other-" + UUID.randomUUID() + "@example.com");
		jdbc.update("UPDATE jobs SET owner_user_id = ? WHERE id = ?", other, someoneElses);

		batches.prepare(email, List.of(closed, someoneElses, open, open, UUID.randomUUID()));

		assertThat(jdbc.queryForList("SELECT dedupe_key FROM background_tasks WHERE kind = 'CONTACT_DISCOVERY'", String.class))
				.containsExactly(open.toString());
		for (int i = 0; i < 10; i++) batches.prepare(email, List.of(job(company, source, "Role " + i, "Build APIs.")));
		assertThat(searchesWaiting()).isEqualTo(10);
		mockMvc.perform(post("/api/v1/outreach/prepare").with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("{\"jobIds\":[\"" + open + "\"]}")).andExpect(status().isUnauthorized());
	}

	private int searchesWaiting() {
		return jdbc.queryForObject("SELECT count(*) FROM background_tasks WHERE kind = 'CONTACT_DISCOVERY'", Integer.class);
	}

	@Test
	void aDraftRemovedDuringTheAddressSearchStaysRemovedWithItsCreditBack() {
		UUID company = company("Northwind Labs", "https://northwind.example");
		site.page("https://northwind.example/", "<p>Jobs: careers@northwind.example</p>");
		UUID job = job(company, source(company), "Backend Engineer", "Build APIs.");
		UUID id = batches.batch(email, new BatchRequest(List.of(job), "GAP_PROOF", false, false)).queued().getFirst().draftId();
		site.onRead(() -> {
			if (!drafts.list(email).isEmpty()) drafts.delete(email, id);
		});

		worker.drain();

		assertThat(drafts.list(email)).isEmpty();
		assertThat(credits.balance(owner).balance()).isEqualTo(15);
		assertThat(credits.balance(owner).held()).isZero();
	}

	@Test
	void aReferralRequestUsesConfirmedResultsAndTheListingsSkills() {
		UUID company = company("Northwind Labs", null);
		UUID job = job(company, source(company), "Backend Engineer", "Build APIs.");
		jdbc.update("UPDATE jobs SET analysis = '{\"requiredSkills\":[{\"value\":\"Java\"},{\"value\":\"Kafka\"}]}'::jsonb "
				+ "WHERE id = ?", job);

		OutreachResponses.Draft written = drafts.generate(email, new GenerateRequest(job, "REFERRAL_REQUEST", false, false));

		assertThat(written.generator()).isEqualTo("TEMPLATE");
		assertThat(written.status()).isEqualTo("READY");
		assertThat(written.style()).isNull();
		assertThat(written.subject()).isEqualTo("Referral request: Backend Engineer at Northwind Labs");
		assertThat(written.content()).startsWith("Hi [Name],\n\nI'm Asha Rao, a B.Tech graduate")
				.contains("- I work with Java and Kafka, which the listing asks for.", "- At Acme, I ",
						"\n\nThe listing: https://listings.example/" + job + "\n\nBest regards,\nAsha Rao");
		assertThat(REQUESTS).isEmpty();
		assertThat(credits.balance(owner).balance()).isEqualTo(15);
		assertThat(drafts.regenerate(email, written.id(), new RegenerateRequest(false, false)).version()).isEqualTo(2);

		String unconfirmed = "new-" + UUID.randomUUID() + "@example.com";
		account(unconfirmed, "{}");
		assertThatThrownBy(() -> drafts.generate(unconfirmed, new GenerateRequest(job, "REFERRAL_REQUEST", false, false)))
				.isInstanceOf(ApiException.class).hasMessageContaining("Confirm your resume details");
		assertThatThrownBy(() -> drafts.generate(email, new GenerateRequest(job, "REFERRAL_REQUEST", true, false)))
				.isInstanceOf(ApiException.class).hasMessageContaining("Confirm what may be shared");
	}

	@Test
	void anAiReferralRequestIsCheckedAndReplacedWhenItInventsSomething() {
		UUID company = company("Northwind Labs", null);
		UUID job = job(company, source(company), "Backend Engineer", "Build APIs.");
		String honest = """
				Subject: Referral for the Backend Engineer role

				[[GREETING]]

				I'm Asha Rao, a B.Tech graduate with 1 year of experience. I'm applying for the Backend Engineer role at \
				Northwind Labs, and I'd be grateful if you would consider referring me.

				At Acme, I shipped invoicing used by 200 customers, and I work with Java, Kafka and PostgreSQL every week. \
				I'd like to bring that to a team that builds services people depend on.

				I can send my CV and a short summary to paste into a form. If you'd rather not refer me, that's completely fine.

				Best regards,
				Asha Rao""";
		REPLY.set(honest);

		OutreachResponses.Draft written = drafts.generate(email, new GenerateRequest(job, "REFERRAL_REQUEST", true, true));

		assertThat(written.notice()).isNull();
		assertThat(written.generator()).isEqualTo("AI");
		assertThat(written.promptVersion()).isEqualTo("outreach-referral-v1");
		assertThat(written.subject()).isEqualTo("Referral for the Backend Engineer role");
		assertThat(written.content()).startsWith("Hi [Name],\n\nI'm Asha Rao")
				.endsWith("\n\nThe listing: https://listings.example/" + job + "\n\nBest regards,\nAsha Rao");
		assertThat(REQUESTS.getFirst()).doesNotContain(email, "https://listings.example");

		REPLY.set(honest.replace("If you'd rather", "As a fellow alumnus you may relate. If you'd rather"));
		OutreachResponses.Draft invented = drafts.generate(email, new GenerateRequest(job, "REFERRAL_REQUEST", true, true));

		assertThat(invented.generator()).isEqualTo("TEMPLATE");
		assertThat(invented.notice()).contains("claimed you know each other", "template");
		assertThat(invented.content()).doesNotContain("alumnus");
		assertThat(jdbc.queryForList("SELECT status FROM ai_usage ORDER BY created_at", String.class))
				.containsExactly("COMPLETED", "REJECTED");
	}

	@Test
	void withNoPublishedAddressTheCandidateAddsOneAndPaysThen() {
		UUID company = company("Quiet Co", null);
		UUID job = job(company, source(company), "Analyst", "Analyse things.");
		batches.batch(email, new BatchRequest(List.of(job), "FOUR_LINES", false, false));
		worker.drain();

		OutreachResponses.Draft waiting = drafts.list(email).getFirst();
		assertThat(waiting.status()).isEqualTo("NEEDS_USER");
		assertThat(waiting.group()).isEqualTo("NEEDS_YOU");
		assertThat(waiting.errorCode()).isEqualTo("NO_CONTACT");
		assertThat(waiting.notice()).contains("No published hiring address");
		assertThat(waiting.content()).startsWith("Hello Quiet Co team,");
		assertThat(waiting.recipient()).isNull();
		assertThat(credits.balance(owner).balance()).isEqualTo(15);
		assertThat(credits.balance(owner).held()).isZero();

		for (String unusable : List.of("not an address", "no-reply@quietco.example", "someone@mailinator.com")) {
			assertThatThrownBy(() -> emails.recipient(email, waiting.id(), new RecipientRequest(unusable, null)))
					.isInstanceOf(ApiException.class).extracting(e -> ((ApiException) e).status()).isEqualTo(400);
		}
		suppression.suppress("gone@quietco.example", SuppressionService.Reason.OPTED_OUT);
		assertThatThrownBy(() -> emails.recipient(email, waiting.id(), new RecipientRequest("gone@quietco.example", null)))
				.isInstanceOf(ApiException.class).extracting(e -> ((ApiException) e).status()).isEqualTo(409);

		OutreachResponses.Draft ready = emails.recipient(email, waiting.id(), new RecipientRequest(" Hiring@QuietCo.example ",
				"Meera Iyer"));

		assertThat(ready.status()).isEqualTo("READY");
		assertThat(ready.recipient().email()).isEqualTo("hiring@quietco.example");
		assertThat(ready.recipient().name()).isEqualTo("Meera Iyer");
		assertThat(ready.recipient().source()).isEqualTo("CANDIDATE");
		assertThat(ready.recipient().confidence()).isNull();
		assertThat(ready.footer()).contains("The applicant entered your address.");
		assertThat(ready.content()).startsWith("Hi Meera,\n");
		assertThat(credits.balance(owner).balance()).isEqualTo(14);
		// Changing the address of a ready draft costs nothing more, and the greeting follows the address.
		OutreachResponses.Draft changed = emails.recipient(email, waiting.id(),
				new RecipientRequest("talent@quietco.example", null));
		assertThat(changed.content()).startsWith("Hello Quiet Co team,\n");
		assertThat(credits.balance(owner).balance()).isEqualTo(14);
	}

	@Test
	void removingADraftBeforeItIsReadyHandsTheCreditBack() {
		UUID company = company("Quiet Co", null);
		var batch = batches.batch(email, new BatchRequest(List.of(job(company, source(company), "Analyst", "Analyse.")),
				"FOUR_LINES", false, false));
		assertThat(credits.balance(owner).held()).isEqualTo(1);

		drafts.delete(email, batch.queued().getFirst().draftId());
		worker.drain();

		assertThat(drafts.list(email)).isEmpty();
		assertThat(credits.balance(owner).held()).isZero();
		assertThat(credits.balance(owner).balance()).isEqualTo(15);
	}

	@Test
	void aDraftWhoseWorkStoppedFailsWithItsCreditBackAndCanBeRetried() {
		UUID company = company("Quiet Co", null);
		var batch = batches.batch(email, new BatchRequest(List.of(job(company, source(company), "Analyst", "Analyse.")),
				"STRAIGHT_PITCH", false, false));
		UUID id = batch.queued().getFirst().draftId();
		// The task ran out of attempts and the draft hasn't moved for an hour.
		jdbc.update("DELETE FROM background_tasks WHERE kind = ?", DraftBatchService.TASK);
		jdbc.update("UPDATE outreach_drafts SET status_changed_at = now() - interval '1 hour' WHERE id = ?", id);

		batches.sweep();

		OutreachResponses.Draft failed = drafts.list(email).getFirst();
		assertThat(failed.status()).isEqualTo("FAILED");
		assertThat(failed.errorCode()).isEqualTo("STALLED");
		assertThat(failed.notice()).contains("credit was handed back");
		assertThat(credits.balance(owner).held()).isZero();

		assertThat(emails.retry(email, id).status()).isEqualTo("QUEUED");
		assertThat(credits.balance(owner).held()).isEqualTo(1);
		worker.drain();
		assertThat(drafts.list(email).getFirst().status()).isEqualTo("NEEDS_USER");
		assertThat(credits.balance(owner).held()).isZero();
		assertThatThrownBy(() -> emails.retry(email, id)).isInstanceOf(ApiException.class);
	}

	@Test
	void rewritesAreFreeAFewTimesThenCostACredit() {
		UUID id = readyDraft();
		assertThat(credits.balance(owner).balance()).isEqualTo(14);

		for (int i = 0; i < 3; i++) emails.rewrite(email, id, new RewriteRequest(i == 0 ? "THREE_WINS" : null, false, false));
		OutreachResponses.Draft paid = emails.rewrite(email, id, new RewriteRequest(null, false, false));

		assertThat(paid.style()).isEqualTo("THREE_WINS");
		assertThat(paid.content().lines().filter(line -> line.startsWith("- "))).hasSize(3);
		assertThat(paid.freeRewritesLeft()).isZero();
		assertThat(paid.version()).isEqualTo(5);
		assertThat(credits.balance(owner).balance()).isEqualTo(13);
		jdbc.update("UPDATE credit_accounts SET balance = 0 WHERE user_id = ?", owner);
		assertThatThrownBy(() -> emails.rewrite(email, id, new RewriteRequest(null, false, false)))
				.isInstanceOf(ApiException.class).extracting(e -> ((ApiException) e).status()).isEqualTo(402);
	}

	@Test
	void onlyAReadyDraftCanBeMarkedSentAndAClosedOneStaysClosed() {
		UUID id = readyDraft();

		OutreachResponses.Draft sent = emails.markSent(email, id);

		assertThat(sent.status()).isEqualTo("SENT");
		assertThat(sent.group()).isEqualTo("SENT");
		assertThat(sent.sentVia()).isEqualTo("MANUAL");
		assertThat(sent.sentAt()).isNotNull();
		assertThat(sent.followUpFrom()).isAfter(sent.sentAt());
		assertThat(jdbc.queryForList("SELECT stage FROM applications WHERE user_id = ?", String.class, owner))
				.as("a sent application email is tracked").containsExactly("APPLIED");
		assertThatThrownBy(() -> emails.close(email, id)).isInstanceOf(ApiException.class);
		assertThatThrownBy(() -> emails.rewrite(email, id, new RewriteRequest(null, false, false)))
				.isInstanceOf(ApiException.class);
		String other = "other-" + email;
		account(other, FACTS);
		assertThatThrownBy(() -> emails.markSent(other, id)).isInstanceOf(ApiException.class)
				.extracting(e -> ((ApiException) e).status()).isEqualTo(404);
	}

	@Test
	void anOptOutTakesTheAddressOffUnsentDraftsAndErasureOffSentOnes() {
		UUID company = company("Northwind Labs", "https://northwind.example");
		site.page("https://northwind.example/", "<p>Jobs: careers@northwind.example</p>");
		UUID source = source(company);
		var batch = batches.batch(email, new BatchRequest(List.of(job(company, source, "Backend Engineer", "Build APIs."),
				job(company, source, "Data Engineer", "Build pipelines.")), "GAP_PROOF", false, false));
		worker.drain();
		UUID unsent = batch.queued().get(0).draftId();
		UUID sent = batch.queued().get(1).draftId();
		emails.markSent(email, sent);
		String hash = EmailHash.of("careers@northwind.example");

		suppression.suppressHash(hash, SuppressionService.Reason.OPTED_OUT, false);

		assertThat(draft(unsent)).satisfies(draft -> {
			assertThat(draft.status()).isEqualTo("NEEDS_USER");
			assertThat(draft.errorCode()).isEqualTo("RECIPIENT_OPTED_OUT");
			assertThat(draft.notice()).contains("asked not to get email through Lumio");
			assertThat(draft.recipient()).isNull();
			assertThat(draft.footer()).isNull();
		});
		assertThat(draft(sent).recipient().email()).isEqualTo("careers@northwind.example");

		suppression.suppressHash(hash, SuppressionService.Reason.OPTED_OUT, true);

		assertThat(draft(sent).recipient()).isNull();
		assertThat(draft(sent).status()).isEqualTo("SENT");
		assertThat(jdbc.queryForObject("SELECT count(*) FROM outreach_drafts WHERE recipient_hash = ?", Integer.class, hash))
				.isZero();
		// That draft was paid for when it was first ready: a new address costs nothing.
		int balance = credits.balance(owner).balance();
		emails.recipient(email, unsent, new RecipientRequest("talent@northwind.example", null));
		assertThat(draft(unsent).status()).isEqualTo("READY");
		assertThat(credits.balance(owner).balance()).isEqualTo(balance);
	}

	@Test
	void anAiDraftIsStreamedLiveCheckedAndRecordedWithItsCachedTokens() throws Exception {
		MvcResult stream = mockMvc.perform(get("/api/v1/outreach/stream").with(user(email)))
				.andExpect(request().asyncStarted()).andReturn();
		UUID company = company("Northwind Labs", "https://northwind.example");
		site.page("https://northwind.example/", "<p>Jobs: careers@northwind.example</p>");
		UUID source = source(company);
		UUID job = job(company, source, "Backend Engineer", "Build APIs.");
		jdbc.update("UPDATE jobs SET analysis = '{\"requiredSkills\":[{\"value\":\"Java\"},{\"value\":\"Kafka\"}]}'::jsonb "
				+ "WHERE id = ?", job);

		batches.batch(email, new BatchRequest(List.of(job), "GAP_PROOF", true, true));
		worker.drain();

		OutreachResponses.Draft draft = drafts.list(email).getFirst();
		assertThat(draft.status()).isEqualTo("READY");
		assertThat(draft.generator()).isEqualTo("AI");
		assertThat(draft.subject()).isEqualTo("Java and Kafka for your Backend Engineer role");
		assertThat(draft.content()).startsWith("Hello Northwind Labs team,").contains("At Acme, I shipped invoicing");
		assertThat(jdbc.queryForObject("SELECT cached_input_tokens FROM ai_usage WHERE status = 'COMPLETED'", Integer.class))
				.isEqualTo(128);
		assertThat(REQUESTS.getFirst()).contains("\"stream\":true").doesNotContain(email);
		String prompt = new JsonMapper().readTree(REQUESTS.getFirst()).path("messages").path(1).path("content").asString();
		// The candidate comes first (the same for every listing), the listing last.
		assertThat(prompt).startsWith("CANDIDATE\nName: Asha Rao")
				.contains("\nJOB\nTitle: Backend Engineer\nCompany: Northwind Labs\n"
						+ "Skills the listing asks for that the candidate has: Java, Kafka\n");
		assertThat(prompt.indexOf("WINS")).isLessThan(prompt.indexOf("\nJOB\n"));
		String events = stream.getResponse().getContentAsString();
		assertThat(events).contains("event:delta", "event:draft", "\"status\":\"FINDING_CONTACT\"", "\"status\":\"READY\"",
				"Hello Northwind Labs team,");
	}

	@Test
	void anAiDraftThatFailsTheFactCheckTwiceIsReplacedByTheTemplate() {
		REPLY.set(GROUNDED.replace("PostgreSQL, Docker", "Kubernetes, Docker"));
		UUID company = company("Northwind Labs", "https://northwind.example");
		site.page("https://northwind.example/", "<p>Jobs: careers@northwind.example</p>");

		batches.batch(email, new BatchRequest(List.of(job(company, source(company), "Backend Engineer", "Build APIs.")),
				"GAP_PROOF", true, true));
		worker.drain();

		OutreachResponses.Draft draft = drafts.list(email).getFirst();
		assertThat(draft.generator()).isEqualTo("TEMPLATE");
		assertThat(draft.notice()).contains("didn't pass Lumio's fact check", "skill you haven't confirmed");
		assertThat(draft.content()).doesNotContain("Kubernetes");
		assertThat(REQUESTS).hasSize(2);
		assertThat(REQUESTS.get(1)).contains("YOUR LAST DRAFT WAS REJECTED");
		assertThat(jdbc.queryForList("SELECT status FROM ai_usage", String.class)).containsExactly("REJECTED", "REJECTED");
		// The instructions are the same on every call, so the provider can reuse its cache of them.
		assertThat(system(REQUESTS.get(0))).isEqualTo(system(REQUESTS.get(1)));
	}

	@Test
	void theApiQueuesDraftsAndOffersTheStyles() throws Exception {
		UUID company = company("Quiet Co", null);
		UUID job = job(company, source(company), "Analyst", "Analyse.");

		mockMvc.perform(post("/api/v1/outreach/batches").with(user(email)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("{\"jobIds\":[\"" + job + "\"],\"style\":\"FIELD_NOTE\",\"useAi\":false,\"consent\":false}"))
				.andExpect(status().isAccepted()).andExpect(jsonPath("$.queued[0].jobId").value(job.toString()));
		mockMvc.perform(get("/api/v1/outreach/style").with(user(email))).andExpect(status().isOk())
				.andExpect(jsonPath("$.chosen").value("FIELD_NOTE")).andExpect(jsonPath("$.styles.length()").value(5))
				.andExpect(jsonPath("$.styles[4].label").value("Four lines"));
		mockMvc.perform(post("/api/v1/outreach/batches").with(user(email)).contentType(MediaType.APPLICATION_JSON)
				.content("{\"jobIds\":[\"" + job + "\"],\"style\":\"FIELD_NOTE\"}")).andExpect(status().isForbidden());
		mockMvc.perform(get("/api/v1/outreach/stream")).andExpect(status().isUnauthorized());

		// Apply Jobs learns which listings already have an email; nobody else's are listed.
		mockMvc.perform(get("/api/v1/outreach/drafted-jobs").with(user(email))).andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].jobId").value(job.toString()))
				.andExpect(jsonPath("$[0].draftId").isNotEmpty()).andExpect(jsonPath("$[0].status").isNotEmpty());
		String stranger = "stranger-" + UUID.randomUUID() + "@example.com";
		account(stranger, "{}");
		mockMvc.perform(get("/api/v1/outreach/drafted-jobs").with(user(stranger))).andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(0));
		mockMvc.perform(get("/api/v1/outreach/drafted-jobs")).andExpect(status().isUnauthorized());
	}

	@Test
	void withGmailSendingSwitchedOffNothingCanBeSentFromLumio() throws Exception {
		UUID id = readyDraft();

		mockMvc.perform(get("/api/v1/gmail").with(user(email))).andExpect(status().isOk())
				.andExpect(jsonPath("$.available").value(false)).andExpect(jsonPath("$.connected").value(false));
		mockMvc.perform(post("/api/v1/gmail/connect").with(user(email)).with(csrf()))
				.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("GMAIL_UNAVAILABLE"));
		mockMvc.perform(post("/api/v1/outreach/sends").with(user(email)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
						.content("{\"draftIds\":[\"" + id + "\"]}"))
				.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("GMAIL_UNAVAILABLE"));
		mockMvc.perform(get("/api/v1/outreach/sends").with(user(email)))
				.andExpect(jsonPath("$.gmail").value("OFF")).andExpect(jsonPath("$.queued").value(0));
		mockMvc.perform(get("/api/v1/gmail")).andExpect(status().isUnauthorized());
		assertThat(draft(id).status()).isEqualTo("READY");
	}

	private UUID readyDraft() {
		UUID company = company("Northwind Labs", "https://northwind.example");
		site.page("https://northwind.example/", "<p>Jobs: careers@northwind.example</p>");
		var batch = batches.batch(email, new BatchRequest(List.of(job(company, source(company), "Backend Engineer",
				"Build APIs.")), "GAP_PROOF", false, false));
		worker.drain();
		UUID id = batch.queued().getFirst().draftId();
		assertThat(draft(id).status()).isEqualTo("READY");
		return id;
	}

	private OutreachResponses.Draft draft(UUID id) {
		return drafts.list(email).stream().filter(d -> d.id().equals(id)).findFirst().orElseThrow();
	}

	private static String system(String request) {
		return new JsonMapper().readTree(request).path("messages").path(0).path("content").asString();
	}

	private UUID account(String address, String facts) {
		UUID id = jdbc.queryForObject("INSERT INTO users (email, email_verified_at) VALUES (?, now()) RETURNING id", UUID.class,
				address);
		jdbc.update("INSERT INTO candidate_profiles (user_id, full_name, degree, graduation_year, verified_resume_facts) "
				+ "VALUES (?, 'Asha Rao', 'B.Tech', 2022, ?::jsonb)", id, facts);
		return id;
	}

	private UUID company(String name, String website) {
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO companies (id, name, normalized_name, website) VALUES (?, ?, ?, ?)", id, name,
				name.toLowerCase(Locale.ROOT) + " " + id, website);
		return id;
	}

	private UUID source(UUID company) {
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO job_sources (id, company_id, provider, board_id, enabled) VALUES (?, ?, 'LEVER', ?, false)",
				id, company, "it-" + id);
		return id;
	}

	private UUID job(UUID company, UUID source, String title, String description) {
		UUID id = UUID.randomUUID();
		jdbc.update("""
				INSERT INTO jobs (id, company_id, source_id, external_id, title, description, apply_url, source_url,
				    normalized_title, normalized_company, normalized_location, normalized_description)
				VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'it', '', ?)
				""", id, company, source, id.toString(), title, description, "https://listings.example/" + id,
				"https://listings.example/" + id, title.toLowerCase(Locale.ROOT), description.toLowerCase(Locale.ROOT));
		return id;
	}

	/** Answers like Groq: streamed chunks when asked to stream, JSON otherwise. A null reply is a server error. */
	private static HttpServer start() {
		try {
			HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
			server.createContext("/", exchange -> {
				String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
				REQUESTS.add(body);
				String content = REPLY.get();
				var mapper = new JsonMapper();
				StringBuilder events = new StringBuilder();
				if (content != null) {
					int third = content.length() / 3;
					for (String piece : List.of(content.substring(0, third), content.substring(third, 2 * third),
							content.substring(2 * third))) {
						var chunk = mapper.createObjectNode();
						chunk.putArray("choices").addObject().putObject("delta").put("content", piece);
						events.append("data: ").append(mapper.writeValueAsString(chunk)).append("\n\n");
					}
					var usage = mapper.createObjectNode();
					usage.putArray("choices");
					usage.putObject("usage").put("prompt_tokens", 900).put("completion_tokens", 200)
							.putObject("prompt_tokens_details").put("cached_tokens", 128);
					events.append("data: ").append(mapper.writeValueAsString(usage)).append("\n\ndata: [DONE]\n\n");
				}
				byte[] reply = events.toString().getBytes(StandardCharsets.UTF_8);
				exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
				exchange.sendResponseHeaders(content == null ? 500 : 200, reply.length == 0 ? -1 : reply.length);
				try (var out = exchange.getResponseBody()) {
					out.write(reply);
				}
			});
			server.start();
			return server;
		}
		catch (IOException exception) {
			throw new UncheckedIOException(exception);
		}
	}

	@TestConfiguration
	static class Fakes {

		@Bean
		@Primary
		FakeSite fakeSite() {
			return new FakeSite();
		}

		@Bean
		@Primary
		MailDomainChecker everyDomainTakesMail() {
			return domain -> Boolean.TRUE;
		}
	}

	/** Employer pages by address; anything else is a 404. Counts what was read, by host. */
	static final class FakeSite implements SiteReader {

		private final Map<String, String> pages = new ConcurrentHashMap<>();
		private final List<String> requested = new CopyOnWriteArrayList<>();
		private volatile Runnable onRead = () -> { };

		/** Runs while a page is being read. */
		void onRead(Runnable action) {
			onRead = action;
		}

		void page(String url, String html) {
			pages.put(url, "<html><body>" + html + "</body></html>");
		}

		void clear() {
			pages.clear();
			requested.clear();
			onRead = () -> { };
		}

		long requests(String host) {
			return requested.stream().filter(url -> List.of(host, "www." + host).contains(URI.create(url).getHost())).count();
		}

		@Override
		public Page read(URI uri) {
			requested.add(uri.toString());
			onRead.run();
			String html = pages.get(uri.toString());
			return html == null ? Page.failed(uri, "HTTP_404") : new Page(uri, html, null);
		}
	}
}
