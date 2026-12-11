package com.lumio.common.events;

import java.util.UUID;

/**
 * Published when anything that matching reads about a candidate changes: the onboarding profile, the
 * matching profile or a resume confirmation. Listeners must not assume the change has committed unless
 * they listen after commit.
 */
public record CandidateFactsChanged(UUID userId) { }
