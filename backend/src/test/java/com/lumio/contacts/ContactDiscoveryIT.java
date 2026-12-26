package com.lumio.contacts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.lumio.jobs.domain.JobSourceType;
import com.lumio.jobs.infrastructure.BoardWebsiteReader;
import com.lumio.common.error.ApiException;
import com.lumio.common.events.MatchesRefreshed;
import com.lumio.common.privacy.EmailHash;
import com.lumio.common.tasks.TaskQueue;
import com.lumio.common.tasks.TaskWorker;
import com.lumio.company.api.PublicHiringContactService;
import com.lumio.contacts.api.ContactDiscoveryService;
import com.lumio.contacts.api.ContactPrefetchService;
import com.lumio.contacts.api.ContactDiscoveryService.Discovery;
import com.lumio.contacts.api.ContactDiscoveryService.Outcome;
import com.lumio.contacts.api.ContactDiscoveryService.Step;
import com.lumio.contacts.api.ContactDiscoveryService.Trigger;
import com.lumio.contacts.domain.EmailFinder;
import com.lumio.contacts.domain.MailDomainChecker;
import com.lumio.contacts.domain.OptOutTokens;
import com.lumio.contacts.domain.SiteReader;

/**
 * The contact finder end to end against PostgreSQL, with the employer sites and DNS replaced by fakes. Every
 * employer, address and site here is made up, on reserved .example domains.
 */
@SpringBootTest(properties = {"lumio.admin-emails=operator@example.com",
		"lumio.contacts.opt-out-secret=contact-discovery-it-secret-0123456789abcdef", "lumio.contacts.finder.enabled=true",
		"lumio.contacts.prefetch.top=3"})
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Testcontainers
@Import(ContactDiscoveryIT.Fakes.class)
class ContactDiscoveryIT {

	@Container
	@ServiceConnection
	static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:18");

	@MockitoBean
	private JavaMailSender mailSender;
	/** Boards are read over the network, so what they say is set here. */
	@MockitoBean
	private BoardWebsiteReader boardPages;

	@Autowired private ContactDiscoveryService discovery;
	@Autowired private ContactPrefetchService prefetch;
	@Autowired private ApplicationEventPublisher events;
	@Autowired private PublicHiringContactService operatorContacts;
	@Autowired private OptOutTokens tokens;
	@Autowired private TaskQueue queue;
	@Autowired private TaskWorker worker;
	@Autowired private JdbcTemplate jdbc;
	@Autowired private MockMvc mockMvc;
	@Autowired private FakeSite site;
	@Autowired private FakeMail mail;
	@Autowired private FakeFinder finder;

	@Test
	void aNamedRecruiterInTheListingEndsTheSearchWithoutReadingTheSite() {
		UUID company = company("Northwind Labs", "https://www.northwind.example");
		UUID job = job(company, publicSource(company, null), "Backend Engineer", """
				Northwind Labs builds routing software for delivery fleets.
				Requirements
				- Java and SQL
				Questions about the role? Write to Asha Rao, Talent Partner, at asha.rao@northwind.example.
				""", null);

		Discovery result = discovery.discover(job, Trigger.ADMIN);

		assertThat(result.outcome()).isEqualTo(Outcome.FOUND);
		assertThat(result.domain()).isEqualTo("northwind.example");
		assertThat(result.domainSource()).isEqualTo("WEBSITE");
		assertThat(result.best()).satisfies(best -> {
			assertThat(best.email()).isEqualTo("asha.rao@northwind.example");
			assertThat(best.name()).isEqualTo("Asha Rao");
			assertThat(best.role()).isEqualTo("Talent Partner");
			assertThat(best.type()).isEqualTo("RECRUITER");
			assertThat(best.source()).isEqualTo("JOB_POSTING");
			assertThat(best.sourceUrl()).isEqualTo(listingUrl(job));
			assertThat(best.badges()).containsExactly("PUBLISHED_BY_EMPLOYER");
			assertThat(best.flags()).isEmpty();
			assertThat(best.confidence()).isEqualTo(0.90);
			assertThat(best.fromThisListing()).isTrue();
		});
		assertThat(result.steps()).extracting(Step::step, Step::status).containsExactly(tuple("DOMAIN", "FOUND"),
				tuple("CACHE", "NONE"), tuple("JOB_POST", "FOUND"), tuple("COMPANY_SITE", "SKIPPED"), tuple("FINDER", "SKIPPED"),
				tuple("CHECKS", "DONE"), tuple("CHOICE", "FOUND"));
		assertThat(finder.asked).doesNotContain("northwind.example");
		assertThat(site.requests("northwind.example")).isZero();
		// The stored trace holds counts and reasons, never an address.
		String steps = jdbc.queryForObject("SELECT steps::text FROM contact_discovery_runs WHERE id = ?", String.class,
				result.runId());
		assertThat(steps).contains("JOB_POST").doesNotContain("@");
		assertThat(jdbc.queryForObject("SELECT domain || ' ' || domain_source FROM companies WHERE id = ?", String.class,
				company)).isEqualTo("northwind.example WEBSITE");
	}

