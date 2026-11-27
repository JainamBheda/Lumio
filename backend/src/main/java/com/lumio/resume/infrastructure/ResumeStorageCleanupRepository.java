package com.lumio.resume.infrastructure;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ResumeStorageCleanupRepository extends JpaRepository<ResumeStorageCleanupEntity, UUID> {
	boolean existsByObjectKey(String objectKey);
	List<ResumeStorageCleanupEntity> findTop50ByNextAttemptAtLessThanEqualOrderByCreatedAtAsc(Instant now);
}
