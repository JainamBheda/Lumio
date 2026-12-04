package com.lumio.admin;

import java.util.UUID;
import java.time.Instant;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import com.lumio.common.security.AdminAuthorizationService;
import com.lumio.jobs.api.JobSourceOperationsService;
import com.lumio.jobs.api.IngestionOperations;

@RestController @RequestMapping("/api/v1/admin/job-sources")
public class JobSourceAdminController {
	private final AdminAuthorizationService authorization;private final JobSourceOperationsService operations;private final IngestionOperations runs;
	public JobSourceAdminController(AdminAuthorizationService a,JobSourceOperationsService operations,IngestionOperations runs){authorization=a;this.operations=operations;this.runs=runs;}
	@GetMapping public java.util.List<JobSourceOperationsService.SourceHealth> list(@AuthenticationPrincipal UserDetails user){authorization.requireAdmin(email(user));return operations.list();}
	@GetMapping("/needs-review") public java.util.List<JobSourceOperationsService.ReviewItem> needsReview(@AuthenticationPrincipal UserDetails user){authorization.requireAdmin(email(user));return operations.needsReview();}
	@PostMapping("/needs-review/{jobId}/approve") @ResponseStatus(HttpStatus.NO_CONTENT) public void approve(@AuthenticationPrincipal UserDetails user,@PathVariable UUID jobId){authorization.requireAdmin(email(user));operations.approve(jobId);}
	@PostMapping("/{id}/sync") public IngestionOperations.RunSummary sync(@AuthenticationPrincipal UserDetails user,@PathVariable UUID id){authorization.requireAdmin(email(user));return runs.get(runs.trigger(id));}
	@PostMapping("/{id}/disable") @ResponseStatus(HttpStatus.NO_CONTENT) public void disable(@AuthenticationPrincipal UserDetails user,@PathVariable UUID id){authorization.requireAdmin(email(user));operations.disable(id);}
	@PostMapping("/{id}/enable") @ResponseStatus(HttpStatus.NO_CONTENT) public void enable(@AuthenticationPrincipal UserDetails user,@PathVariable UUID id){authorization.requireAdmin(email(user));operations.enable(id);}
	@GetMapping("/ingestion-runs") public List<IngestionOperations.RunSummary> runs(@AuthenticationPrincipal UserDetails user,@RequestParam(required=false) UUID sourceId,@RequestParam(required=false) String status,@RequestParam(required=false) Instant from,@RequestParam(required=false) Instant to,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="25") int size){authorization.requireAdmin(email(user));if(page<0||size<1||size>100)throw new IllegalArgumentException("Invalid pagination");return runs.list(sourceId,status,from,to,page,size);}
	@GetMapping("/ingestion-runs/{runId}") public IngestionOperations.RunSummary run(@AuthenticationPrincipal UserDetails user,@PathVariable UUID runId){authorization.requireAdmin(email(user));return runs.get(runId);}
	@PostMapping("/{id}/ingestion-runs") public IngestionOperations.RunSummary trigger(@AuthenticationPrincipal UserDetails user,@PathVariable UUID id){authorization.requireAdmin(email(user));return runs.get(runs.trigger(id));}
	@PostMapping("/ingestion-runs/{runId}/retry") public IngestionOperations.RunSummary retry(@AuthenticationPrincipal UserDetails user,@PathVariable UUID runId){authorization.requireAdmin(email(user));return runs.get(runs.retry(runId));}
	private static String email(UserDetails user){return user==null?null:user.getUsername();}
}
