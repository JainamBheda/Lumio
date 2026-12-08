package com.lumio.ai.api;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.lumio.ai.infrastructure.AiUsageRepository;

@Service
public class AiUsageAnalyticsService {

	private final AiUsageRepository usage;
	private final JdbcTemplate jdbc;

	public AiUsageAnalyticsService(AiUsageRepository usage, JdbcTemplate jdbc) {
		this.usage = usage;
		this.jdbc = jdbc;
	}

	@Transactional(readOnly = true)
	public Totals totals() {
		var row = usage.totals();
		return new Totals(whole(row.getCalls()), whole(row.getInputTokens()), whole(row.getOutputTokens()),
				decimal(row.getEstimatedCost()));
	}

	/** Calls for one feature since a point in time, by outcome, with their tokens and estimated cost. */
	@Transactional(readOnly = true)
	public Window window(String feature, Instant since) {
		return jdbc.queryForObject("""
				SELECT count(*), count(*) FILTER (WHERE status = 'COMPLETED'), count(*) FILTER (WHERE status = 'FAILED'),
				       count(*) FILTER (WHERE status = 'REJECTED'), coalesce(sum(input_tokens), 0),
				       coalesce(sum(cached_input_tokens), 0), coalesce(sum(output_tokens), 0), coalesce(sum(estimated_cost), 0)
				FROM ai_usage WHERE feature = ? AND created_at >= ?
				""", (rs, n) -> new Window(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getLong(4), rs.getLong(5),
				rs.getLong(6), rs.getLong(7), decimal(rs.getBigDecimal(8))), feature, Timestamp.from(since));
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

	public record Window(long calls, long completed, long failed, long rejected, long inputTokens, long cachedInputTokens,
			long outputTokens, BigDecimal estimatedCost) { }
}
