package com.lumio.jobs.infrastructure;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface JobSourceReferenceRepository extends JpaRepository<JobSourceReferenceEntity, UUID> {
	Optional<JobSourceReferenceEntity> findBySourceIdAndExternalId(UUID sourceId, String externalId);
	List<JobSourceReferenceEntity> findByCanonicalUrlAndStatus(String canonicalUrl, String status);
	List<JobSourceReferenceEntity> findByCanonicalUrlIsNullAndStatus(String status);
	List<JobSourceReferenceEntity> findBySourceIdAndStatus(UUID sourceId, String status);
	long countByJobIdAndStatus(UUID jobId, String status);
}
