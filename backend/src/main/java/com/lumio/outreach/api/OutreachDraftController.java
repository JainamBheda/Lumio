package com.lumio.outreach.api;

import java.util.List;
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

import com.lumio.ai.api.AiGateway;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/outreach")
public final class OutreachDraftController {

	private final OutreachDraftService service;

	public OutreachDraftController(OutreachDraftService service) {
		this.service = service;
	}

	@GetMapping("/options")
	public AiGateway.Availability options(@AuthenticationPrincipal UserDetails user) {
		return service.options(email(user));
	}

	@GetMapping("/drafts")
	public List<OutreachResponses.Draft> list(@AuthenticationPrincipal UserDetails user) {
		return service.list(email(user));
	}

	@PostMapping("/drafts")
	@ResponseStatus(HttpStatus.CREATED)
	public OutreachResponses.Draft generate(@AuthenticationPrincipal UserDetails user,
			@Valid @RequestBody OutreachRequests.GenerateRequest request) {
		return service.generate(email(user), request);
	}

	@PostMapping("/drafts/{id}/regenerate")
	@ResponseStatus(HttpStatus.CREATED)
	public OutreachResponses.Draft regenerate(@AuthenticationPrincipal UserDetails user, @PathVariable UUID id,
			@RequestBody OutreachRequests.RegenerateRequest request) {
		return service.regenerate(email(user), id, request);
	}

	@PutMapping("/drafts/{id}")
	public OutreachResponses.Draft edit(@AuthenticationPrincipal UserDetails user, @PathVariable UUID id,
			@Valid @RequestBody OutreachRequests.EditRequest request) {
		return service.edit(email(user), id, request);
	}

	@DeleteMapping("/drafts/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void delete(@AuthenticationPrincipal UserDetails user, @PathVariable UUID id) {
		service.delete(email(user), id);
	}

	private static String email(UserDetails user) {
		return user == null ? null : user.getUsername();
	}
}
