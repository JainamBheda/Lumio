package com.lumio.profile.api;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/application-answers")
@Tag(name = "application-answers", description = "Answers the candidate keeps for application forms")
public class ApplicationAnswersController {

	private final ApplicationAnswersService answers;

	public ApplicationAnswersController(ApplicationAnswersService answers) {
		this.answers = answers;
	}

	@GetMapping
	@Operation(summary = "Get your saved answers and what your confirmed CV offers")
	public ApplicationAnswersService.Answers get(@AuthenticationPrincipal UserDetails principal) {
		return answers.get(email(principal));
	}

	@PutMapping
	@Operation(summary = "Save your usual answers; an empty one is cleared")
	public ApplicationAnswersService.Answers save(@AuthenticationPrincipal UserDetails principal,
			@Valid @RequestBody ApplicationAnswersService.DetailsRequest request) {
		return answers.saveDetails(email(principal), request);
	}

	@PostMapping("/saved")
	@Operation(summary = "Save the answer to one question, replacing the one kept for it")
	public ApplicationAnswersService.SavedAnswer saveAnswer(@AuthenticationPrincipal UserDetails principal,
			@Valid @RequestBody ApplicationAnswersService.SaveAnswerRequest request) {
		return answers.saveAnswer(email(principal), request);
	}

	@DeleteMapping("/saved/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(summary = "Delete one saved answer")
	public void deleteAnswer(@AuthenticationPrincipal UserDetails principal, @PathVariable UUID id) {
		answers.deleteAnswer(email(principal), id);
	}

	private static String email(UserDetails principal) {
		return principal == null ? null : principal.getUsername();
	}
}
