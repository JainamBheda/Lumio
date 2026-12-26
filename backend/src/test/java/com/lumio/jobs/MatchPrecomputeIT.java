package com.lumio.jobs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.lumio.auth.infrastructure.UserAccountEntity;
import com.lumio.auth.infrastructure.UserAccountRepository;
import com.lumio.common.error.ApiException;
import com.lumio.common.events.CandidateFactsChanged;
import com.lumio.common.tasks.TaskQueue;
import com.lumio.common.tasks.TaskWorker;
import com.lumio.jobs.api.CandidateJobsService;
import com.lumio.jobs.api.JobPostingFacts;
import com.lumio.jobs.api.MatchListService;
import com.lumio.jobs.api.MatchListService.MatchCard;
import com.lumio.jobs.api.MatchListService.MatchPage;
import com.lumio.jobs.api.MatchRefreshService;
import com.lumio.jobs.api.MatchRefreshService.Outcome;
import com.lumio.jobs.infrastructure.JobRequirementsIndexer;
import com.lumio.profile.api.MatchProfileService;

/** Precomputed matches: full and incremental refreshes, the three tabs, paging and ownership. */
@SpringBootTest
@Testcontainers
class MatchPrecomputeIT {

	@Container
	@ServiceConnection
	static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:18");

	private static final String CONFIRMED_JAVA_SQL = "{\"data\":{\"identity\":{},\"skills\":[\"Java\",\"SQL\"],"
			+ "\"education\":[],\"experience\":[],\"projects\":[]}}";

	@Autowired private CandidateJobsService jobs;
	@Autowired private MatchListService matches;
	@Autowired private MatchRefreshService refresh;
	@Autowired private JobRequirementsIndexer indexer;
	@Autowired private JobPostingFacts postings;
	@Autowired private MatchProfileService profiles;
	@Autowired private TaskQueue tasks;
	@Autowired private TaskWorker worker;
	@Autowired private UserAccountRepository users;
	@Autowired private ApplicationEventPublisher events;
	@Autowired private org.springframework.transaction.PlatformTransactionManager transactions;
	@Autowired private JdbcTemplate jdbc;

	private String owner;
	private String other;

	@BeforeEach
	void reset() {
		jdbc.execute("TRUNCATE job_source_references, jobs, job_sources, users, companies, background_tasks CASCADE");
		owner = candidate("Software Engineer");
		other = candidate("Software Engineer");
	}

	@Test
	void theFirstReadComputesMatchesBestFirstAndLeavesOutOffTargetRoles() {
		UUID java = publicJob("Java Developer", "Pune", "Java and SQL required. Freshers welcome.");
		publicJob("Backend Engineer", "Pune", "Java and Kubernetes required.");
		publicJob("Software Engineer", "Pune", "Java, Kubernetes and Terraform required.");
		publicJob("Digital Marketing Executive", "Pune", "Java and SEO required.");

		MatchPage page = list(owner, "MATCHES", "BEST", null, 20);

		assertThat(page.items()).hasSize(3).extracting(MatchCard::title)
				.doesNotContain("Digital Marketing Executive");
		assertThat(page.items().get(0).id()).isEqualTo(java);
		assertThat(page.items().get(0).label()).isEqualTo("STRONG");
		assertThat(page.items()).allSatisfy(card -> {
			assertThat(card.label()).isIn("STRONG", "GOOD", "FAIR");
			assertThat(card.signals().skills().total()).isPositive();
			assertThat(card.company()).isEqualTo("Acme");
		});
		assertThat(page.items()).extracting(MatchCard::score).isSortedAccordingTo(Comparator.reverseOrder());
		assertThat(page.counts().matches()).isEqualTo(3);
		assertThat(page.status().hasSkills()).isTrue();
		assertThat(page.status().hasTargetTitles()).isTrue();
		assertThat(jdbc.queryForObject("SELECT score_version FROM job_match_state", String.class)).isEqualTo("match-v4");
	}

