package com.lumio.admin;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.lumio.common.security.AdminAuthorizationService;
import com.lumio.jobs.api.JobReportService;

@RestController
@RequestMapping("/api/v1/admin/job-reports")
public class ModerationController {

	private final AdminAuthorizationService authorization;
	private final JobReportService reports;

	public ModerationController(AdminAuthorizationService authorization, JobReportService reports) {
		this.authorization = authorization;
		this.reports = reports;
	}

	@GetMapping
	public List<JobReportService.Report> open(@AuthenticationPrincipal UserDetails user) {
		authorization.requireAdmin(user == null ? null : user.getUsername());
		return reports.open();
	}

	@PostMapping("/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void resolve(@AuthenticationPrincipal UserDetails user, @PathVariable UUID id, @RequestParam boolean remove) {
		authorization.requireAdmin(user == null ? null : user.getUsername());
		reports.resolve(id, remove);
	}
}
