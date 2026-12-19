package com.lumio.applications.api;
import java.util.List; import java.util.UUID;
import org.springframework.http.HttpStatus; import org.springframework.stereotype.Service; import org.springframework.transaction.annotation.Transactional;
import com.lumio.applications.domain.ApplicationStage; import com.lumio.applications.infrastructure.*;
import com.lumio.auth.api.AccountIdentityService; import com.lumio.common.error.ApiException; import com.lumio.common.error.ErrorCodes;
import com.lumio.jobs.api.JobCatalogService;

@Service
public class ApplicationService {
	private final ApplicationRepository applications; private final ApplicationEventRepository events; private final AccountIdentityService identity; private final JobCatalogService jobs;
	private final com.lumio.common.analytics.ProductEvents analytics;
	public ApplicationService(ApplicationRepository a,ApplicationEventRepository e,AccountIdentityService i,JobCatalogService j,com.lumio.common.analytics.ProductEvents analytics){applications=a;events=e;identity=i;jobs=j;this.analytics=analytics;}
	@Transactional public ApplicationResponses.Application create(String email,ApplicationRequests.CreateRequest request){
		UUID owner=identity.requireUserId(email); if(request.jobId()==null)throw invalid(); var existing=applications.findByUserIdAndJobId(owner,request.jobId()); if(existing.isPresent())return response(existing.get());
		jobs.get(request.jobId(),owner); ApplicationStage stage=request.stage()==null?ApplicationStage.SAVED:request.stage();
		var entity=new ApplicationEntity(UUID.randomUUID(),owner,request.jobId(),stage,clean(request.notes())); applications.save(entity);
		events.save(new ApplicationEventEntity(UUID.randomUUID(),entity.id(),null,stage.name(),"Application created.")); analytics.record(owner,com.lumio.common.analytics.ProductEvents.Name.APPLICATION_CREATED); return response(entity);
	}
	/** The candidate sent an application email: the job is tracked as applied. One already applied to, or further on, is left as it is. */
	@Transactional public void recordEmailSent(UUID owner,UUID jobId){recordApplied(owner,jobId,"Added when you sent your application email.","Moved when you sent your application email.");}
	/** The candidate said they submitted the employer's form. The same rule: a later stage is never moved back. */
	@Transactional public void recordFormSubmitted(UUID owner,UUID jobId){recordApplied(owner,jobId,"Added when you said you submitted the application form.","Moved when you said you submitted the application form.");}
	/** Where a job is in the candidate's tracker; empty when it isn't there. */
	@Transactional(readOnly=true) public java.util.Optional<String> stage(UUID owner,UUID jobId){return applications.findByUserIdAndJobId(owner,jobId).map(a->a.stage().name());}
	/** Listings the candidate tracks, at any stage. */
	@Transactional(readOnly=true) public List<UUID> trackedJobs(UUID owner){return applications.findByUserIdOrderByUpdatedAtDesc(owner).stream().map(ApplicationEntity::jobId).toList();}
	private void recordApplied(UUID owner,UUID jobId,String added,String moved){
		var existing=applications.findByUserIdAndJobId(owner,jobId);
		if(existing.isEmpty()){
			var entity=new ApplicationEntity(UUID.randomUUID(),owner,jobId,ApplicationStage.APPLIED,null);applications.save(entity);
			events.save(new ApplicationEventEntity(UUID.randomUUID(),entity.id(),null,ApplicationStage.APPLIED.name(),added));
			analytics.record(owner,com.lumio.common.analytics.ProductEvents.Name.APPLICATION_CREATED);return;
		}
		var entity=existing.get();var before=entity.stage();
		if(before!=ApplicationStage.SAVED&&before!=ApplicationStage.PREPARING)return;
		entity.change(ApplicationStage.APPLIED,null);
		events.save(new ApplicationEventEntity(UUID.randomUUID(),entity.id(),before.name(),ApplicationStage.APPLIED.name(),moved));
	}
	@Transactional(readOnly=true) public List<ApplicationResponses.Application> list(String email){UUID owner=identity.requireUserId(email);return applications.findByUserIdOrderByUpdatedAtDesc(owner).stream().map(this::response).toList();}
	@Transactional public ApplicationResponses.Application update(String email,UUID id,ApplicationRequests.UpdateRequest request){
		UUID owner=identity.requireUserId(email);var entity=applications.findByIdAndUserId(id,owner).orElseThrow(ApplicationService::notFound);
		if(request.stage()==null)throw invalid();var before=entity.stage();if(before!=request.stage()&&!allowed(before,request.stage()))throw transition();
		entity.change(request.stage(),clean(request.notes())); if(before!=request.stage())events.save(new ApplicationEventEntity(UUID.randomUUID(),id,before.name(),request.stage().name(),null));return response(entity);
	}
	/** Corrects the latest change by recording another one; earlier events are never altered. */
	@Transactional public ApplicationResponses.Application undo(String email,UUID id){
		UUID owner=identity.requireUserId(email);var entity=applications.findByIdAndUserId(id,owner).orElseThrow(ApplicationService::notFound);
		ApplicationStage previous=previousStage(entity);if(previous==null)throw transition();
		ApplicationStage current=entity.stage();entity.revert(previous);
		events.save(new ApplicationEventEntity(UUID.randomUUID(),id,current.name(),previous.name(),"Reverted the previous change."));
		return response(entity);
	}
	/** The stage before the latest change, unless that change was itself a revert. */
	private ApplicationStage previousStage(ApplicationEntity a){
		var all=events.findByApplicationIdOrderByCreatedAtAsc(a.id());if(all.isEmpty())return null;
		var last=all.get(all.size()-1);
		if(last.fromStage()==null||!last.toStage().equals(a.stage().name())||"Reverted the previous change.".equals(last.note()))return null;
		return ApplicationStage.valueOf(last.fromStage());
	}
	@Transactional public void delete(String email,UUID id){UUID owner=identity.requireUserId(email);var entity=applications.findByIdAndUserId(id,owner).orElseThrow(ApplicationService::notFound);applications.delete(entity);}
	private ApplicationResponses.Application response(ApplicationEntity a){
		var history=events.findByApplicationIdOrderByCreatedAtAsc(a.id()).stream().map(e->new ApplicationResponses.Event(e.id(),e.fromStage(),e.toStage(),e.note(),e.createdAt())).toList();
		var allowedNext=java.util.Arrays.stream(ApplicationStage.values()).filter(next->a.stage().canTransitionTo(next)).toList();
		return new ApplicationResponses.Application(a.id(),a.stage(),a.appliedAt(),a.notes(),a.createdAt(),a.updatedAt(),jobs.get(a.jobId(),a.userId()),history,allowedNext,previousStage(a)!=null);
	}
	private static boolean allowed(ApplicationStage from,ApplicationStage to){return from.canTransitionTo(to);}
	private static String clean(String n){return n==null?null:n.strip();}
	private static ApiException invalid(){return new ApiException(400,ErrorCodes.VALIDATION_FAILED,"Invalid application","The application request is invalid.");}
	private static ApiException transition(){return new ApiException(409,ErrorCodes.CONFLICT,"Invalid stage change","This application cannot move to the requested stage.");}
	private static ApiException notFound(){return new ApiException(HttpStatus.NOT_FOUND.value(),ErrorCodes.NOT_FOUND,"Application not found","The requested application is unavailable.");}
}
