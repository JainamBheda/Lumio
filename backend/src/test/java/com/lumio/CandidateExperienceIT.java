package com.lumio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.lumio.applications.api.ApplicationRequests;
import com.lumio.applications.api.ApplicationService;
import com.lumio.applications.domain.ApplicationStage;
import com.lumio.applications.reminders.ApplicationReminderController;
import com.lumio.applications.reminders.ApplicationReminderService;
import com.lumio.applications.reminders.ReminderNotificationService;
import com.lumio.auth.infrastructure.UserAccountEntity;
import com.lumio.auth.infrastructure.UserAccountRepository;
import com.lumio.common.error.ApiException;
import com.lumio.jobs.api.CandidateJobsService;
import com.lumio.jobs.api.CandidateJobsService.SearchRequest;
import com.lumio.jobs.api.JobResponses;
import com.lumio.jobs.infrastructure.JobRequirementsIndexer;
import com.lumio.resume.api.ResumeReadinessService;

/** Search, tracker, reminder and readiness behaviour against a real database. */
@SpringBootTest(properties = {"lumio.jobs.initial-delay-ms=3600000", "lumio.jobs.retry-poll-ms=3600000",
		"lumio.reminders.notify-initial-delay-ms=3600000"})
@Testcontainers
class CandidateExperienceIT {

	@Container
	@ServiceConnection
	static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:18");

	@Autowired private CandidateJobsService jobs;
	@Autowired private ApplicationService applications;
	@Autowired private ApplicationReminderService reminders;
	@Autowired private ReminderNotificationService notifications;
	@Autowired private ResumeReadinessService readiness;
	@Autowired private JobRequirementsIndexer indexer;
	@Autowired private UserAccountRepository users;
	@Autowired private JdbcTemplate jdbc;

	private String owner;
	private String other;

	@BeforeEach
	void reset() {
		jdbc.execute("TRUNCATE job_source_references, jobs, job_sources, users, companies CASCADE");
		owner = candidate();
		other = candidate();
	}

	@Test
	void filtersCombineAndUnknownRequirementsAreKept() {
		add("Java Developer", "Acme", "Bengaluru", "FULL_TIME", "Freshers welcome. Java required. 2026 batch.");
		add("Senior Java Developer", "Acme", "Bengaluru", "FULL_TIME", "At least 8 years of experience with Java.");
		add("Data Analyst", "Zenith", "Pune", "INTERNSHIP", "SQL reporting.");

		assertThat(titles(filter("java", null, null, null, null, "TITLE"))).containsExactly("Java Developer", "Senior Java Developer");
		assertThat(titles(filter("java", "Bangalore", null, 1, null, "TITLE"))).containsExactly("Java Developer");
		assertThat(titles(filter(null, null, null, 1, null, "TITLE"))).containsExactly("Data Analyst", "Java Developer");
		assertThat(titles(filter(null, null, null, null, 2025, "TITLE"))).containsExactly("Data Analyst", "Senior Java Developer");
		assertThat(titles(filter("zenith", null, "INTERNSHIP", null, null, "TITLE"))).containsExactly("Data Analyst");
		assertThat(titles(filter("100%_", null, null, null, null, "TITLE"))).isEmpty();
	}

	@Test
	void pagesAreStableAndBounded() {
		for (int i = 0; i < 7; i++) add("Role " + i, "Acme", "Pune", "FULL_TIME", "Details " + i);

		var first = jobs.search(owner, page(0, 3, "TITLE", null));
		var last = jobs.search(owner, page(2, 3, "TITLE", null));

		assertThat(first.total()).isEqualTo(7);
		assertThat(first.items()).extracting(JobResponses.JobCard::title).containsExactly("Role 0", "Role 1", "Role 2");
		assertThat(last.items()).extracting(JobResponses.JobCard::title).containsExactly("Role 6");
		assertThatThrownBy(() -> jobs.search(owner, page(0, 51, "TITLE", null))).isInstanceOf(ApiException.class);
		assertThatThrownBy(() -> jobs.search(owner, page(0, 10, "SALARY", null))).isInstanceOf(ApiException.class);
		// Another candidate's private imports are never counted or returned.
		assertThat(jobs.search(other, page(0, 10, "TITLE", null)).total()).isZero();
	}

