package com.lumio.jobs.api;
import java.util.List;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController @RequestMapping("/api/v1/jobs") @Tag(name="jobs",description="Permitted job discovery and candidate saves")
public final class CandidateJobsController {
	private final CandidateJobsService service;
	private final com.lumio.common.analytics.ProductEvents events; private final com.lumio.auth.api.AccountIdentityService identity; public CandidateJobsController(CandidateJobsService service,com.lumio.common.analytics.ProductEvents events,com.lumio.auth.api.AccountIdentityService identity){this.service=service;this.events=events;this.identity=identity;}
	@GetMapping
	public CandidateJobsService.JobPage search(@AuthenticationPrincipal UserDetails user,
			@RequestParam(required = false) String query, @RequestParam(required = false) String location,
			@RequestParam(required = false) String employmentType, @RequestParam(required = false) String workMode,
			@RequestParam(required = false) String source, @RequestParam(required = false) Integer postedWithinDays,
			@RequestParam(required = false) Integer experienceMax, @RequestParam(required = false) Integer graduationYear,
			@RequestParam(required = false) String eligibility, @RequestParam(required = false) String sort,
			@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
		var result = service.search(email(user), new CandidateJobsService.SearchRequest(query, location, employmentType,
				workMode, source, postedWithinDays, experienceMax, graduationYear, eligibility, sort, page, size));
		events.record(identity.requireUserId(email(user)), com.lumio.common.analytics.ProductEvents.Name.JOB_SEARCH);
		return result;
	}
	@PostMapping("/imports") @ResponseStatus(org.springframework.http.HttpStatus.CREATED)
	public JobResponses.JobCard importJob(@AuthenticationPrincipal UserDetails user,@jakarta.validation.Valid @RequestBody ImportRequest request){
		return service.importJob(email(user),new CandidateJobsService.JobImportRequest(request.url(),request.title(),request.company(),request.location(),request.employmentType(),request.workMode(),request.description()));
	}
	@GetMapping("/saved") public List<JobResponses.JobCard> saved(@AuthenticationPrincipal UserDetails user){return service.saved(email(user));}
	@GetMapping("/{id}/analysis") public com.lumio.jobs.analysis.JobDescriptionAnalysisService.Analysis analysis(@AuthenticationPrincipal UserDetails user,@PathVariable UUID id){return service.analyze(email(user),id);}
	@GetMapping("/{id}") public JobResponses.JobDetail detail(@AuthenticationPrincipal UserDetails user,@PathVariable UUID id){return service.detail(email(user),id);}
	@PutMapping("/{id}/saved") @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT) public void save(@AuthenticationPrincipal UserDetails user,@PathVariable UUID id){service.save(email(user),id);events.record(identity.requireUserId(email(user)),com.lumio.common.analytics.ProductEvents.Name.JOB_SAVED);}
	@DeleteMapping("/{id}/saved") @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT) public void unsave(@AuthenticationPrincipal UserDetails user,@PathVariable UUID id){service.unsave(email(user),id);}
	private static String email(UserDetails u){return u==null?null:u.getUsername();}
	public record ImportRequest(@jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max=2048) String url,
		@jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max=200) String title,
		@jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max=180) String company,
		@jakarta.validation.constraints.Size(max=200) String location,
		@jakarta.validation.constraints.Size(max=24) String employmentType,
		@jakarta.validation.constraints.Size(max=24) String workMode,
		@jakarta.validation.constraints.Size(max=12000) String description) { }
}
