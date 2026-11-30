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
	public CandidateJobsController(CandidateJobsService service){this.service=service;}
	@GetMapping public List<JobResponses.JobCard> search(@AuthenticationPrincipal UserDetails user,@RequestParam(required=false)String query,
		@RequestParam(required=false)String location,@RequestParam(required=false)String employmentType,@RequestParam(required=false)String workMode){return service.search(email(user),query,location,employmentType,workMode);}
	@GetMapping("/saved") public List<JobResponses.JobCard> saved(@AuthenticationPrincipal UserDetails user){return service.saved(email(user));}
	@GetMapping("/{id}") public JobResponses.JobDetail detail(@AuthenticationPrincipal UserDetails user,@PathVariable UUID id){return service.detail(email(user),id);}
	@PutMapping("/{id}/saved") @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT) public void save(@AuthenticationPrincipal UserDetails user,@PathVariable UUID id){service.save(email(user),id);}
	@DeleteMapping("/{id}/saved") @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT) public void unsave(@AuthenticationPrincipal UserDetails user,@PathVariable UUID id){service.unsave(email(user),id);}
	private static String email(UserDetails u){return u==null?null:u.getUsername();}
}