	@Test
	void eligibilityFilterAndBestMatchAreComputedBeforePaging() {
		jdbc.update("INSERT INTO candidate_profiles(user_id, graduation_year, degree, experience_band, target_roles) "
				+ "SELECT id, 2026, 'B.Tech', 'ENTRY', '{Java Developer}' FROM users WHERE email = ?", owner);
		add("Principal Architect", "Acme", "Pune", "FULL_TIME", "At least 12 years of experience.");
		add("Java Developer", "Acme", "Pune", "FULL_TIME", "Freshers welcome.");

		var best = jobs.search(owner, page(0, 1, "BEST_MATCH", null));
		var ineligible = jobs.search(owner, page(0, 10, "NEWEST", "NOT_ELIGIBLE"));

		assertThat(best.items()).singleElement().satisfies(job -> assertThat(job.title()).isEqualTo("Java Developer"));
		assertThat(best.total()).isEqualTo(2);
		assertThat(ineligible.items()).singleElement().satisfies(job -> assertThat(job.title()).isEqualTo("Principal Architect"));
	}

	@Test
	void searchScoresStoredAnalysesAndAnalysesAgainWhenTheVersionChanged() {
		jdbc.update("INSERT INTO candidate_profiles(user_id, graduation_year, degree, experience_band, target_roles) "
				+ "SELECT id, 2026, 'B.Tech', 'ENTRY', '{Java Developer}' FROM users WHERE email = ?", owner);
		add("Principal Architect", "Acme", "Pune", "FULL_TIME", "At least 12 years of experience.");
		add("Java Developer", "Acme", "Pune", "FULL_TIME", "Freshers welcome.");
		// What is stored is what gets scored: the junior listing is given the senior listing's requirements.
		jdbc.update("UPDATE jobs SET analysis = (SELECT analysis FROM jobs WHERE title = 'Principal Architect') "
				+ "WHERE title = 'Java Developer'");

		assertThat(titles(page(0, 10, "TITLE", "NOT_ELIGIBLE"))).containsExactly("Java Developer", "Principal Architect");
		assertThat(jobs.search(owner, page(0, 10, "TITLE", null)).items())
				.extracting(JobResponses.JobCard::eligibility).containsOnly("NOT_ELIGIBLE");

		// An analysis written by another analyser version is not trusted; the listing is read again from its text.
		jdbc.update("UPDATE jobs SET requirements_version = 'job-analysis-old' WHERE title = 'Java Developer'");

		assertThat(titles(page(0, 10, "TITLE", "NOT_ELIGIBLE"))).containsExactly("Principal Architect");
		assertThat(titles(page(0, 10, "BEST_MATCH", null))).containsExactly("Java Developer", "Principal Architect");
	}

	@Test
	void backfillIndexesListingsStoredBeforeTheColumnsExisted() {
		add("Java Developer", "Acme", "Pune", "FULL_TIME", "At least 3 years of experience.");
		jdbc.update("UPDATE jobs SET min_experience_years = NULL, requirements_version = NULL");

		indexer.backfill();

		assertThat(jdbc.queryForObject("SELECT min_experience_years FROM jobs", Integer.class)).isEqualTo(3);
	}

	@Test
	void savedJobsThatCloseRemainVisible() {
		UUID id = add("Java Developer", "Acme", "Pune", "FULL_TIME", "Java.");
		jobs.save(owner, id);
		jdbc.update("UPDATE jobs SET status = 'CLOSED'");

		assertThat(jobs.saved(owner)).singleElement().satisfies(job -> assertThat(job.status()).isEqualTo("CLOSED"));
		assertThat(jobs.saved(other)).isEmpty();
	}

	@Test
	void aMistakenStageChangeCanBeUndoneWithoutRewritingHistory() {
		UUID job = add("Java Developer", "Acme", "Pune", "FULL_TIME", "Java.");
		var application = applications.create(owner, new ApplicationRequests.CreateRequest(job, ApplicationStage.SAVED, null));
		assertThat(application.canUndo()).isFalse();
		applications.update(owner, application.id(), new ApplicationRequests.UpdateRequest(ApplicationStage.APPLIED, "Sent"));
		var rejected = applications.update(owner, application.id(), new ApplicationRequests.UpdateRequest(ApplicationStage.REJECTED, null));
		assertThat(rejected.allowedStages()).isEmpty();
		assertThatThrownBy(() -> applications.undo(other, application.id())).isInstanceOf(ApiException.class);

		var restored = applications.undo(owner, application.id());

		assertThat(restored.stage()).isEqualTo(ApplicationStage.APPLIED);
		assertThat(restored.notes()).isEqualTo("Sent");
		assertThat(restored.history()).hasSize(4);
		assertThat(restored.canUndo()).isFalse();
	}

