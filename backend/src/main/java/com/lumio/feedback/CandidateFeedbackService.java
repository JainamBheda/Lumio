package com.lumio.feedback;
import java.util.UUID;import org.springframework.stereotype.Service;import org.springframework.transaction.annotation.Transactional;import com.lumio.auth.api.AccountIdentityService;import com.lumio.common.error.ApiException;import com.lumio.common.error.ErrorCodes;import com.lumio.jobs.api.JobVisibilityService;
@Service public class CandidateFeedbackService{
	private final CandidateFeedbackRepository feedback;private final AccountIdentityService identity;private final JobVisibilityService jobs;
	public CandidateFeedbackService(CandidateFeedbackRepository f,AccountIdentityService i,JobVisibilityService j){feedback=f;identity=i;jobs=j;}
	@Transactional public void submit(String email,CandidateFeedbackController.Request request){UUID owner=identity.requireUserId(email);if(request.jobId()!=null&&!jobs.visibleTo(request.jobId(),owner))throw new ApiException(404,ErrorCodes.NOT_FOUND,"Job not found","The requested job is unavailable.");feedback.save(new CandidateFeedbackEntity(UUID.randomUUID(),owner,request.jobId(),request.category(),request.rating(),request.comment()==null?null:request.comment().strip()));}
}
