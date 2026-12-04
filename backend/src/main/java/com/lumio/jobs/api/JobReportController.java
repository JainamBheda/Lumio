package com.lumio.jobs.api;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/jobs")
public class JobReportController {

	private final JobReportService reports;

	public JobReportController(JobReportService reports) {
		this.reports = reports;
	}

	@PostMapping("/{id}/reports")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void report(@AuthenticationPrincipal UserDetails user, @PathVariable UUID id, @RequestBody Request request) {
		reports.report(user == null ? null : user.getUsername(), id, String.valueOf(request.reason()), request.note());
	}

	public record Request(String reason, String note) { }
}