	@Test
	void dueRemindersNotifyOnceInTheOwnersInboxOnly() {
		UUID reminder = reminder(Instant.now().minusSeconds(60));

		assertThat(notifications.deliverDue()).isEqualTo(1);
		assertThat(notifications.deliverDue()).isZero();

		assertThat(notifications.unread(other)).isEmpty();
		var notice = notifications.unread(owner).get(0);
		assertThat(notice.timezone()).isEqualTo("Asia/Kolkata");
		assertThatThrownBy(() -> notifications.markRead(other, notice.id())).isInstanceOf(ApiException.class);

		reminders.snooze(owner, reminder, Instant.now().plusSeconds(3600));
		assertThat(notifications.unread(owner)).isEmpty();
		jdbc.update("UPDATE application_reminders SET snoozed_until = ?", Timestamp.from(Instant.now().minusSeconds(5)));
		assertThat(notifications.deliverDue()).isEqualTo(1);
		reminders.complete(owner, reminder);
		assertThat(notifications.unread(owner)).isEmpty();
		assertThat(notifications.deliverDue()).isZero();
	}

	@Test
	void aTimeGivenInTheCandidatesZoneIsStoredAsTheSameInstant() {
		Instant due = ZonedDateTime.parse("2030-01-15T09:30:00+05:30[Asia/Kolkata]").toInstant();
		reminder(due);

		assertThat(reminders.list(owner)).singleElement()
				.satisfies(item -> assertThat(item.dueAt()).isEqualTo(Instant.parse("2030-01-15T04:00:00Z")));
		assertThat(notifications.deliverDue()).isZero();
	}

	@Test
	void turningNotificationsOffStopsThem() {
		reminder(Instant.now().minusSeconds(60));
		notifications.save(owner, new ReminderNotificationService.Preferences(false));

		assertThat(notifications.deliverDue()).isZero();
		assertThat(notifications.preferences(owner).inAppEnabled()).isFalse();
		assertThat(notifications.preferences(other).inAppEnabled()).isTrue();
	}

	@Test
	void readinessUsesConfirmedFactsAndDismissalNeverRaisesTheScore() {
		assertThat(readiness.get(owner, null).confirmed()).isFalse();
		jdbc.update("INSERT INTO candidate_profiles(user_id, verified_resume_facts) SELECT id, "
				+ "'{\"data\":{\"identity\":{},\"skills\":[\"Java\"],\"education\":[],\"experience\":[],\"projects\":[]}}'::jsonb "
				+ "FROM users WHERE email = ?", owner);
		UUID job = add("Java Developer", "Acme", "Pune", "FULL_TIME", "Java and SQL required.");

		var before = readiness.get(owner, job);
		var item = before.report().dimensions().stream().flatMap(d -> d.deductions().stream()).findFirst().orElseThrow();
		readiness.dismiss(owner, item.key());
		var after = readiness.get(owner, job);

		assertThat(after.report().total()).isEqualTo(before.report().total());
		assertThat(after.dismissed()).isEqualTo(1);
		assertThat(jdbc.queryForObject("SELECT (weights->>'skills')::int FROM readiness_rubrics WHERE version = ?",
				Integer.class, after.report().version())).isEqualTo(25);
		assertThatThrownBy(() -> readiness.get(other, job)).isInstanceOf(ApiException.class);
	}

	private UUID reminder(Instant due) {
		UUID job = add("Java Developer", "Acme", "Pune", "FULL_TIME", "Java.");
		var application = applications.create(owner, new ApplicationRequests.CreateRequest(job, ApplicationStage.APPLIED, null));
		return reminders.create(owner, new ApplicationReminderController.CreateRequest(application.id(), due,
				"Asia/Kolkata", "Follow up")).id();
	}

	private UUID add(String title, String company, String location, String type, String description) {
		return jobs.importJob(owner, new CandidateJobsService.JobImportRequest(
				"https://careers.example/jobs/" + UUID.randomUUID(), title, company, location, type, "ONSITE", description)).id();
	}

	private SearchRequest filter(String query, String location, String type, Integer experienceMax, Integer year, String sort) {
		return new SearchRequest(query, location, type, null, null, null, experienceMax, year, null, sort, 0, 20);
	}

	private SearchRequest page(int page, int size, String sort, String eligibility) {
		return new SearchRequest(null, null, null, null, null, null, null, null, eligibility, sort, page, size);
	}

	private List<String> titles(SearchRequest request) {
		return jobs.search(owner, request).items().stream().map(JobResponses.JobCard::title).toList();
	}

	private String candidate() {
		String email = "candidate-" + UUID.randomUUID() + "@example.com";
		users.save(new UserAccountEntity(UUID.randomUUID(), email, null, Instant.now()));
		return email;
	}
}
