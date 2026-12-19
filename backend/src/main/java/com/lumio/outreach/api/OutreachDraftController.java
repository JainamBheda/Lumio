package com.lumio.outreach.api;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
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
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import com.lumio.ai.api.AiGateway;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/outreach")
public final class OutreachDraftController {

	private final OutreachDraftService service;
	private final DraftBatchService batches;
	private final EmailDraftService emails;
	private final FollowUpService followUps;

	public OutreachDraftController(OutreachDraftService service, DraftBatchService batches, EmailDraftService emails,
			FollowUpService followUps) {
		this.service = service;
		this.batches = batches;
		this.emails = emails;
		this.followUps = followUps;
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

	/** The listings that already have a styled email, with that email's id and status. */
	@GetMapping("/drafted-jobs")
	public List<OutreachResponses.DraftedJob> draftedJobs(@AuthenticationPrincipal UserDetails user) {
		return emails.draftedJobs(email(user));
	}

	/** Starts looking for published hiring addresses while the candidate chooses a style. Holds no credit, drafts nothing. */
	@PostMapping("/prepare")
	@ResponseStatus(HttpStatus.ACCEPTED)
	public void prepare(@AuthenticationPrincipal UserDetails user, @Valid @RequestBody OutreachRequests.PrepareRequest request) {
		batches.prepare(email(user), request.jobIds());
	}

	/** Queues styled emails for several listings; one credit is held for each draft queued. */
	@PostMapping("/batches")
	@ResponseStatus(HttpStatus.ACCEPTED)
	public OutreachResponses.Batch batch(@AuthenticationPrincipal UserDetails user,
			@Valid @RequestBody OutreachRequests.BatchRequest request) {
		return batches.batch(email(user), request);
	}

	@PutMapping("/drafts/{id}/recipient")
	public OutreachResponses.Draft recipient(@AuthenticationPrincipal UserDetails user, @PathVariable UUID id,
			@Valid @RequestBody OutreachRequests.RecipientRequest request) {
		return emails.recipient(email(user), id, request);
	}

	/** Whether the candidate's CV goes with the email. */
	@PutMapping("/drafts/{id}/cv")
	public OutreachResponses.Draft cv(@AuthenticationPrincipal UserDetails user, @PathVariable UUID id,
			@Valid @RequestBody OutreachRequests.CvRequest request) {
		return emails.attachCv(email(user), id, request.attach());
	}

	/** Writes the next follow-up to a sent email. It waits, ready, until the candidate sends it. */
	@PostMapping("/drafts/{id}/follow-up")
	@ResponseStatus(HttpStatus.CREATED)
	public OutreachResponses.Draft followUp(@AuthenticationPrincipal UserDetails user, @PathVariable UUID id) {
		return followUps.write(email(user), id);
	}

	/** The candidate says the employer answered a sent email, or takes that back. */
	@PutMapping("/drafts/{id}/reply")
	public OutreachResponses.Draft reply(@AuthenticationPrincipal UserDetails user, @PathVariable UUID id,
			@Valid @RequestBody OutreachRequests.ReplyRequest request) {
		return followUps.replied(email(user), id, request.replied());
	}

	@PostMapping("/drafts/{id}/rewrite")
	public OutreachResponses.Draft rewrite(@AuthenticationPrincipal UserDetails user, @PathVariable UUID id,
			@Valid @RequestBody OutreachRequests.RewriteRequest request) {
		return emails.rewrite(email(user), id, request);
	}

	@PostMapping("/drafts/{id}/retry")
	public OutreachResponses.Draft retry(@AuthenticationPrincipal UserDetails user, @PathVariable UUID id) {
		return emails.retry(email(user), id);
	}

	/** The candidate sent it from their own mail app. */
	@PostMapping("/drafts/{id}/sent")
	public OutreachResponses.Draft sent(@AuthenticationPrincipal UserDetails user, @PathVariable UUID id) {
		return emails.markSent(email(user), id);
	}

	@PostMapping("/drafts/{id}/close")
	public OutreachResponses.Draft close(@AuthenticationPrincipal UserDetails user, @PathVariable UUID id) {
		return emails.close(email(user), id);
	}

	@GetMapping("/style")
	public OutreachResponses.Styles styles(@AuthenticationPrincipal UserDetails user) {
		return emails.styles(email(user));
	}

	@PutMapping("/style")
	public OutreachResponses.Styles saveStyle(@AuthenticationPrincipal UserDetails user,
			@Valid @RequestBody OutreachRequests.StyleRequest request) {
		return emails.saveStyle(email(user), request);
	}

	/** Live progress: {@code draft} and {@code delta} events. */
	@GetMapping(path = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
	public SseEmitter stream(@AuthenticationPrincipal UserDetails user) {
		return emails.stream(email(user));
	}

	private static String email(UserDetails user) {
		return user == null ? null : user.getUsername();
	}
}
