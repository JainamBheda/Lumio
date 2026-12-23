package com.lumio.resume.api;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.lumio.resume.api.ResumeExtractionRequests.SaveReviewRequest;
import com.lumio.resume.domain.CvPolisher;
import com.lumio.resume.domain.ResumeExtractionSchema.ResumeExtraction;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/** Session-authenticated extraction and candidate review endpoints for the active resume. */
@RestController
@RequestMapping("/api/v1/resume/me/extraction")
@Tag(name = "Resume extraction", description = "Private deterministic extraction and candidate confirmation")
public final class ResumeExtractionController {
	private final ResumeStructuredExtractionService service;
	public ResumeExtractionController(ResumeStructuredExtractionService service) { this.service = service; }

	@PostMapping
	@Operation(summary = "Start or retrieve deterministic extraction for the active resume")
	public ResponseEntity<ResumeExtraction> start(@AuthenticationPrincipal UserDetails principal) {
		return ResponseEntity.status(HttpStatus.OK).body(service.start(principal == null ? null : principal.getUsername()));
	}

	@GetMapping
	@Operation(summary = "Get extraction output, evidence, and candidate review progress")
	public ResumeExtraction get(@AuthenticationPrincipal UserDetails principal) {
		return service.get(principal == null ? null : principal.getUsername());
	}

	@PutMapping("/review")
	@Operation(summary = "Save candidate edits separately from parser output")
	public ResumeExtraction review(@AuthenticationPrincipal UserDetails principal,
			@RequestBody SaveReviewRequest request) {
		return service.saveReview(principal == null ? null : principal.getUsername(), request.reviewData());
	}

	@PutMapping("/confirmed")
	@Operation(summary = "Correct confirmed details and confirm them again in one step")
	public ResumeExtraction correct(@AuthenticationPrincipal UserDetails principal,
			@RequestBody SaveReviewRequest request) {
		return service.correct(principal == null ? null : principal.getUsername(), request.reviewData());
	}

	@GetMapping("/suggestions")
	@Operation(summary = "Wording fixes to accept or ignore; fixed rules, no AI, and nothing is changed")
	public List<CvPolisher.Suggestion> suggestions(@AuthenticationPrincipal UserDetails principal) {
		return service.suggestions(principal == null ? null : principal.getUsername());
	}

	@PostMapping("/reopen")
	@Operation(summary = "Reopen a confirmed review for corrections")
	public ResumeExtraction reopen(@AuthenticationPrincipal UserDetails principal) {
		return service.reopen(principal == null ? null : principal.getUsername());
	}

	@PostMapping("/confirm")
	@Operation(summary = "Confirm reviewed data and promote it into candidate profile facts")
	public ResumeExtraction confirm(@AuthenticationPrincipal UserDetails principal) {
		return service.confirm(principal == null ? null : principal.getUsername());
	}
}