	@Test
	void cursorsPageThroughEveryMatchOnceInEitherOrder() {
		// Named, not numbered: "Java Developer 3" would be read as a level and left out of the fresher default.
		for (String product : List.of("Payments", "Search", "Billing", "Maps", "Orders", "Chat", "Video")) {
			publicJob("Java Developer - " + product, "Pune", "Java and SQL required for " + product + ".");
		}

		for (String sort : List.of("BEST", "RECENT")) {
			List<UUID> seen = new ArrayList<>();
			String cursor = null;
			int pages = 0;
			do {
				MatchPage page = list(owner, "MATCHES", sort, cursor, 3);
				page.items().forEach(card -> seen.add(card.id()));
				cursor = page.nextCursor();
				pages++;
			} while (cursor != null);
			assertThat(pages).isEqualTo(3);
			assertThat(seen).hasSize(7).doesNotHaveDuplicates();
		}
		assertThatThrownBy(() -> list(owner, "MATCHES", "BEST", "not-a-cursor", 3)).isInstanceOf(ApiException.class);
		String recent = list(owner, "MATCHES", "RECENT", null, 3).nextCursor();
		// A cursor from one order cannot be used with another.
		assertThatThrownBy(() -> list(owner, "MATCHES", "BEST", recent, 3)).isInstanceOf(ApiException.class);
		assertThatThrownBy(() -> list(owner, "PINNED", "BEST", null, 3)).isInstanceOf(ApiException.class);
		assertThatThrownBy(() -> list(owner, "MATCHES", "BEST", null, 51)).isInstanceOf(ApiException.class);
	}

	@Test
	void newListingsAreAddedIncrementallyAndClosedOnesLeave() {
		UUID first = publicJob("Java Developer", "Pune", "Java and SQL required.");
		list(owner, "MATCHES", "BEST", null, 20);
		UUID ownerId = id(owner);
		assertThat(refresh.ensureFresh(ownerId, false)).isEqualTo(Outcome.CURRENT);

		UUID second = publicJob("Backend Developer", "Pune", "Java and SQL required.");
		Instant computed = jdbc.queryForObject("SELECT computed_at FROM job_match_state", java.sql.Timestamp.class).toInstant();
		assertThat(refresh.ensureFresh(ownerId, false)).isEqualTo(Outcome.INCREMENTAL);
		assertThat(refresh.ensureFresh(ownerId, false)).isEqualTo(Outcome.CURRENT);
		assertThat(ids(list(owner, "MATCHES", "BEST", null, 20))).containsExactlyInAnyOrder(first, second);
		// An incremental refresh keeps the time of the last full one.
		assertThat(jdbc.queryForObject("SELECT computed_at FROM job_match_state", java.sql.Timestamp.class).toInstant())
				.isEqualTo(computed);

		jdbc.update("UPDATE jobs SET status = 'CLOSED' WHERE id = ?", first);
		assertThat(ids(list(owner, "MATCHES", "BEST", null, 20))).containsExactly(second);
		refresh.ensureFresh(ownerId, true);
		assertThat(jdbc.queryForList("SELECT job_id FROM job_matches", UUID.class)).containsExactly(second);
	}

