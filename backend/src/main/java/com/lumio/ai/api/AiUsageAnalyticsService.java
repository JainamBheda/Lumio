package com.lumio.ai.api;

import java.math.BigDecimal;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.lumio.ai.infrastructure.AiUsageRepository;

@Service
public class AiUsageAnalyticsService {

	private final AiUsageRepository usage;

	public AiUsageAnalyticsService(AiUsageRepository usage) {
		this.usage = usage;
	}

	@Transactional(readOnly = true)
	public Totals totals() {
		var row = usage.totals();
		return new Totals(whole(row.getCalls()), whole(row.getInputTokens()), whole(row.getOutputTokens()),
				decimal(row.getEstimatedCost()));
	}

	private static long whole(Number value) {
		return value == null ? 0 : value.longValue();
	}

	/** The sum of a numeric column arrives as BigDecimal, but the zero fallback may arrive as an integer. */
	private static BigDecimal decimal(Number value) {
		if (value == null) return BigDecimal.ZERO;
		return value instanceof BigDecimal decimal ? decimal : new BigDecimal(value.toString());
	}

	public record Totals(long calls, long inputTokens, long outputTokens, BigDecimal estimatedCost) { }
}
