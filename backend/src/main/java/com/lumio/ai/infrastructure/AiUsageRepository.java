package com.lumio.ai.infrastructure;

import java.time.Instant;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface AiUsageRepository extends JpaRepository<AiUsageEntity, UUID> {

	long countByUserIdAndCreatedAtAfter(UUID userId, Instant after);

	/**
	 * Totals across all recorded calls. A named projection, not {@code Object[]}: Spring Data reads an
	 * array return type as a list of rows, which wrapped this single row in another array and made the
	 * admin metrics endpoint fail with a class cast error.
	 */
	@Query("select count(u) as calls, coalesce(sum(u.inputTokens), 0) as inputTokens, "
			+ "coalesce(sum(u.outputTokens), 0) as outputTokens, coalesce(sum(u.estimatedCost), 0) as estimatedCost "
			+ "from AiUsageEntity u")
	UsageTotals totals();

	interface UsageTotals {
		Number getCalls();
		Number getInputTokens();
		Number getOutputTokens();
		Number getEstimatedCost();
	}
}