	@Test
	void aReadShowsTheStoredListAtOnceAndNewListingsAreAddedBehindIt() {
		publicJob("Java Developer", "Pune", "Java and SQL required.");
		assertThat(list(owner, "MATCHES", "BEST", null, 20).status().updating()).isFalse();
		worker.drain();
		UUID added = publicJob("Backend Engineer", "Pune", "Java and SQL required.");

		MatchPage before = list(owner, "MATCHES", "BEST", null, 20);
		assertThat(before.items()).hasSize(1);
		assertThat(before.status().updating()).isTrue();
		// Asking again while it is queued doesn't queue it twice.
		list(owner, "MATCHES", "BEST", null, 20);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM background_tasks WHERE dedupe_key = ?", Integer.class,
				id(owner).toString())).isEqualTo(1);

		worker.drain();
		MatchPage after = list(owner, "MATCHES", "BEST", null, 20);
		assertThat(ids(after)).hasSize(2).contains(added);
		assertThat(after.status().updating()).isFalse();
	}

	@Test
	void aProfileChangeQueuesAFullRefresh() {
		publicJob("Java Developer", "Pune", "Java and SQL required.");
		UUID marketing = publicJob("Digital Marketing Executive", "Pune", "SQL and SEO required.");
		list(owner, "MATCHES", "BEST", null, 20);
		String before = jdbc.queryForObject("SELECT profile_hash FROM job_match_state", String.class);

		new TransactionTemplate(transactions).executeWithoutResult(status -> {
			jdbc.update("UPDATE candidate_profiles SET target_roles = '{Marketing Executive}' WHERE user_id = ?", id(owner));
			events.publishEvent(new CandidateFactsChanged(id(owner)));
		});
		assertThat(tasks.outstanding(MatchRefreshService.REFRESH)).isEqualTo(1);
		assertThat(worker.drain()).isEqualTo(1);

		assertThat(jdbc.queryForObject("SELECT profile_hash FROM job_match_state", String.class)).isNotEqualTo(before);
		assertThat(ids(list(owner, "MATCHES", "BEST", null, 20))).containsExactly(marketing);
	}

	@Test
	void savedAndHiddenAreSeparateTabsThatExcludeEachOther() {
		UUID java = publicJob("Java Developer", "Pune", "Java and SQL required.");
		UUID marketing = publicJob("Digital Marketing Executive", "Pune", "SEO required.");

		matches.hide(owner, java);
		MatchPage visible = list(owner, "MATCHES", "BEST", null, 20);
		assertThat(visible.items()).isEmpty();
		assertThat(visible.counts().hidden()).isEqualTo(1);
		MatchCard hidden = list(owner, "HIDDEN", null, null, 20).items().get(0);
		assertThat(hidden.id()).isEqualTo(java);
		assertThat(hidden.hidden()).isTrue();
		assertThat(hidden.score()).isNotNull();

		jobs.save(owner, java);
		jobs.save(owner, marketing);
		assertThat(list(owner, "HIDDEN", null, null, 20).items()).isEmpty();
		MatchPage saved = list(owner, "SAVED", null, null, 20);
		assertThat(ids(saved)).containsExactly(marketing, java);
		// Listings below Fair are still scored in Saved; they just carry no label.
		MatchCard offTarget = saved.items().get(0);
		assertThat(offTarget.label()).isNull();
		assertThat(offTarget.signals().title().fit()).isEqualTo("OFF_TARGET");
		assertThat(list(owner, "MATCHES", "BEST", null, 20).items()).singleElement()
				.satisfies(card -> assertThat(card.saved()).isTrue());

		matches.hide(owner, java);
		assertThat(ids(list(owner, "SAVED", null, null, 20))).containsExactly(marketing);

		// Closed listings stay in Saved with their status.
		jdbc.update("UPDATE jobs SET status = 'CLOSED' WHERE id = ?", marketing);
		assertThat(list(owner, "SAVED", null, null, 20).items()).singleElement()
				.satisfies(card -> assertThat(card.status()).isEqualTo("CLOSED"));
	}

	@Test
	void filtersApplyToEveryTabAndItsCount() {
		publicJob("Java Developer", "Bengaluru", "Java and SQL required.");
		UUID backend = publicJob("Backend Engineer", "Pune", "Java and SQL required.");
		jdbc.update("UPDATE jobs SET work_mode = 'REMOTE' WHERE id = ?", backend);

		var bangalore = matches.list(owner, new MatchListService.Query("MATCHES", null, "Bangalore", null, null, null,
				null, null, 20));
		var remote = matches.list(owner, new MatchListService.Query("MATCHES", null, null, "REMOTE", 7, null, null, null, 20));
		var backendRole = matches.list(owner, new MatchListService.Query("MATCHES", "backend", null, null, null, null,
				null, null, 20));

		assertThat(bangalore.items()).extracting(MatchCard::title).containsExactly("Java Developer");
		assertThat(bangalore.counts().matches()).isEqualTo(1);
		assertThat(ids(remote)).containsExactly(backend);
		// "backend" finds the role family as well as the words: Java Developer is a backend role.
		assertThat(backendRole.counts().matches()).isEqualTo(2);
		assertThatThrownBy(() -> matches.list(owner, new MatchListService.Query("MATCHES", null, null, "MOON", null, null,
				null, null, 20))).isInstanceOf(ApiException.class);
	}

	@Test
	void aFresherSeesFresherFriendlyMatchesUnlessTheyAskForOtherLevels() {
		UUID unstated = publicJob("Java Developer", "Pune", "Java and SQL required.");
		UUID junior = publicJob("Junior Java Developer", "Pune", "Java and SQL required. 0-1 years of experience required.");
		UUID senior = publicJob("Senior Java Developer", "Pune", "Java and SQL required.");
		UUID asksMore = publicJob("Java Engineer", "Pune", "Java and SQL required. Minimum 2 years of experience required.");

		MatchPage page = list(owner, "MATCHES", "BEST", null, 20);
		assertThat(ids(page)).containsExactlyInAnyOrder(unstated, junior);
		assertThat(page.counts().matches()).isEqualTo(2);
		assertThat(page.status().defaultLevel()).isEqualTo("FRESHER");
		// What was left out is counted, so the page can say so.
		assertThat(page.status().aboveLevel()).isEqualTo(2);
		assertThat(matches.refresh(owner).matches()).isEqualTo(2);
		String cursor = list(owner, "MATCHES", "BEST", null, 1).nextCursor();
		assertThat(list(owner, "MATCHES", "BEST", cursor, 1).nextCursor()).isNull();

		MatchPage every = level(owner, "MATCHES", "ANY");
		assertThat(ids(every)).containsExactlyInAnyOrder(unstated, junior, senior, asksMore);
		assertThat(every.status().aboveLevel()).isZero();
		assertThat(ids(level(owner, "MATCHES", "SENIOR"))).containsExactly(senior);

		// Saved keeps whatever was saved; only a level the candidate picks narrows it.
		jobs.save(owner, senior);
		assertThat(list(owner, "SAVED", null, null, 20).items()).singleElement().satisfies(card -> {
			assertThat(card.id()).isEqualTo(senior);
			assertThat(card.aboveLevel()).isTrue();
		});
		assertThat(page.items()).noneMatch(MatchCard::aboveLevel);
		assertThat(list(owner, "MATCHES", "BEST", null, 20).counts().saved()).isEqualTo(1);
		assertThat(ids(level(owner, "SAVED", "FRESHER"))).isEmpty();

		// The contact search looks at the listings a fresher is shown before the others.
		assertThat(postings.topMatches(id(owner), 2)).extracting(JobPostingFacts.Match::jobId)
				.containsExactlyInAnyOrder(unstated, junior);
		assertThat(postings.topMatches(id(owner), 10)).hasSize(4);
	}

	@Test
	void aTitleTypedAsOneWordStillFindsItsJobsAndAnUnknownOneIsNamed() {
		UUID software = publicJob("Software Engineer", "Pune", "Java and SQL required.");
		UUID analyst = publicJob("Business Analyst - Customer Platform", "Pune", "Java and SQL required.");
		String joined = candidate("SoftwareEngineer");
		String unknown = candidate("xyzzy");

		MatchPage page = list(joined, "MATCHES", "BEST", null, 20);
		assertThat(ids(page)).containsExactly(software);
		assertThat(page.status().unknownTitles()).isEmpty();

		MatchPage none = list(unknown, "MATCHES", "BEST", null, 20);
		assertThat(none.items()).isEmpty();
		assertThat(none.status().unknownTitles()).containsExactly("xyzzy");

		// Search shows every listing, the kind of work asked for first.
		var all = jobs.search(joined, new CandidateJobsService.SearchRequest(null, null, null, null, null, null, null, null,
				null, "BEST_MATCH", 0, 20));
		assertThat(all.items()).extracting(card -> card.id()).containsExactly(software, analyst);
	}

	@Test
	void theFresherDefaultFollowsTheCandidatesLevelAndKeepsTheirOwnListings() {
		UUID senior = publicJob("Senior Java Developer", "Pune", "Java and SQL required.");
		UUID mine = jobs.importJob(owner, new CandidateJobsService.JobImportRequest("https://careers.example/jobs/mine",
				"Senior Java Developer", "Acme", "Pune", "FULL_TIME", "ONSITE", "Java and SQL required.")).id();
		assertThat(ids(list(owner, "MATCHES", "BEST", null, 20))).containsExactly(mine);

		profiles.save(owner, new MatchProfileService.SaveRequest(List.of("Software Engineer"), List.of("Java", "SQL"), 60,
				"MID", List.of(), List.of(), List.of(), List.of()));

		MatchPage page = list(owner, "MATCHES", "BEST", null, 20);
		assertThat(ids(page)).containsExactlyInAnyOrder(senior, mine);
		assertThat(page.status().defaultLevel()).isEqualTo("ANY");
		assertThat(page.status().aboveLevel()).isZero();
	}

	@Test
	void cardsSayWhereAnEmailCanBeDraftedAndTheFilterKeepsOnlyThose() {
		UUID reachable = publicJob("Java Developer", "Pune", "Java and SQL required.", "Reachable Labs");
		UUID silent = publicJob("Backend Developer", "Pune", "Java and SQL required.", "Silent Labs");
		contact(companyOf(reachable), null, "jobs@reachable.example", "PUBLISHED");
		// Mail to this one can't be delivered, so it doesn't count.
		contact(companyOf(silent), null, "old@silent.example", "NO_MX");
		// An address from another candidate's private listing counts only for them.
		contact(companyOf(silent), id(other), "hr@silent.example", "PUBLISHED");

		assertThat(list(owner, "MATCHES", "BEST", null, 20).items()).extracting(MatchCard::id, MatchCard::hasContact)
				.containsExactlyInAnyOrder(tuple(reachable, true), tuple(silent, false));
		MatchPage withEmail = matches.list(owner, new MatchListService.Query("MATCHES", null, null, null, null, null, null,
				null, 20, true));
		assertThat(ids(withEmail)).containsExactly(reachable);
		assertThat(withEmail.counts().matches()).isEqualTo(1);
		assertThat(list(other, "MATCHES", "BEST", null, 20).items()).allSatisfy(card -> assertThat(card.hasContact()).isTrue());

		// The listing's own page says the same.
		assertThat(jobs.detail(owner, reachable).hasContact()).isTrue();
		assertThat(jobs.detail(owner, silent).hasContact()).isFalse();
		assertThat(jobs.detail(other, silent).hasContact()).isTrue();

		jobs.save(owner, silent);
		assertThat(list(owner, "SAVED", null, null, 20).items()).singleElement()
				.satisfies(card -> assertThat(card.hasContact()).isFalse());
		assertThat(matches.list(owner, new MatchListService.Query("SAVED", null, null, null, null, null, null, null, 20, true))
				.counts().saved()).isZero();
	}

	@Test
	void privateImportsAndMatchesBelongToTheirOwner() {
		UUID mine = jobs.importJob(owner, new CandidateJobsService.JobImportRequest("https://careers.example/jobs/mine",
				"Java Developer", "Acme", "Pune", "FULL_TIME", "ONSITE", "Java and SQL required.")).id();
		UUID shared = publicJob("Java Engineer", "Pune", "Java and SQL required.");

		assertThat(ids(list(owner, "MATCHES", "BEST", null, 20))).containsExactlyInAnyOrder(mine, shared);
		assertThat(ids(list(other, "MATCHES", "BEST", null, 20))).containsExactly(shared);
		assertThatThrownBy(() -> matches.hide(other, mine)).isInstanceOf(ApiException.class);
		assertThat(matches.saveAll(other, List.of(mine, shared))).isEqualTo(1);
		assertThat(matches.saveAll(other, List.of(shared))).isZero();
	}

	@Test
	void aSyncFanOutRefreshesOnlyCandidatesWhoOpenedApplyJobs() {
		publicJob("Java Developer", "Pune", "Java and SQL required.");
		list(owner, "MATCHES", "BEST", null, 20);

		refresh.jobsChanged();
		refresh.jobsChanged();
		assertThat(tasks.outstanding(MatchRefreshService.FANOUT)).isEqualTo(1);
		worker.drain();

		assertThat(jdbc.queryForList("SELECT user_id FROM job_match_state", UUID.class)).containsExactly(id(owner));
		assertThat(tasks.outstanding(MatchRefreshService.REFRESH)).isZero();
	}

	@Test
	void unchangedListingsAreNotAnalysedAgain() {
		UUID job = publicJob("Java Developer", "Pune", "Java and SQL required.");
		Instant analysed = analysedAt(job);

		assertThat(indexer.index(job, "Java Developer", "Pune", "ONSITE", "FULL_TIME", "Java and SQL required.")).isFalse();
		assertThat(analysedAt(job)).isEqualTo(analysed);

		assertThat(indexer.index(job, "Java Developer", "Pune", "REMOTE", "FULL_TIME", "Java, SQL and Docker required."))
				.isTrue();
		assertThat(analysedAt(job)).isAfter(analysed);
		assertThat(jdbc.queryForList("SELECT skill FROM job_skills WHERE job_id = ? ORDER BY skill", String.class, job))
				.containsExactly("Docker", "Java", "SQL");
		assertThat(jdbc.queryForObject("SELECT analysis->>'schemaVersion' FROM jobs WHERE id = ?", String.class, job))
				.isNotBlank();
		assertThat(jdbc.queryForObject("SELECT role_family FROM jobs WHERE id = ?", String.class, job)).isEqualTo("BACKEND");
	}

	@Test
	void theChecklistCanBeDismissedAndBroughtBack() {
		assertThat(profiles.checklist(owner).resumeConfirmed()).isTrue();
		assertThat(profiles.checklist(owner).dismissed()).isFalse();

		assertThat(profiles.dismissChecklist(owner, true).dismissed()).isTrue();
		assertThat(profiles.checklist(owner).dismissed()).isTrue();
		assertThat(profiles.checklist(other).dismissed()).isFalse();
		assertThat(profiles.dismissChecklist(owner, false).dismissed()).isFalse();
	}

	private MatchPage list(String email, String tab, String sort, String cursor, int limit) {
		return matches.list(email, new MatchListService.Query(tab, null, null, null, null, null, sort, cursor, limit));
	}

	private MatchPage level(String email, String tab, String level) {
		return matches.list(email, new MatchListService.Query(tab, null, null, null, null, level, null, null, 20));
	}

	private static List<UUID> ids(MatchPage page) {
		return page.items().stream().map(MatchCard::id).toList();
	}

	/** A listing everyone may see: imported by a third account, then made public. */
	private UUID publicJob(String title, String location, String description) {
		return publicJob(title, location, description, "Acme");
	}

	private UUID publicJob(String title, String location, String description, String company) {
		String importer = candidate("Importer");
		UUID id = jobs.importJob(importer, new CandidateJobsService.JobImportRequest(
				"https://careers.example/jobs/" + UUID.randomUUID(), title, company, location, "FULL_TIME", "ONSITE",
				description)).id();
		jdbc.update("UPDATE jobs SET owner_user_id = NULL WHERE id = ?", id);
		return id;
	}

	private UUID companyOf(UUID job) {
		return jdbc.queryForObject("SELECT company_id FROM jobs WHERE id = ?", UUID.class, job);
	}

	/** An address the contact search stored, on a made-up domain. */
	private void contact(UUID company, UUID owner, String email, String verification) {
		jdbc.update("INSERT INTO company_contacts (company_id, owner_user_id, email, email_hash, contact_type, source, "
				+ "source_url, confidence, verification_status) VALUES (?, ?, ?, encode(sha256(convert_to(?, 'UTF8')), 'hex'), "
				+ "'GENERIC_INBOX', 'COMPANY_SITE', 'https://site.example/careers', 0.6, ?)", company, owner, email, email,
				verification);
	}

	private Instant analysedAt(UUID job) {
		return jdbc.queryForObject("SELECT analyzed_at FROM jobs WHERE id = ?", java.sql.Timestamp.class, job).toInstant();
	}

	private UUID id(String email) {
		return jdbc.queryForObject("SELECT id FROM users WHERE email = ?", UUID.class, email);
	}

	private String candidate(String target) {
		String email = "candidate-" + UUID.randomUUID() + "@example.com";
		UUID id = UUID.randomUUID();
		users.save(new UserAccountEntity(id, email, null, Instant.now()));
		jdbc.update("INSERT INTO candidate_profiles(user_id, graduation_year, location, target_roles, verified_resume_facts) "
				+ "VALUES (?, 2026, 'Pune', ARRAY[?], ?::jsonb)", id, target, CONFIRMED_JAVA_SQL);
		return email;
	}
}
