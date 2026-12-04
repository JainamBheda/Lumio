package com.lumio.matching.api;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.lumio.common.matching.CandidateFacts;
import com.lumio.common.matching.JobRequirements;
import com.lumio.common.matching.MatchAssessment;
import com.lumio.common.matching.MatchWeights;
import com.lumio.matching.domain.CompatibilityScorer;

/** Deterministic comparison kept independent from persistence and AI providers. */
@Service
public class MatchService {

	private final CompatibilityScorer scorer = new CompatibilityScorer();
	private final MatchWeights weights;

	@Autowired
	public MatchService(@Value("${lumio.matching.weights.skills:35}") int skills,
			@Value("${lumio.matching.weights.experience:20}") int experience,
			@Value("${lumio.matching.weights.education:15}") int education,
			@Value("${lumio.matching.weights.role:15}") int role,
			@Value("${lumio.matching.weights.location:10}") int location,
			@Value("${lumio.matching.weights.other:5}") int other) {
		this(new MatchWeights(skills, experience, education, role, location, other));
	}

	public MatchService(MatchWeights weights) {
		this.weights = weights;
	}

	public MatchAssessment evaluate(JobRequirements job, CandidateFacts candidate) {
		return scorer.assess(job, candidate, weights);
	}

	public String scoreVersion() {
		return CompatibilityScorer.VERSION;
	}
}