	@Test
	void readsTheEmployersSiteOnceAndReusesWhatItFound() {
		UUID company = company("Brightpath Analytics", null);
		UUID source = publicSource(company, "https://careers.brightpath.example/open-roles");
		site.page("https://brightpath.example/", "<a href='/join'>Join us</a>");
		site.page("https://brightpath.example/join", "<p>We hire twice a year. Send your CV to jobs@brightpath.example.</p>");
		UUID first = job(company, source, "Frontend Developer", "Build dashboards.\nRequirements\n- React", null);
		UUID second = job(company, source, "Design Engineer", "Build components.\nRequirements\n- CSS", null);

		Discovery one = discovery.discover(first, Trigger.ADMIN);

		assertThat(one.outcome()).isEqualTo(Outcome.GENERIC);
		assertThat(one.domain()).isEqualTo("brightpath.example");
		assertThat(one.domainSource()).isEqualTo("CAREERS_PAGE");
		assertThat(one.best()).satisfies(best -> {
			assertThat(best.email()).isEqualTo("jobs@brightpath.example");
			assertThat(best.type()).isEqualTo("GENERIC_INBOX");
			assertThat(best.source()).isEqualTo("COMPANY_SITE");
			assertThat(best.sourceUrl()).isEqualTo("https://brightpath.example/join");
			assertThat(best.badges()).containsExactly("PUBLISHED_BY_EMPLOYER", "GENERIC_INBOX");
			assertThat(best.confidence()).isEqualTo(0.80);
			assertThat(best.fromThisListing()).isFalse();
		});
		assertThat(step(one, "COMPANY_SITE")).satisfies(step -> {
			assertThat(step.status()).isEqualTo("FOUND");
			assertThat(step.count()).isEqualTo(1);
		});
		assertThat(site.requests("brightpath.example")).isEqualTo(2);

		Discovery two = discovery.discover(second, Trigger.ADMIN);

		assertThat(two.outcome()).isEqualTo(Outcome.GENERIC);
		assertThat(two.best().email()).isEqualTo("jobs@brightpath.example");
		assertThat(step(two, "CACHE").status()).isEqualTo("FOUND");
		assertThat(step(two, "COMPANY_SITE").status()).isEqualTo("SKIPPED");
		assertThat(step(two, "COMPANY_SITE").detail()).startsWith("Read today");
		assertThat(site.requests("brightpath.example")).isEqualTo(2);
		assertThat(jdbc.queryForObject("SELECT outcome || ' ' || pages_read FROM contact_site_checks WHERE company_id = ?",
				String.class, company)).isEqualTo("FOUND 2");
	}

