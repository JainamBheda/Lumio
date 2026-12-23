package com.lumio.ai.api;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;

/**
 * The only way to reach a model: a global switch, one configured provider, a
 * per-user quota, a global monthly limit and budget, and a record of every attempt.
 */
@Service
public class AiGateway {

	private static final int MAX_OUTPUT_TOKENS = 4000;

	private final List<TextProvider> providers;
	private final JdbcTemplate jdbc;
	private final TransactionTemplate separately;
	private final boolean enabled;
	private final String providerId;
	private final int userQuota;
	private final int globalLimit;
	private final int platformLimit;
	private final BigDecimal monthlyBudget;
	private final BigDecimal inputCost;
	private final BigDecimal outputCost;

	public AiGateway(List<TextProvider> providers, JdbcTemplate jdbc, PlatformTransactionManager transactions,
			@Value("${lumio.ai.enabled:false}") boolean enabled,
			@Value("${lumio.ai.provider:groq}") String providerId,
			@Value("${lumio.ai.monthly-quota:20}") int userQuota,
			@Value("${lumio.ai.monthly-global-limit:500}") int globalLimit,
			@Value("${lumio.ai.monthly-platform-limit:1000}") int platformLimit,
			@Value("${lumio.ai.monthly-budget-usd:5}") BigDecimal monthlyBudget,
			@Value("${lumio.ai.input-cost-per-million:0}") BigDecimal inputCost,
			@Value("${lumio.ai.output-cost-per-million:0}") BigDecimal outputCost) {
		this.providers = providers;
		this.jdbc = jdbc;
		// Usage must survive even when the caller's work is rolled back.
		this.separately = new TransactionTemplate(transactions);
		this.separately.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
		this.enabled = enabled;
		this.providerId = providerId.strip().toLowerCase(java.util.Locale.ROOT);
		this.userQuota = Math.max(0, userQuota);
		this.globalLimit = Math.max(0, globalLimit);
		this.platformLimit = Math.max(0, platformLimit);
		this.monthlyBudget = monthlyBudget;
		this.inputCost = inputCost;
		this.outputCost = outputCost;
	}

	/** What the candidate can be told before consenting. */
	public Availability availability(UUID userId) {
		Optional<TextProvider> provider = active();
		long used = count("SELECT count(*) FROM ai_usage WHERE user_id=? AND created_at>?", userId, since());
		return new Availability(provider.isPresent(), provider.map(TextProvider::displayName).orElse(null),
				(int) Math.max(0, userQuota - used));
	}

	/**
	 * Reserves quota, calls the provider outside any database transaction, and
	 * records the outcome. A failed call still counts, because it may have cost money.
	 */
	public Result generate(UUID userId, String feature, String promptVersion, String systemPrompt, String userPrompt) {
		return call(userId, feature, promptVersion, provider -> provider.complete(systemPrompt, userPrompt, MAX_OUTPUT_TOKENS));
	}

	/** Whether a provider is on and reviewed, for work that belongs to no candidate. */
	public boolean available() {
		return active().isPresent();
	}

	/**
	 * For Lumio's own work on public text, such as reading an employer's careers page. Never send anything about a
	 * candidate this way: it asks for no consent. It has its own monthly limit, so it can't use up candidates' drafts.
	 */
	public Result generateForPlatform(String feature, String promptVersion, String systemPrompt, String userPrompt) {
		return call(null, feature, promptVersion, provider -> provider.complete(systemPrompt, userPrompt, MAX_OUTPUT_TOKENS));
	}

	/**
	 * The same, for a plain-text reply streamed piece by piece to {@code delta}. Keep the start of the prompts the same
	 * from call to call (instructions, then the candidate) and put what changes last: providers that cache prompts
	 * reuse the shared start, and the cached part is recorded.
	 */
	public Result stream(UUID userId, String feature, String promptVersion, String systemPrompt, String userPrompt,
			Consumer<String> delta) {
		return call(userId, feature, promptVersion,
				provider -> provider.stream(systemPrompt, userPrompt, MAX_OUTPUT_TOKENS, delta));
	}

