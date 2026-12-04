package com.lumio.common.matching;

/** Relative weight of each compatibility dimension. */
public record MatchWeights(int skills, int experience, int education, int role, int location, int other) {

	public MatchWeights {
		if (skills < 0 || experience < 0 || education < 0 || role < 0 || location < 0 || other < 0
				|| skills + experience + education + role + location + other == 0) {
			throw new IllegalArgumentException("Match weights must be non-negative and not all zero.");
		}
	}

	public static MatchWeights defaults() {
		return new MatchWeights(35, 20, 15, 15, 10, 5);
	}
}
