package com.lumio.common.matching;

/** Score thresholds for the Strong, Good and Fair labels. Below Fair a listing is left out of Matches. */
public record MatchLabels(int strong, int good, int fair) {

	public MatchLabels {
		if (fair < 1 || good <= fair || strong <= good || strong > 100) {
			throw new IllegalArgumentException("Match labels need 1 <= fair < good < strong <= 100.");
		}
	}

	public static MatchLabels defaults() {
		return new MatchLabels(75, 55, 35);
	}

	/** Null when there is no score, it is below Fair, or the role is outside the candidate's target titles. */
	public String label(Integer score, boolean offTarget) {
		if (score == null || offTarget) return null;
		if (score >= strong) return "STRONG";
		if (score >= good) return "GOOD";
		return score >= fair ? "FAIR" : null;
	}
}