	@Test
	void listingsOfOneEmployerFoundAtTheSameTimeReadItsSiteOnce() throws Exception {
		UUID company = company("Parallel Works", "https://parallel.example");
		UUID source = publicSource(company, null);
		site.page("https://parallel.example/", "<a href='/careers'>Careers</a>");
		site.page("https://parallel.example/careers", "<p>Apply: careers@parallel.example</p>");
		site.slow("parallel.example", 150);
		List<UUID> jobs = new ArrayList<>();
		for (int i = 0; i < 4; i++) jobs.add(job(company, source, "Engineer " + i, "Build things.", null));

		ExecutorService pool = Executors.newFixedThreadPool(4);
		try {
			List<Future<Discovery>> runs = jobs.stream().map(job -> pool.submit(() -> discovery.discover(job, Trigger.TASK)))
					.toList();
			for (Future<Discovery> run : runs) {
				assertThat(run.get(30, TimeUnit.SECONDS).best().email()).isEqualTo("careers@parallel.example");
			}
		}
		finally {
			pool.shutdownNow();
		}

		assertThat(site.requests("https://parallel.example/")).isEqualTo(1);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM company_contacts WHERE company_id = ? AND source = 'COMPANY_SITE'",
				Integer.class, company)).isEqualTo(1);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM contact_discovery_runs WHERE company_id = ?", Integer.class,
				company)).isEqualTo(4);
	}

	@Test
	void withNothingPublishedTheCandidateIsAskedAndTheEmptySiteIsNotReadAgainSoon() {
		UUID company = company("Quillstone Studio", "https://quillstone.example");
		site.page("https://quillstone.example/", "<p>Design for clinics.</p>");
		UUID job = job(company, publicSource(company, null), "Product Designer", "Design booking flows.", null);

		Discovery first = discovery.discover(job, Trigger.ADMIN);

		assertThat(first.outcome()).isEqualTo(Outcome.NEEDS_USER);
		assertThat(first.best()).isNull();
		assertThat(step(first, "COMPANY_SITE").status()).isEqualTo("NONE");
		// The home page, then the usual contact and careers paths, which don't exist.
		assertThat(site.requests("quillstone.example")).isEqualTo(3);

		Discovery second = discovery.discover(job, Trigger.ADMIN);

		assertThat(second.outcome()).isEqualTo(Outcome.NEEDS_USER);
		assertThat(step(second, "COMPANY_SITE").status()).isEqualTo("SKIPPED");
		assertThat(site.requests("quillstone.example")).isEqualTo(3);
		assertThat(jdbc.queryForObject("SELECT outcome FROM contact_site_checks WHERE company_id = ?", String.class, company))
				.isEqualTo("NONE");
	}

	@Test
	void checksMailDomainsAndFlagsAddressesOffTheEmployersDomain() {
		UUID company = company("Hirefast Labs", "https://hirefast.example");
		mail.noMail.add("deadmail.example");
		mail.unknown.add("hirefast.example");
		UUID job = job(company, publicSource(company, null), "Support Engineer", """
				Send CVs to hr@deadmail.example, recruit@mailinator.com or talent@hirefast.example.
				Our staffing partner also accepts applications at jobs@staffingpartner.example.
				""", null);

		Discovery result = discovery.discover(job, Trigger.ADMIN);

		assertThat(result.outcome()).isEqualTo(Outcome.GENERIC);
		assertThat(result.best()).satisfies(best -> {
			assertThat(best.email()).isEqualTo("talent@hirefast.example");
			assertThat(best.flags()).containsExactly("MAIL_UNCHECKED");
			assertThat(best.confidence()).isEqualTo(0.80);
		});
		assertThat(result.others()).singleElement().satisfies(other -> {
			assertThat(other.email()).isEqualTo("jobs@staffingpartner.example");
			assertThat(other.flags()).containsExactly("DIFFERENT_DOMAIN");
			assertThat(other.confidence()).isEqualTo(0.70);
		});
		assertThat(step(result, "JOB_POST").detail()).contains("2 left out by the checks");
		assertThat(step(result, "CHECKS").detail()).contains("1 address on a domain with no mail server left out")
				.contains("1 throwaway left out").contains("1 couldn't be checked");
		// Throwaway domains are never looked up; nothing is stored for the addresses left out.
		assertThat(mail.lookups).doesNotContain("mailinator.com").contains("deadmail.example");
		assertThat(jdbc.queryForObject("SELECT disposable FROM email_domains WHERE domain = 'mailinator.com'", Boolean.class))
				.isTrue();
		assertThat(jdbc.queryForList("SELECT email FROM company_contacts WHERE job_id = ? ORDER BY email", String.class, job))
				.containsExactly("jobs@staffingpartner.example", "talent@hirefast.example");
	}

	@Test
	void anOptedOutAddressIsDeletedAndNeverFoundAgain() throws Exception {
		UUID company = company("Optout Co", "https://optout.example");
		operatorContacts.create(new PublicHiringContactService.NewContact("Optout Co", "Lena Park", "Recruiter",
				"Lena.Park@optout.example", null, "https://optout.example/team", "Listed on the team page.",
				new BigDecimal("0.9"), true));
		UUID job = job(company, publicSource(company, null), "Mobile Developer", """
				Apply: careers@optout.example
				Questions: Lena Park, Recruiter, lena.park@optout.example
				""", null);
		assertThat(discovery.discover(job, Trigger.ADMIN).best().email()).isEqualTo("lena.park@optout.example");
		String hash = EmailHash.of("lena.park@optout.example");
		String token = tokens.issue(hash);

		mockMvc.perform(get("/api/v1/opt-out").param("t", token)).andExpect(status().isOk())
				.andExpect(jsonPath("$.valid").value(true)).andExpect(jsonPath("$.suppressed").value(false));
		mockMvc.perform(json(post("/api/v1/opt-out"), "{\"token\":\"" + token + "\"}")).andExpect(status().isForbidden());
		mockMvc.perform(json(post("/api/v1/opt-out").with(csrf()), "{\"token\":\"o1.nope\"}"))
				.andExpect(status().isBadRequest());
		// Two discovered rows (from the listing and the team's record) and the team's record itself.
		mockMvc.perform(json(post("/api/v1/opt-out").with(csrf()), "{\"token\":\"" + token + "\",\"deleteData\":true}"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.suppressed").value(true))
				.andExpect(jsonPath("$.deleted").value(3));
		mockMvc.perform(get("/api/v1/opt-out").param("t", token)).andExpect(jsonPath("$.suppressed").value(true));

		assertThat(jdbc.queryForObject("SELECT reason FROM suppression_list WHERE email_hash = ?", String.class, hash))
				.isEqualTo("OPTED_OUT");
		assertThat(jdbc.queryForObject("SELECT count(*) FROM company_contacts WHERE email_hash = ?", Integer.class, hash)).isZero();
		assertThat(jdbc.queryForObject("SELECT count(*) FROM public_hiring_contacts WHERE lower(public_email) = ?",
				Integer.class, "lena.park@optout.example")).isZero();

		Discovery after = discovery.discover(job, Trigger.ADMIN);

		assertThat(after.best().email()).isEqualTo("careers@optout.example");
		assertThat(after.others()).isEmpty();
		assertThat(step(after, "CHECKS").detail()).contains("1 opted out and left out");
		assertThat(jdbc.queryForObject("SELECT count(*) FROM company_contacts WHERE email_hash = ?", Integer.class, hash)).isZero();
		assertThatThrownBy(() -> operatorContacts.create(new PublicHiringContactService.NewContact("Optout Co", "Lena Park",
				"Recruiter", "lena.park@optout.example", null, "https://optout.example/team", "Listed again.",
				new BigDecimal("0.9"), true))).isInstanceOf(ApiException.class);
	}

	@Test
	void aContactTheTeamCheckedIsOfferedAndRemovingItSuppressesTheAddress() {
		UUID company = company("Checked Co", null);
		UUID record = operatorContacts.create(new PublicHiringContactService.NewContact("Checked Co", "Meera Nair",
				"Engineering Manager", "meera.n@checked.example", null, "https://checked.example/about",
				"Named on the about page.", new BigDecimal("0.85"), true));
		UUID job = job(company, publicSource(company, null), "QA Engineer", "Test our apps.", null);

		Discovery result = discovery.discover(job, Trigger.ADMIN);

		assertThat(result.outcome()).isEqualTo(Outcome.FOUND);
		assertThat(result.best()).satisfies(best -> {
			assertThat(best.email()).isEqualTo("meera.n@checked.example");
			assertThat(best.source()).isEqualTo("OPERATOR");
			assertThat(best.type()).isEqualTo("HIRING_MANAGER");
			assertThat(best.verification()).isEqualTo("OPERATOR_CHECKED");
			assertThat(best.badges()).containsExactly("CHECKED_BY_LUMIO");
			assertThat(best.confidence()).isEqualTo(0.85);
		});
		assertThat(step(result, "COMPANY_SITE").status()).isEqualTo("SKIPPED");

		UUID reporter = account("reporter-" + UUID.randomUUID() + "@example.com");
		operatorContacts.report(reporter, record, "REMOVAL", "Please remove");
		UUID report = operatorContacts.openReports().stream().filter(open -> record.equals(open.contactId())).findFirst()
				.orElseThrow().id();
		operatorContacts.resolve(report, true);

		String hash = EmailHash.of("meera.n@checked.example");
		assertThat(jdbc.queryForObject("SELECT reason FROM suppression_list WHERE email_hash = ?", String.class, hash))
				.isEqualTo("REMOVAL");
		assertThat(jdbc.queryForObject("SELECT count(*) FROM company_contacts WHERE email_hash = ?", Integer.class, hash)).isZero();
		Discovery again = discovery.discover(job, Trigger.ADMIN);
		assertThat(again.outcome()).isEqualTo(Outcome.NEEDS_USER);
		assertThat(step(again, "COMPANY_SITE").detail()).isEqualTo("The employer's domain isn't known.");
	}

	@Test
	void addressesInAPrivateListingStayWithItsOwner() {
		UUID owner = account("private-owner-" + UUID.randomUUID() + "@example.com");
		UUID company = company("Hidden Startup", null);
		UUID mine = job(company, privateSource(company, owner), "Platform Engineer",
				"Send your CV to dev.lead@hiddenstartup.example", owner);
		UUID theirs = job(company, publicSource(company, null), "Data Engineer", "Build pipelines.", null);

		Discovery own = discovery.discover(mine, Trigger.ADMIN);

		assertThat(own.outcome()).isEqualTo(Outcome.FOUND);
		assertThat(own.best().email()).isEqualTo("dev.lead@hiddenstartup.example");
		assertThat(jdbc.queryForObject("SELECT owner_user_id FROM company_contacts WHERE job_id = ?", UUID.class, mine))
				.isEqualTo(owner);
		// A private listing never teaches Lumio the employer's domain, and the site is not read for it.
		assertThat(own.domain()).isNull();
		assertThat(jdbc.queryForObject("SELECT domain FROM companies WHERE id = ?", String.class, company)).isNull();

		Discovery other = discovery.discover(theirs, Trigger.ADMIN);

		assertThat(other.outcome()).isEqualTo(Outcome.NEEDS_USER);
		assertThat(other.best()).isNull();
		assertThat(site.requests("hiddenstartup.example")).isZero();
		// Deleting the listing deletes what was found in it.
		jdbc.update("DELETE FROM jobs WHERE id = ?", mine);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM company_contacts WHERE company_id = ?", Integer.class, company))
				.isZero();
	}

	@Test
	void theBackgroundTaskFindsContactsOncePerWaitingListing() {
		UUID company = company("Queue Co", "https://queue.example");
		UUID job = job(company, publicSource(company, null), "Analyst", "Apply at careers@queue.example", null);

		assertThat(discovery.enqueue(job)).isTrue();
		assertThat(discovery.enqueue(job)).isFalse();
		// A listing deleted before its turn is skipped, not retried.
		assertThat(discovery.enqueue(UUID.randomUUID())).isTrue();
		worker.drain();

		assertThat(queue.outstanding(ContactDiscoveryService.TASK)).isZero();
		assertThat(jdbc.queryForObject("SELECT count(*) FROM background_tasks WHERE kind = ? AND last_error IS NOT NULL",
				Integer.class, ContactDiscoveryService.TASK)).isZero();
		assertThat(jdbc.queryForList("SELECT trigger || ' ' || outcome FROM contact_discovery_runs WHERE job_id = ?",
				String.class, job)).containsExactly("TASK GENERIC");
	}

	@Test
	void theBestMatchesAreSearchedAheadOfTimeOnlyWhereNoAddressIsKnown() {
		UUID owner = account("prefetch-" + UUID.randomUUID() + "@example.com");
		UUID known = company("Known Co", "https://known.example");
		UUID knownJob = job(known, publicSource(known, null), "Analyst", "Apply at careers@known.example", null);
		assertThat(discovery.discover(knownJob, Trigger.ADMIN).outcome()).isEqualTo(Outcome.GENERIC);
		UUID fresh = company("Fresh Co", "https://fresh.example");
		UUID freshJob = job(fresh, publicSource(fresh, null), "Engineer", "Questions? Write to hiring@fresh.example.", null);
		UUID searched = company("Searched Co", "https://searched.example");
		UUID searchedJob = job(searched, publicSource(searched, null), "Analyst", "Nothing to write to.", null);
		jdbc.update("INSERT INTO contact_discovery_runs (company_id, job_id, trigger, outcome, steps, duration_ms) "
				+ "VALUES (?, ?, 'TASK', 'NEEDS_USER', '[]', 1)", searched, searchedJob);
		UUID hiddenCompany = company("Hidden Co", "https://hidden.example");
		UUID hiddenJob = job(hiddenCompany, publicSource(hiddenCompany, null), "Engineer", "Mail jobs@hidden.example", null);
		UUID lower = company("Lower Co", "https://lower.example");
		UUID lowerJob = job(lower, publicSource(lower, null), "Engineer", "Mail jobs@lower.example", null);
		match(owner, knownJob, 90);
		match(owner, hiddenJob, 85);
		match(owner, freshJob, 80);
		match(owner, searchedJob, 70);
		match(owner, lowerJob, 40);
		jdbc.update("INSERT INTO hidden_jobs (user_id, job_id) VALUES (?, ?)", owner, hiddenJob);

		// The best three open, unhidden matches: one employer already has an address and one listing was just searched.
		assertThat(prefetch.prefetch(owner)).isEqualTo(1);
		worker.drain();

		assertThat(jdbc.queryForList("SELECT trigger || ' ' || outcome FROM contact_discovery_runs WHERE job_id = ?",
				String.class, freshJob)).containsExactly("PREFETCH GENERIC");
		assertThat(jdbc.queryForObject("SELECT count(*) FROM contact_discovery_runs WHERE job_id IN (?, ?, ?)", Integer.class,
				hiddenJob, lowerJob, searchedJob)).isEqualTo(1);
		assertThat(jdbc.queryForList("SELECT DISTINCT company_id FROM company_contact_presence WHERE company_id IN (?, ?, ?)",
				UUID.class, known, fresh, searched)).containsExactlyInAnyOrder(known, fresh);
		// Searched now: nothing is queued again.
		assertThat(prefetch.prefetch(owner)).isZero();

		// An opted-out address no longer counts.
		jdbc.update("INSERT INTO suppression_list (email_hash, reason) VALUES (?, 'OPTED_OUT')",
				EmailHash.of("hiring@fresh.example"));
		assertThat(jdbc.queryForObject("SELECT count(*) FROM company_contact_presence WHERE company_id = ?", Integer.class,
				fresh)).isZero();

		// A refresh asks for one prefetch per candidate, however often it happens.
		events.publishEvent(new MatchesRefreshed(owner));
		events.publishEvent(new MatchesRefreshed(owner));
		assertThat(jdbc.queryForObject("SELECT count(*) FROM background_tasks WHERE kind = ? AND dedupe_key = ?",
				Integer.class, ContactPrefetchService.TASK, owner.toString())).isEqualTo(1);
		worker.drain();
		assertThat(queue.outstanding(ContactPrefetchService.TASK)).isZero();
	}

	@Test
	void theWebsiteIsReadFromTheEmployersOwnBoardAndKept() {
		UUID company = company("Boardlight", null);
		UUID source = publicSource(company, null);
		jdbc.update("UPDATE job_sources SET enabled = true, policy_status = 'APPROVED' WHERE id = ?", source);
		when(boardPages.read(JobSourceType.LEVER, "it-" + source)).thenReturn(Optional.of("https://www.boardlight.example"));
		site.page("https://www.boardlight.example/", "<p>Write to <a href=\"mailto:careers@boardlight.example\">us</a></p>");
		site.page("https://boardlight.example/", "<p>Write to <a href=\"mailto:careers@boardlight.example\">us</a></p>");
		UUID job = job(company, source, "Engineer", "Nothing to write to.", null);

		Discovery found = discovery.discover(job, Trigger.ADMIN);

		assertThat(found.domain()).isEqualTo("boardlight.example");
		assertThat(found.best().email()).isEqualTo("careers@boardlight.example");
		discovery.discover(job, Trigger.ADMIN);
		verify(boardPages, times(1)).read(JobSourceType.LEVER, "it-" + source);

		// A board that isn't approved is never read.
		UUID quiet = company("Quiet Board", null);
		UUID pending = publicSource(quiet, null);
		assertThat(discovery.discover(job(quiet, pending, "Engineer", "Nothing here.", null), Trigger.ADMIN).domain()).isNull();
		verify(boardPages, never()).read(JobSourceType.LEVER, "it-" + pending);
	}

	private void match(UUID owner, UUID job, int score) {
		jdbc.update("INSERT INTO job_matches (user_id, job_id, score, label, eligibility, score_version, computed_at) "
				+ "VALUES (?, ?, ?, 'FAIR', 'ELIGIBLE', 'match-v4', now())", owner, job, score);
	}

	@Test
	void onlyOperatorsUseTheContactFinder() throws Exception {
		jdbc.update("INSERT INTO users (email, email_verified_at) VALUES ('operator@example.com', now()) ON CONFLICT DO NOTHING");
		var candidate = user("candidate@example.com");
		var operator = user("operator@example.com");
		UUID company = company("Admin View Co", "https://adminview.example");
		UUID job = job(company, publicSource(company, null), "Site Reliability Engineer", "Apply: jobs@adminview.example", null);
		String admin = "/api/v1/contacts/admin";

		mockMvc.perform(json(post(admin + "/discover").with(candidate).with(csrf()), "{\"jobId\":\"" + job + "\"}"))
				.andExpect(status().isForbidden());
		mockMvc.perform(get(admin + "/stats").with(candidate)).andExpect(status().isForbidden());
		mockMvc.perform(get(admin + "/jobs").param("company", "admin").with(candidate)).andExpect(status().isForbidden());
		mockMvc.perform(get(admin + "/stats")).andExpect(status().isUnauthorized());

		mockMvc.perform(get(admin + "/jobs").param("company", "Admin View").with(operator)).andExpect(status().isOk())
				.andExpect(jsonPath("$[0].jobId").value(job.toString()))
				.andExpect(jsonPath("$[0].company").value("Admin View Co"));
		mockMvc.perform(get(admin + "/jobs").param("company", "a").with(operator)).andExpect(status().isBadRequest());
		mockMvc.perform(json(post(admin + "/discover").with(operator).with(csrf()), "{\"jobId\":\"" + job + "\"}"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.outcome").value("GENERIC"))
				.andExpect(jsonPath("$.best.email").value("jobs@adminview.example"))
				.andExpect(jsonPath("$.steps.length()").value(7));
		mockMvc.perform(json(post(admin + "/discover").with(operator).with(csrf()), "{}")).andExpect(status().isBadRequest());
		mockMvc.perform(json(post(admin + "/discover").with(operator).with(csrf()), "{\"jobId\":\"" + UUID.randomUUID() + "\"}"))
				.andExpect(status().isNotFound());
		mockMvc.perform(get(admin + "/stats").param("days", "30").with(operator)).andExpect(status().isOk())
				.andExpect(jsonPath("$.runs").value(greaterThanOrEqualTo(1)))
				.andExpect(jsonPath("$.steps.length()").value(7));

		String domain = admin + "/companies/" + company + "/domain";
		mockMvc.perform(json(put(domain).with(operator).with(csrf()), "{\"domain\":\"linkedin.com\"}"))
				.andExpect(status().isBadRequest());
		mockMvc.perform(json(put(domain).with(operator).with(csrf()), "{\"domain\":\"https://www.adminview.example/about\"}"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.domain").value("adminview.example"))
				.andExpect(jsonPath("$.source").value("OPERATOR"));
		mockMvc.perform(delete(domain).with(operator).with(csrf())).andExpect(status().isOk())
				.andExpect(jsonPath("$.domain").value(nullValue()));
		mockMvc.perform(json(put(admin + "/companies/" + UUID.randomUUID() + "/domain").with(operator).with(csrf()),
				"{\"domain\":\"acme.example\"}")).andExpect(status().isNotFound());
	}

	@Test
	void optOutLinksAreEmailedAtMostThreeTimesADayAndTheFormIsRateLimited() throws Exception {
		for (int i = 1; i <= 4; i++) {
			mockMvc.perform(json(post("/api/v1/opt-out/request").with(csrf()).with(from("10.0.0." + i)),
					"{\"email\":\" Someone@Recipient.example \"}")).andExpect(status().isAccepted());
		}

		ArgumentCaptor<SimpleMailMessage> sent = ArgumentCaptor.forClass(SimpleMailMessage.class);
		verify(mailSender, times(3)).send(sent.capture());
		SimpleMailMessage message = sent.getValue();
		assertThat(message.getTo()).containsExactly("someone@recipient.example");
		Matcher link = Pattern.compile("/opt-out\\?t=(o1\\.[A-Za-z0-9_-]{43}\\.[A-Za-z0-9_-]{43})").matcher(message.getText());
		assertThat(link.find()).isTrue();
		assertThat(tokens.verify(link.group(1))).contains(EmailHash.of("someone@recipient.example"));
		assertThat(jdbc.queryForObject("SELECT count(*) FROM opt_out_requests WHERE email_hash = ?", Integer.class,
				EmailHash.of("someone@recipient.example"))).isEqualTo(3);

		for (int i = 0; i < 3; i++) {
			mockMvc.perform(json(post("/api/v1/opt-out/request").with(csrf()).with(from("10.9.9.9")), "{\"email\":\"not an address\"}"))
					.andExpect(status().isBadRequest());
		}
		mockMvc.perform(json(post("/api/v1/opt-out/request").with(csrf()).with(from("10.9.9.9")),
				"{\"email\":\"other@recipient.example\"}")).andExpect(status().isTooManyRequests());
		verify(mailSender, times(3)).send(any(SimpleMailMessage.class));
	}

	@Test
	void anAddressFinderSuggestionIsKeptOnlyWhenTheEmployersOwnPageShowsIt() {
		UUID company = company("Finder Co", "https://finder.example");
		UUID source = publicSource(company, null);
		site.page("https://finder.example/", "<p>We make maps.</p>");
		site.page("https://finder.example/news/hiring-2026", "<p>We are hiring. Write to hiring@finder.example.</p>");
		String page = "https://finder.example/news/hiring-2026";
		finder.leads.put("finder.example", List.of(
				new EmailFinder.Lead("Hiring@Finder.example", "Made Up Name", "Chief Executive", page),
				new EmailFinder.Lead("ravi.k@finder.example", "Ravi K", "Recruiter", page),
				new EmailFinder.Lead("jobs@finder.example", null, null, "https://profiles.example/finder-co"),
				new EmailFinder.Lead("asha.rao@finder.example", null, null, null),
				// A placeholder pattern, not anyone's address.
				new EmailFinder.Lead("first.last@finder.example", null, null, page)));
		UUID first = job(company, source, "GIS Analyst", "Map things.", null);
		UUID second = job(company, source, "GIS Engineer", "Map more things.", null);

		Discovery result = discovery.discover(first, Trigger.ADMIN);

		assertThat(result.outcome()).isEqualTo(Outcome.GENERIC);
		assertThat(result.best()).satisfies(best -> {
			assertThat(best.email()).isEqualTo("hiring@finder.example");
			assertThat(best.source()).isEqualTo("COMPANY_SITE");
			assertThat(best.sourceUrl()).isEqualTo(page);
			// The provider's name and title for the address are not shown, since the page doesn't show them.
			assertThat(best.name()).isNull();
			assertThat(best.role()).isNull();
			assertThat(best.badges()).contains("PUBLISHED_BY_EMPLOYER");
		});
		assertThat(result.others()).isEmpty();
		assertThat(step(result, "FINDER")).satisfies(step -> {
			assertThat(step.status()).isEqualTo("FOUND");
			assertThat(step.count()).isEqualTo(1);
			assertThat(step.detail()).contains("fake-finder: 5 suggested, 1 shown on the employer's own pages and kept",
					"2 without a page on the employer's own site", "1 not shown on the named page", "1 not a usable address")
					.doesNotContain("@");
		});
		assertThat(site.requests(page)).isEqualTo(1);
		assertThat(jdbc.queryForObject("SELECT evidence FROM company_contacts WHERE company_id = ? AND email = 'hiring@finder.example'",
				String.class, company)).startsWith("Suggested by fake-finder; shown on this page");
		assertThat(jdbc.queryForList("SELECT email FROM company_contacts WHERE company_id = ?", String.class, company))
				.containsExactly("hiring@finder.example");

		// Another listing of the same employer doesn't ask again this month.
		Discovery again = discovery.discover(second, Trigger.ADMIN);

		assertThat(step(again, "FINDER").status()).isEqualTo("SKIPPED");
		assertThat(step(again, "FINDER").detail()).isEqualTo("Asked today; not asked again yet.");
		assertThat(finder.asked.stream().filter("finder.example"::equals)).hasSize(1);
	}

	@Test
	void anAddressFinderIsNotCalledPastItsMonthlyQuota() {
		String provider = "quota-finder-" + UUID.randomUUID().toString().substring(0, 8);
		finder.name = provider;
		finder.quota = 1;
		try {
			UUID one = company("Quota One", "https://quota-one.example");
			UUID two = company("Quota Two", "https://quota-two.example");
			Discovery first = discovery.discover(job(one, publicSource(one, null), "Analyst", "Analyse.", null), Trigger.ADMIN);
			Discovery second = discovery.discover(job(two, publicSource(two, null), "Analyst", "Analyse.", null), Trigger.ADMIN);

			assertThat(step(first, "FINDER").status()).isEqualTo("NONE");
			assertThat(step(second, "FINDER").status()).isEqualTo("SKIPPED");
			assertThat(step(second, "FINDER").detail()).isEqualTo(provider + ": monthly quota used.");
			assertThat(finder.asked).contains("quota-one.example").doesNotContain("quota-two.example");
			assertThat(jdbc.queryForObject("SELECT calls FROM email_finder_usage WHERE provider = ?", Integer.class, provider))
					.isEqualTo(1);
		}
		finally {
			finder.name = "fake-finder";
			finder.quota = 1000;
		}
	}

	private Step step(Discovery discovery, String name) {
		return discovery.steps().stream().filter(step -> step.step().equals(name)).findFirst().orElseThrow();
	}

	private UUID company(String name, String website) {
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO companies (id, name, normalized_name, website) VALUES (?, ?, ?, ?)", id, name,
				name.toLowerCase(Locale.ROOT), website);
		return id;
	}

	private UUID publicSource(UUID company, String careersUrl) {
		UUID id = UUID.randomUUID();
		if (careersUrl == null) {
			jdbc.update("INSERT INTO job_sources (id, company_id, provider, board_id, enabled) VALUES (?, ?, 'LEVER', ?, false)",
					id, company, "it-" + id);
		}
		else {
			jdbc.update("INSERT INTO job_sources (id, company_id, provider, board_id, careers_url, enabled) "
					+ "VALUES (?, ?, 'CAREERS_PAGE', ?, ?, false)", id, company, careersUrl, careersUrl);
		}
		return id;
	}

	private UUID privateSource(UUID company, UUID owner) {
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO job_sources (id, company_id, provider, board_id, owner_user_id, enabled) "
				+ "VALUES (?, ?, 'USER_SUBMITTED', ?, ?, false)", id, company, "user-" + id, owner);
		return id;
	}

	private UUID job(UUID company, UUID source, String title, String description, UUID owner) {
		UUID id = UUID.randomUUID();
		jdbc.update("""
				INSERT INTO jobs (id, company_id, source_id, external_id, title, description, apply_url, source_url, owner_user_id,
				    normalized_title, normalized_company, normalized_location, normalized_description)
				VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'it', '', ?)
				""", id, company, source, id.toString(), title, description, listingUrl(id), listingUrl(id), owner,
				title.toLowerCase(Locale.ROOT), description.toLowerCase(Locale.ROOT));
		return id;
	}

	private static String listingUrl(UUID job) {
		return "https://listings.example/" + job;
	}

	private UUID account(String email) {
		return jdbc.queryForObject("INSERT INTO users (email, email_verified_at) VALUES (?, now()) RETURNING id", UUID.class,
				email);
	}

	private static RequestPostProcessor from(String address) {
		return (MockHttpServletRequest request) -> {
			request.setRemoteAddr(address);
			return request;
		};
	}

	private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
		return request.contentType(MediaType.APPLICATION_JSON).content(body);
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
		FakeMail fakeMail() {
			return new FakeMail();
		}

		@Bean
		FakeFinder fakeFinder() {
			return new FakeFinder();
		}
	}

	/** An address finder provider that suggests what a test sets for a domain, and records what it was asked. */
	static final class FakeFinder implements EmailFinder {

		final Map<String, List<Lead>> leads = new ConcurrentHashMap<>();
		final List<String> asked = new CopyOnWriteArrayList<>();
		volatile String name = "fake-finder";
		volatile int quota = 1000;

		@Override
		public String name() {
			return name;
		}

		@Override
		public int monthlyQuota() {
			return quota;
		}

		@Override
		public List<Lead> find(String domain, String companyName) {
			asked.add(domain);
			return leads.getOrDefault(domain, List.of());
		}
	}

	/** Employer pages by address; anything else is a 404. Counts what was read, by host and by address. */
	static final class FakeSite implements SiteReader {

		private final Map<String, String> pages = new ConcurrentHashMap<>();
		private final Map<String, Long> delays = new ConcurrentHashMap<>();
		private final List<String> requested = new CopyOnWriteArrayList<>();

		void page(String url, String html) {
			pages.put(url, "<html><body>" + html + "</body></html>");
		}

		void slow(String host, long millis) {
			delays.put(host, millis);
		}

		/** Requests for one address, or for every page of a host (and its www). */
		long requests(String hostOrUrl) {
			return requested.stream().filter(url -> hostOrUrl.contains("://") ? url.equals(hostOrUrl)
					: Set.of(hostOrUrl, "www." + hostOrUrl).contains(URI.create(url).getHost())).count();
		}

		@Override
		public Page read(URI uri) {
			requested.add(uri.toString());
			long delay = delays.getOrDefault(uri.getHost(), 0L);
			if (delay > 0) {
				try {
					Thread.sleep(delay);
				}
				catch (InterruptedException exception) {
					Thread.currentThread().interrupt();
				}
			}
			String html = pages.get(uri.toString());
			return html == null ? Page.failed(uri, "HTTP_404") : new Page(uri, html, null);
		}
	}

	/** Every domain receives mail unless listed. Records lookups. */
	static final class FakeMail implements MailDomainChecker {

		final Set<String> noMail = ConcurrentHashMap.newKeySet();
		final Set<String> unknown = ConcurrentHashMap.newKeySet();
		final List<String> lookups = new CopyOnWriteArrayList<>();

		@Override
		public Boolean acceptsMail(String domain) {
			lookups.add(domain);
			if (noMail.contains(domain)) return false;
			return unknown.contains(domain) ? null : Boolean.TRUE;
		}
	}
}
