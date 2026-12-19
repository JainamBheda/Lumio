package com.lumio.autofill.api;

import java.util.UUID;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.lumio.profile.api.ApplicationAnswersService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/** Everything under this path signs in with the extension key, never with a session. See {@code SecurityConfig}. */
@RestController
@RequestMapping("/api/v1/extension")
@Tag(name = "extension", description = "The browser extension's form helper")
public class AutofillController {

	private final AutofillService autofill;

	public AutofillController(AutofillService autofill) {
		this.autofill = autofill;
	}

	@GetMapping("/me")
	@Operation(summary = "The account this key belongs to")
	public AutofillService.Me me(@AuthenticationPrincipal UserDetails account) {
		return new AutofillService.Me(account.getUsername());
	}

	@PostMapping("/form")
	@Operation(summary = "Your answers for the form on this page, and the listing if it is known")
	public AutofillService.Form form(@AuthenticationPrincipal UserDetails account,
			@Valid @RequestBody AutofillService.FormRequest request) {
		return autofill.form(account.getUsername(), request);
	}

	@GetMapping("/cv")
	@Operation(summary = "Your CV file, to attach to the form; with a listing, your confirmed CV ordered for it")
	public AutofillService.CvContent cv(@AuthenticationPrincipal UserDetails account, @RequestParam(required = false) UUID jobId) {
		return jobId == null ? autofill.cv(account.getUsername()) : autofill.cv(account.getUsername(), jobId);
	}

	@PostMapping("/answers")
	@Operation(summary = "Keep an answer you typed on a form")
	public AutofillService.SavedAnswer keep(@AuthenticationPrincipal UserDetails account,
			@Valid @RequestBody ApplicationAnswersService.SaveAnswerRequest request) {
		return autofill.keep(account.getUsername(), request);
	}

	@PostMapping("/applied")
	@Operation(summary = "Record an application you sent")
	public AutofillService.Job applied(@AuthenticationPrincipal UserDetails account,
			@Valid @RequestBody AutofillService.AppliedRequest request) {
		return autofill.applied(account.getUsername(), request);
	}
}
