package com.lumio.jobs.api;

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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

@RestController
@RequestMapping("/api/v1/matches")
@Tag(name = "matches", description = "Apply Jobs: precomputed matches, saved and hidden listings")
public final class MatchesController {

	private final MatchListService service;

	public MatchesController(MatchListService service) {
		this.service = service;
	}

	@GetMapping
	@Operation(summary = "List matches, saved or hidden listings with filters and a keyset cursor")
	public MatchListService.MatchPage list(@AuthenticationPrincipal UserDetails user,
			@RequestParam(required = false) String tab, @RequestParam(required = false) String role,
			@RequestParam(required = false) String location, @RequestParam(required = false) String workMode,
			@RequestParam(required = false) Integer posted, @RequestParam(required = false) String level,
			@RequestParam(required = false) String sort, @RequestParam(required = false) String cursor,
			@RequestParam(required = false) Integer limit, @RequestParam(required = false) Boolean withEmail) {
		return service.list(email(user), new MatchListService.Query(tab, role, location, workMode, posted, level, sort,
				cursor, limit, withEmail));
	}

	@PostMapping("/refresh")
	@Operation(summary = "Look for new matches now")
	public MatchListService.RefreshResult refresh(@AuthenticationPrincipal UserDetails user) {
		return service.refresh(email(user));
	}

	@PutMapping("/{jobId}/hidden")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(summary = "Hide a listing from Matches; it moves to Hidden and leaves Saved")
	public void hide(@AuthenticationPrincipal UserDetails user, @PathVariable UUID jobId) {
		service.hide(email(user), jobId);
	}

	@DeleteMapping("/{jobId}/hidden")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(summary = "Show a hidden listing in Matches again")
	public void unhide(@AuthenticationPrincipal UserDetails user, @PathVariable UUID jobId) {
		service.unhide(email(user), jobId);
	}

	public record BulkSaveRequest(@NotEmpty @Size(max = MatchListService.MAX_BULK) List<UUID> jobIds) { }

	public record BulkSaveResult(int saved) { }

	@PostMapping("/saved")
	@Operation(summary = "Save several listings at once")
	public BulkSaveResult saveAll(@AuthenticationPrincipal UserDetails user, @Valid @RequestBody BulkSaveRequest request) {
		return new BulkSaveResult(service.saveAll(email(user), request.jobIds()));
	}

	private static String email(UserDetails user) {
		return user == null ? null : user.getUsername();
	}
}
