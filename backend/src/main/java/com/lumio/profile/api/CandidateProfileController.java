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

	private final com.lumio.common.analytics.ProductEvents events;
	private final com.lumio.auth.api.AccountIdentityService identity;
	private final MatchProfileService matchProfiles;

	public CandidateProfileController(CandidateProfileService service, com.lumio.common.analytics.ProductEvents events,
			com.lumio.auth.api.AccountIdentityService identity, MatchProfileService matchProfiles) {
		this.service = service;
		this.events = events;
		this.identity = identity;
		this.matchProfiles = matchProfiles;
	}

	@GetMapping
	@Operation(summary = "Get the current user's profile and onboarding progress")
	public ProfileResponse get(@AuthenticationPrincipal UserDetails principal) {
		return service.get(principal == null ? null : principal.getUsername());
	}

	@PutMapping
	@Operation(summary = "Save the current user's profile and onboarding progress")
	public ProfileResponse save(@AuthenticationPrincipal UserDetails principal,
			@Valid @RequestBody SaveProfileRequest request) {
		String email = principal == null ? null : principal.getUsername();
		boolean wasComplete = service.get(email).complete();
		ProfileResponse saved = service.save(email, request);
		if (!wasComplete && saved.complete()) {
			events.record(identity.requireUserId(email), com.lumio.common.analytics.ProductEvents.Name.ONBOARDING_COMPLETED);
		}
		return saved;
	}

	@GetMapping("/resume-facts")
	@Operation(summary = "Get candidate-confirmed resume facts")
	public JsonNode resumeFacts(@AuthenticationPrincipal UserDetails principal) {
		return service.getVerifiedResumeFacts(principal == null ? null : principal.getUsername());
	}

	@GetMapping("/match-profile")
	@Operation(summary = "Get the profile used for matching: confirmed resume facts, derived values and your changes")
	public MatchProfileService.MatchProfile matchProfile(@AuthenticationPrincipal UserDetails principal) {
		return matchProfiles.get(principal == null ? null : principal.getUsername());
	}

	@PutMapping("/match-profile")
	@Operation(summary = "Save your changes to the profile used for matching")
	public MatchProfileService.MatchProfile saveMatchProfile(@AuthenticationPrincipal UserDetails principal,
			@Valid @RequestBody MatchProfileService.SaveRequest request) {
		return matchProfiles.save(principal == null ? null : principal.getUsername(), request);
	}

	@GetMapping("/checklist")
	@Operation(summary = "Get the getting-started checklist state")
	public MatchProfileService.Checklist checklist(@AuthenticationPrincipal UserDetails principal) {
		return matchProfiles.checklist(principal == null ? null : principal.getUsername());
	}

	public record ChecklistRequest(boolean dismissed) { }

	@PutMapping("/checklist")
	@Operation(summary = "Hide or show the getting-started checklist")
	public MatchProfileService.Checklist saveChecklist(@AuthenticationPrincipal UserDetails principal,
			@RequestBody ChecklistRequest request) {
		return matchProfiles.dismissChecklist(principal == null ? null : principal.getUsername(), request.dismissed());
	}
}
