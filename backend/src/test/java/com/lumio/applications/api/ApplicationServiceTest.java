package com.lumio.applications.api;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import java.util.Optional; import java.util.UUID;
import org.junit.jupiter.api.Test;
import com.lumio.applications.infrastructure.ApplicationEventRepository; import com.lumio.applications.infrastructure.ApplicationRepository;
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
}