	private Result call(UUID userId, String feature, String promptVersion, Function<TextProvider, TextProvider.Completion> work) {
		TextProvider provider = active().orElseThrow(() -> new ApiException(503, ErrorCodes.UNEXPECTED_ERROR,
				"AI is not available", "AI drafting is switched off."));
		UUID usageId = UUID.randomUUID();
		separately.executeWithoutResult(status -> reserve(usageId, userId, provider, feature, promptVersion));
		try {
			var completion = work.apply(provider);
			BigDecimal cost = inputCost.multiply(BigDecimal.valueOf(completion.inputTokens()))
					.add(outputCost.multiply(BigDecimal.valueOf(completion.outputTokens())))
					.divide(BigDecimal.valueOf(1_000_000), 6, RoundingMode.HALF_UP);
			finish(usageId, "COMPLETED", completion.inputTokens(), completion.outputTokens(),
					Math.min(completion.cachedInputTokens(), completion.inputTokens()), cost);
			return new Result(usageId, completion.text(), provider.model());
		}
		catch (RuntimeException exception) {
			finish(usageId, "FAILED", 0, 0, 0, BigDecimal.ZERO);
			throw new ApiException(503, ErrorCodes.UNEXPECTED_ERROR, "AI is not available",
					"The AI provider could not complete the request.");
		}
	}

	/** Marks a completed call whose output was not usable. */
	public void reject(UUID usageId) {
		separately.executeWithoutResult(status -> jdbc.update("UPDATE ai_usage SET status='REJECTED' WHERE id=?", usageId));
	}

	private Optional<TextProvider> active() {
		if (!enabled) return Optional.empty();
		return providers.stream().filter(p -> p.id().equals(providerId) && p.ready()).findFirst();
	}

	private void reserve(UUID id, UUID userId, TextProvider provider, String feature, String promptVersion) {
		// One reservation at a time, so parallel requests cannot pass the same limit.
		jdbc.query("SELECT pg_advisory_xact_lock(hashtext('lumio-ai-quota'))", rs -> { });
		if (userId != null && count("SELECT count(*) FROM ai_usage WHERE user_id=? AND created_at>?", userId, since()) >= userQuota) {
			throw new ApiException(429, ErrorCodes.RATE_LIMITED, "AI limit reached",
					"You have used this month's AI drafts. Template drafts are still available.");
		}
		BigDecimal spent = jdbc.queryForObject("SELECT coalesce(sum(estimated_cost),0) FROM ai_usage WHERE created_at>?",
				BigDecimal.class, since());
		long used = count("SELECT count(*) FROM ai_usage WHERE created_at>? AND (user_id IS NULL) = ?", since(), userId == null);
		if (used >= (userId == null ? platformLimit : globalLimit)
				|| (spent != null && monthlyBudget.signum() > 0 && spent.compareTo(monthlyBudget) >= 0)) {
			throw new ApiException(429, ErrorCodes.RATE_LIMITED, "AI limit reached",
					"AI drafting is paused for this month. Template drafts are still available.");
		}
		jdbc.update("INSERT INTO ai_usage(id,user_id,provider,model,feature,prompt_version,status,created_at) "
						+ "VALUES (?,?,?,?,?,?,'RESERVED',?)", id, userId, provider.id().toUpperCase(java.util.Locale.ROOT),
				provider.model(), feature, promptVersion, Timestamp.from(Instant.now()));
	}

	private void finish(UUID id, String status, int input, int output, int cached, BigDecimal cost) {
		separately.executeWithoutResult(s -> jdbc.update(
				"UPDATE ai_usage SET status=?, input_tokens=?, output_tokens=?, cached_input_tokens=?, estimated_cost=? WHERE id=?",
				status, Math.max(0, input), Math.max(0, output), Math.max(0, cached), cost, id));
	}

	private long count(String sql, Object... arguments) {
		Long value = jdbc.queryForObject(sql, Long.class, arguments);
		return value == null ? 0 : value;
	}

	private static Timestamp since() {
		return Timestamp.from(Instant.now().minus(30, ChronoUnit.DAYS));
	}

	public record Availability(boolean available, String provider, int remaining) { }

	public record Result(UUID usageId, String text, String model) { }
}
