package com.lumio.resume.api;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/resume/me/readiness")
public final class ResumeReadinessController {

	private final ResumeReadinessService service;

	public ResumeReadinessController(ResumeReadinessService service) {
		this.service = service;
	}

	@GetMapping
	public ResumeReadinessService.ReadinessResponse get(@AuthenticationPrincipal UserDetails user,
			@RequestParam(required = false) UUID jobId) {
		return service.get(email(user), jobId);
	}

	@PutMapping("/dismissals/{key}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void dismiss(@AuthenticationPrincipal UserDetails user, @PathVariable String key) {
		service.dismiss(email(user), key);
	}

	@DeleteMapping("/dismissals")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void restore(@AuthenticationPrincipal UserDetails user) {
		service.restoreAll(email(user));
	}

	private static String email(UserDetails user) {
		return user == null ? null : user.getUsername();
	}
}
