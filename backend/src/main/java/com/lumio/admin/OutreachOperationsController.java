package com.lumio.admin;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.lumio.ai.api.AiUsageAnalyticsService;
import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;
import com.lumio.common.security.AdminAuthorizationService;
import com.lumio.contacts.api.ContactDiscoveryService;
import com.lumio.credits.api.CreditService;
import com.lumio.outreach.api.OutreachAnalyticsService;

/**
 * The admin "Outreach operations" panel: how the contact search, drafting, AI use, credits and sending went over a
 * window of days. Counts and codes only; no addresses, names or drafts.
 */
@RestController
@RequestMapping("/api/v1/admin/outreach")
public class OutreachOperationsController {

	private final AdminAuthorizationService authorization;
	private final ContactDiscoveryService contacts;
	private final OutreachAnalyticsService outreach;
	private final AiUsageAnalyticsService ai;
	private final CreditService credits;

	public OutreachOperationsController(AdminAuthorizationService authorization, ContactDiscoveryService contacts,
			OutreachAnalyticsService outreach, AiUsageAnalyticsService ai, CreditService credits) {
		this.authorization = authorization;
		this.contacts = contacts;
		this.outreach = outreach;
		this.ai = ai;
		this.credits = credits;
	}

	/** AI use for styled emails, and the averages that matter for cost. Averages are null when there is nothing to divide. */
	public record AiFigures(long calls, long completed, long failed, long rejected, long inputTokens, long cachedInputTokens,
			long outputTokens, BigDecimal estimatedCost, Long tokensPerCall, BigDecimal costPerReadyDraft) { }

	public record Operations(int days, Instant since, ContactDiscoveryService.Stats contacts,
			OutreachAnalyticsService.Operations drafting, AiFigures ai, CreditService.Totals credits) { }

	@GetMapping("/operations")
	public Operations operations(@AuthenticationPrincipal UserDetails user, @RequestParam(defaultValue = "30") int days) {
		authorization.requireAdmin(user == null ? null : user.getUsername());
		if (days < 1 || days > 365) {
			throw new ApiException(400, ErrorCodes.VALIDATION_FAILED, "Invalid window", "Choose between 1 and 365 days.");
		}
		Instant since = Instant.now().minus(Duration.ofDays(days));
		var drafting = outreach.operations(since);
		var usage = ai.window(OutreachAnalyticsService.DRAFT_FEATURE, since);
		long ready = drafting.readyBy().values().stream().mapToLong(Long::longValue).sum();
		long tokens = usage.inputTokens() + usage.outputTokens();
		var figures = new AiFigures(usage.calls(), usage.completed(), usage.failed(), usage.rejected(), usage.inputTokens(),
				usage.cachedInputTokens(), usage.outputTokens(), usage.estimatedCost(),
				usage.calls() == 0 ? null : Math.round((double) tokens / usage.calls()),
				ready == 0 ? null : usage.estimatedCost().divide(BigDecimal.valueOf(ready), 6, RoundingMode.HALF_UP));
		return new Operations(days, since, contacts.stats(days), drafting, figures, credits.totals(since));
	}
}
