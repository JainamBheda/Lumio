package com.lumio.resume.infrastructure;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ResumeUploadIntentRepository extends JpaRepository<ResumeUploadIntentEntity, UUID> {
	Optional<ResumeUploadIntentEntity> findByIdAndOwnerId(UUID id, UUID ownerId);
	Optional<ResumeUploadIntentEntity> findByOwnerId(UUID ownerId);
	List<ResumeUploadIntentEntity> findTop100ByCreatedAtBeforeOrderByCreatedAtAsc(Instant before);
}
