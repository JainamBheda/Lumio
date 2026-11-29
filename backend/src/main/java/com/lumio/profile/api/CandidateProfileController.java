package com.lumio.profile.api;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.lumio.profile.api.CandidateProfileRequests.SaveProfileRequest;
import com.lumio.profile.api.CandidateProfileResponses.ProfileResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import tools.jackson.databind.JsonNode;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/profile/me")
@Tag(name = "profile", description = "Candidate profile onboarding")
public final class CandidateProfileController {
	private final CandidateProfileService service;

	public CandidateProfileController(CandidateProfileService service) { this.service = service; }

	@GetMapping
	@Operation(summary = "Get the current user's profile and onboarding progress")
	public ProfileResponse get(@AuthenticationPrincipal UserDetails principal) {
		return service.get(principal == null ? null : principal.getUsername());
	}

	@PutMapping
	@Operation(summary = "Save the current user's profile and onboarding progress")
	public ProfileResponse save(@AuthenticationPrincipal UserDetails principal,
			@Valid @RequestBody SaveProfileRequest request) {
		return service.save(principal == null ? null : principal.getUsername(), request);
	}

	@GetMapping("/resume-facts")
	@Operation(summary = "Get candidate-confirmed resume facts")
	public JsonNode resumeFacts(@AuthenticationPrincipal UserDetails principal) {
		return service.getVerifiedResumeFacts(principal == null ? null : principal.getUsername());
	}
}
