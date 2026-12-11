package com.lumio.matching.api;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.lumio.common.matching.CandidateFacts;
import com.lumio.common.matching.JobRequirements;
import com.lumio.common.matching.MatchAssessment;
import com.lumio.common.matching.MatchLabels;
import com.lumio.common.matching.MatchWeights;
import com.lumio.matching.domain.CompatibilityScorer;

/** Deterministic comparison kept independent from persistence and AI providers. */
@Service
public class MatchService {

	private final CompatibilityScorer scorer = new CompatibilityScorer();
	private final MatchWeights weights;
	private final MatchLabels labels;

	@Autowired
	public MatchService(@Value("${lumio.matching.weights.skills:35}") int skills,
			@Value("${lumio.matching.weights.experience:20}") int experience,
			@Value("${lumio.matching.weights.education:10}") int education,
			@Value("${lumio.matching.weights.role:25}") int role,
			@Value("${lumio.matching.weights.location:7}") int location,
			@Value("${lumio.matching.weights.other:3}") int other,
			@Value("${lumio.matching.labels.strong:75}") int strong,
			@Value("${lumio.matching.labels.good:55}") int good,
			@Value("${lumio.matching.labels.fair:35}") int fair) {
		this(new MatchWeights(skills, experience, education, role, location, other), new MatchLabels(strong, good, fair));
	}

	public MatchService(MatchWeights weights) {
		this(weights, MatchLabels.defaults());
	}

	public MatchService(MatchWeights weights, MatchLabels labels) {
		this.weights = weights;
		this.labels = labels;
	}

	public MatchAssessment evaluate(JobRequirements job, CandidateFacts candidate) {
		return scorer.assess(job, candidate, weights, labels);
	}

	public String scoreVersion() {
		return CompatibilityScorer.VERSION;
	}

	/** Changes whenever stored scores would come out differently: the scorer version, weights or labels. */
	public String settingsFingerprint() {
		return CompatibilityScorer.VERSION + '|' + weights + '|' + labels;
	}
}
