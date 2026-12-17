package com.lumio.common.events;

import java.util.UUID;

/**
 * Published inside the transaction that stored a candidate's new or changed matches. Listeners run before it commits,
 * so anything they queue is rolled back with it.
 */
public record MatchesRefreshed(UUID userId) { }
