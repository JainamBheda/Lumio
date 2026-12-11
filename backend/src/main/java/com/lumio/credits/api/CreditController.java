package com.lumio.credits.api;

import java.util.List;
import java.util.UUID;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.lumio.auth.api.AccountIdentityService;
import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;
import com.lumio.common.security.AdminAuthorizationService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@RestController
@Tag(name = "credits", description = "Credit balance and history")
public class CreditController {

	private static final int RECENT = 20;

	public record Summary(String plan, int balance, int held, int available, List<CreditService.Activity> recent) { }

	public record GrantRequest(@NotBlank @Email @Size(max = 254) String email, @Min(1) @Max(1000) int amount,
			@NotBlank @Size(max = 80) String reason, @NotBlank @Size(max = 80) String reference) { }

	private final CreditService credits;
	private final AccountIdentityService identity;
	private final AdminAuthorizationService admins;

	public CreditController(CreditService credits, AccountIdentityService identity, AdminAuthorizationService admins) {
		this.credits = credits;
		this.identity = identity;
		this.admins = admins;
	}

	@GetMapping("/api/v1/credits/me")
	@Operation(summary = "The signed-in account's credit balance, credits held for work in progress, and recent changes")
	public Summary me(@AuthenticationPrincipal UserDetails principal) {
		UUID owner = identity.requireUserId(principal == null ? null : principal.getUsername());
		var balance = credits.balance(owner);
		return new Summary(balance.plan(), balance.balance(), balance.held(), balance.available(),
				credits.recentActivity(owner, RECENT));
	}

	/** Support adjustment by an administrator, applied once per reference. */
	@PostMapping("/api/v1/admin/credits/grants")
	@Operation(summary = "Grant credits to an account (administrators only)")
	public CreditService.Balance grant(@AuthenticationPrincipal UserDetails principal,
			@Valid @RequestBody GrantRequest request) {
		String actor = principal == null ? null : principal.getUsername();
		admins.requireAdmin(actor);
		UUID target;
		try {
			target = identity.requireUserId(request.email().strip().toLowerCase(java.util.Locale.ROOT));
		}
		catch (ApiException missing) {
			throw new ApiException(404, ErrorCodes.NOT_FOUND, "Account not found", "No account uses that email address.");
		}
		return credits.grant(target, request.amount(), request.reason().strip(),
				"admin-grant:" + target + ":" + request.reference().strip());
	}
}
