package com.lumio.admin;

import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import com.lumio.common.security.AdminAuthorizationService;
import com.lumio.jobs.api.JobSourceOperationsService;

@RestController @RequestMapping("/api/v1/admin/job-sources")
public class JobSourceAdminController {
	private final AdminAuthorizationService authorization;private final JobSourceOperationsService operations;
	public JobSourceAdminController(AdminAuthorizationService a,JobSourceOperationsService operations){authorization=a;this.operations=operations;}
	@GetMapping public java.util.List<JobSourceOperationsService.SourceHealth> list(@AuthenticationPrincipal UserDetails user){authorization.requireAdmin(email(user));return operations.list();}
	@PostMapping("/{id}/sync") public JobSourceOperationsService.SourceHealth sync(@AuthenticationPrincipal UserDetails user,@PathVariable UUID id){authorization.requireAdmin(email(user));return operations.sync(id);}
	@PostMapping("/{id}/disable") public void disable(@AuthenticationPrincipal UserDetails user,@PathVariable UUID id){authorization.requireAdmin(email(user));operations.disable(id);}
	private static String email(UserDetails user){return user==null?null:user.getUsername();}
}
