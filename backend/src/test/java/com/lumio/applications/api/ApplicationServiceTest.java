package com.lumio.applications.api;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import java.util.Optional; import java.util.UUID;
import org.junit.jupiter.api.Test;
import com.lumio.applications.domain.ApplicationStage; import com.lumio.applications.infrastructure.ApplicationEntity; import com.lumio.applications.infrastructure.ApplicationEventRepository; import com.lumio.applications.infrastructure.ApplicationRepository;
import com.lumio.auth.api.AccountIdentityService; import com.lumio.common.error.ApiException; import com.lumio.jobs.api.JobCatalogService;
class ApplicationServiceTest {
	@Test void anotherCandidateCannotUpdateOrDeleteAnApplication(){
		var applications=mock(ApplicationRepository.class);var events=mock(ApplicationEventRepository.class);var identity=mock(AccountIdentityService.class);var jobs=mock(JobCatalogService.class);
		UUID otherOwner=UUID.randomUUID(),applicationId=UUID.randomUUID();when(identity.requireUserId("other@example.com")).thenReturn(otherOwner);
		when(applications.findByIdAndUserId(applicationId,otherOwner)).thenReturn(Optional.empty());var service=new ApplicationService(applications,events,identity,jobs,mock(com.lumio.common.analytics.ProductEvents.class));
		assertThatThrownBy(()->service.update("other@example.com",applicationId,new ApplicationRequests.UpdateRequest(com.lumio.applications.domain.ApplicationStage.APPLIED,null))).isInstanceOf(ApiException.class);
		assertThatThrownBy(()->service.delete("other@example.com",applicationId)).isInstanceOf(ApiException.class);
		verify(applications,never()).delete(any());verify(events,never()).save(any());
	}
	@Test void aSentEmailTracksTheJobAsAppliedAndLeavesLaterStagesAlone(){
		var applications=mock(ApplicationRepository.class);var events=mock(ApplicationEventRepository.class);var analytics=mock(com.lumio.common.analytics.ProductEvents.class);
		UUID owner=UUID.randomUUID(),untracked=UUID.randomUUID(),saved=UUID.randomUUID(),interviewing=UUID.randomUUID();
		var savedApplication=new ApplicationEntity(UUID.randomUUID(),owner,saved,ApplicationStage.SAVED,"My notes");
		var interview=new ApplicationEntity(UUID.randomUUID(),owner,interviewing,ApplicationStage.INTERVIEW,null);
		when(applications.findByUserIdAndJobId(owner,saved)).thenReturn(Optional.of(savedApplication));
		when(applications.findByUserIdAndJobId(owner,interviewing)).thenReturn(Optional.of(interview));
		var service=new ApplicationService(applications,events,mock(AccountIdentityService.class),mock(JobCatalogService.class),analytics);

		service.recordEmailSent(owner,untracked);
		verify(applications).save(argThat(a->a.jobId().equals(untracked)&&a.stage()==ApplicationStage.APPLIED&&a.appliedAt()!=null));
		verify(events).save(argThat(e->e.fromStage()==null&&e.toStage().equals("APPLIED")));

		service.recordEmailSent(owner,saved);
		assertThat(savedApplication.stage()).isEqualTo(ApplicationStage.APPLIED);assertThat(savedApplication.appliedAt()).isNotNull();assertThat(savedApplication.notes()).isEqualTo("My notes");
		verify(events).save(argThat(e->"SAVED".equals(e.fromStage())&&e.toStage().equals("APPLIED")));

		service.recordEmailSent(owner,interviewing);service.recordEmailSent(owner,saved);
		assertThat(interview.stage()).isEqualTo(ApplicationStage.INTERVIEW);
		verify(events,times(2)).save(any());verify(applications,times(1)).save(any());
	}
}
