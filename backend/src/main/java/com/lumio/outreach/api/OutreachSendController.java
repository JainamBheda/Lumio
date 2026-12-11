package com.lumio.outreach.api;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;

/** Sending ready emails from the candidate's Gmail. Every email here was chosen by the candidate with a click. */
@RestController
@RequestMapping("/api/v1/outreach")
public final class OutreachSendController {

	private final EmailSendService sends;

	public OutreachSendController(EmailSendService sends) {
		this.sends = sends;
	}

	@GetMapping("/sends")
	public OutreachResponses.SendQueue queue(@AuthenticationPrincipal UserDetails user) {
		return sends.state(email(user));
	}

	/** Queues the chosen ready emails; they go out one at a time, spaced apart. */
	@PostMapping("/sends")
	@ResponseStatus(HttpStatus.ACCEPTED)
	public OutreachResponses.Sends send(@AuthenticationPrincipal UserDetails user,
			@Valid @RequestBody OutreachRequests.SendRequest request) {
		return sends.send(email(user), request);
	}

	@PostMapping("/sends/resume")
	public OutreachResponses.SendQueue resume(@AuthenticationPrincipal UserDetails user) {
		return sends.resume(email(user));
	}

	@PostMapping("/drafts/{id}/cancel-send")
	public OutreachResponses.Draft cancel(@AuthenticationPrincipal UserDetails user, @PathVariable UUID id) {
		return sends.cancel(email(user), id);
	}

	/** The candidate saw a bounce for this email in their inbox. */
	@PostMapping("/drafts/{id}/bounced")
	public OutreachResponses.Draft bounced(@AuthenticationPrincipal UserDetails user, @PathVariable UUID id) {
		return sends.bounced(email(user), id);
	}

	private static String email(UserDetails user) {
		return user == null ? null : user.getUsername();
	}
}
