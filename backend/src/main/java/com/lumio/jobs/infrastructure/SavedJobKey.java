package com.lumio.jobs.infrastructure;
import java.io.Serializable;
import java.util.UUID;
import jakarta.persistence.Embeddable;
@Embeddable
public record SavedJobKey(UUID userId, UUID jobId) implements Serializable { }
