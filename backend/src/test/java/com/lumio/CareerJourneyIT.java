package com.lumio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import com.lumio.applications.api.ApplicationRequests;
import com.lumio.applications.api.ApplicationService;
import com.lumio.applications.domain.ApplicationStage;
import com.lumio.applications.reminders.ApplicationReminderController;
import com.lumio.applications.reminders.ApplicationReminderService;
import com.lumio.auth.infrastructure.UserAccountEntity;
import com.lumio.auth.infrastructure.UserAccountRepository;
import com.lumio.feedback.CandidateFeedbackController;
import com.lumio.feedback.CandidateFeedbackService;
import com.lumio.jobs.api.CandidateJobsService;
import com.lumio.jobs.api.CandidateJobsService.JobImportRequest;
import com.lumio.jobs.infrastructure.JobSourceEntity;
import com.lumio.jobs.infrastructure.JobSourceReferenceEntity;
import com.lumio.jobs.infrastructure.JobSourceReferenceRepository;
import com.lumio.jobs.infrastructure.JobSourceRepository;
import com.lumio.jobs.infrastructure.JobRepository;
import com.lumio.metrics.CandidateMetricsService;

@SpringBootTest
@Testcontainers
class CareerJourneyIT {
	@Container @ServiceConnection static PostgreSQLContainer<?> postgres=new PostgreSQLContainer<>("postgres:18");
	@Autowired UserAccountRepository users;@Autowired CandidateJobsService jobs;@Autowired ApplicationService applications;@Autowired ApplicationReminderService reminders;@Autowired CandidateFeedbackService feedback;@Autowired CandidateMetricsService metrics;@Autowired JobSourceRepository sources;@Autowired JobSourceReferenceRepository sourceReferences;@Autowired JobRepository jobRepository;

	@Test @Transactional void candidateCanImportTrackFollowUpAndRateAListing(){
		String email="journey-"+UUID.randomUUID()+"@example.com";users.save(new UserAccountEntity(UUID.randomUUID(),email,null,Instant.now()));
		var job=jobs.importJob(email,new JobImportRequest("https://careers.example/jobs/123","Junior Analyst","Example Labs","Remote","FULL_TIME","REMOTE","SQL is useful for this role."));
		assertThat(job.source()).isEqualTo("USER_SUBMITTED");assertThat(jobs.search(email, CandidateJobsService.SearchRequest.firstPage()).items()).extracting(v->v.id()).contains(job.id());
		var firstReference=sourceReferences.findAll().stream().filter(ref->ref.jobId().equals(job.id())).findFirst().orElseThrow();
		var canonical=jobRepository.findById(job.id()).orElseThrow();
		var secondSource=sources.save(new JobSourceEntity(UUID.randomUUID(),canonical.companyId(),users.findByEmail(email).orElseThrow().id(),"secondary-"+UUID.randomUUID()));
		sourceReferences.save(new JobSourceReferenceEntity(UUID.randomUUID(),job.id(),secondSource.id(),"other-provider-id",
			"https://careers.example/jobs/123?utm_source=partner","https://careers.example/jobs/123",null,Instant.EPOCH));
		assertThat(sourceReferences.findBySourceIdAndExternalId(secondSource.id(),"other-provider-id")).get()
			.extracting(ref->ref.jobId()).isEqualTo(job.id());
		assertThat(sourceReferences.countByJobIdAndStatus(job.id(),"ACTIVE")).isEqualTo(2);
		String otherEmail="other-"+UUID.randomUUID()+"@example.com";users.save(new UserAccountEntity(UUID.randomUUID(),otherEmail,null,Instant.now()));
		assertThat(jobs.search(otherEmail, CandidateJobsService.SearchRequest.firstPage()).items()).extracting(v->v.id()).doesNotContain(job.id());
		assertThatThrownBy(()->jobs.detail(otherEmail,job.id())).isInstanceOf(com.lumio.common.error.ApiException.class);
		var application=applications.create(email,new ApplicationRequests.CreateRequest(job.id(),ApplicationStage.SAVED,"Review the role"));
		application=applications.update(email,application.id(),new ApplicationRequests.UpdateRequest(ApplicationStage.APPLIED,"Applied manually"));
		assertThat(application.stage()).isEqualTo(ApplicationStage.APPLIED);assertThat(application.history()).hasSize(2);
		var reminder=reminders.create(email,new ApplicationReminderController.CreateRequest(application.id(),Instant.now().plusSeconds(86400),"Asia/Kolkata","Follow up tomorrow"));
		reminders.complete(email,reminder.id());
		feedback.submit(email,new CandidateFeedbackController.Request("MATCH_QUALITY",4,"Relevant role",job.id()));
		var summary=metrics.forUser(email);assertThat(summary.applicationsByStage()).containsEntry("APPLIED",1L);assertThat(summary.feedbackSubmitted()).isEqualTo(1);assertThat(summary.remindersOpen()).isZero();
	}
}
