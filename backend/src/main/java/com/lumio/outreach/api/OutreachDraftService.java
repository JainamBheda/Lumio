package com.lumio.outreach.api;
import java.time.Instant; import java.util.List; import java.util.UUID;
import org.springframework.http.HttpStatus; import org.springframework.stereotype.Service; import org.springframework.transaction.annotation.Transactional;
import com.lumio.ai.api.OutreachDraftProvider; import com.lumio.auth.api.AccountIdentityService; import com.lumio.common.error.ApiException; import com.lumio.common.error.ErrorCodes;
import com.lumio.jobs.api.JobCatalogService; import com.lumio.outreach.infrastructure.*; import com.lumio.profile.api.CandidateProfileService;
import com.lumio.ai.api.AiUsageService;
import tools.jackson.databind.JsonNode;
@Service
public class OutreachDraftService {
	private final OutreachDraftRepository drafts; private final AccountIdentityService identity; private final JobCatalogService jobs; private final CandidateProfileService profiles; private final OutreachDraftProvider gemini;private final AiUsageService usage;
	public OutreachDraftService(OutreachDraftRepository d,AccountIdentityService i,JobCatalogService j,CandidateProfileService p,OutreachDraftProvider g,AiUsageService usage){drafts=d;identity=i;jobs=j;profiles=p;gemini=g;this.usage=usage;}
	@Transactional public OutreachResponses.Draft generate(String email,OutreachRequests.GenerateRequest request){
		UUID owner=identity.requireUserId(email); if(!request.consentToGemini())throw new ApiException(400,ErrorCodes.VALIDATION_FAILED,"Consent required","Confirm consent before sending candidate details to Gemini.");usage.requireGenerationAllowed(owner);
		String type=request.draftType()==null?"EMAIL":request.draftType().toUpperCase(java.util.Locale.ROOT);if(!List.of("EMAIL","COVER_LETTER","REFERRAL_REQUEST").contains(type))throw new ApiException(400,ErrorCodes.VALIDATION_FAILED,"Invalid draft type","Choose a supported draft type.");
		var job=jobs.get(request.jobId(),owner); JsonNode facts=profiles.getVerifiedResumeFacts(email).path("data"); List<String> skills=skills(facts);
		if(skills.isEmpty())throw new ApiException(409,ErrorCodes.CONFLICT,"Resume facts required","Confirm your resume details before generating an outreach draft.");
		String name=profiles.get(email).fullName();OutreachDraftProvider.Generation generated;try{generated=gemini.generate(type,name,skills,job.job().title(),job.job().company(),job.description());}catch(RuntimeException error){usage.recordFailedAttempt(owner);throw error;}
		usage.record(owner,generated);
		var draft=drafts.save(new OutreachDraftEntity(UUID.randomUUID(),owner,request.jobId(),type,generated.content(),Instant.now(),generated.model(),generated.promptVersion()));return response(draft);
	}
	@Transactional(readOnly=true) public List<OutreachResponses.Draft> list(String email){UUID owner=identity.requireUserId(email);return drafts.findByUserIdOrderByUpdatedAtDesc(owner).stream().map(this::response).toList();}
	@Transactional public OutreachResponses.Draft edit(String email,UUID id,OutreachRequests.EditRequest request){UUID owner=identity.requireUserId(email);var draft=drafts.findByIdAndUserId(id,owner).orElseThrow(OutreachDraftService::notFound);draft.update(request.content().strip());return response(draft);}
	@Transactional public void delete(String email,UUID id){UUID owner=identity.requireUserId(email);var draft=drafts.findByIdAndUserId(id,owner).orElseThrow(OutreachDraftService::notFound);drafts.delete(draft);}
	private static List<String> skills(JsonNode facts){var out=new java.util.ArrayList<String>();JsonNode n=facts.path("skills");if(n.isArray())n.forEach(s->{if(s.isTextual()&&!s.asString().isBlank())out.add(s.asString());});return out.stream().distinct().limit(30).toList();}
	private OutreachResponses.Draft response(OutreachDraftEntity d){return new OutreachResponses.Draft(d.id(),d.jobId(),d.draftType(),d.content(),d.createdAt(),d.updatedAt(),d.aiModel(),d.promptVersion());}
	private static ApiException notFound(){return new ApiException(HttpStatus.NOT_FOUND.value(),ErrorCodes.NOT_FOUND,"Draft not found","The requested draft is unavailable.");}
}
