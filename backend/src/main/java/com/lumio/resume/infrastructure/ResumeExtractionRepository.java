package com.lumio.resume.infrastructure;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ResumeExtractionRepository extends JpaRepository<ResumeExtractionEntity, UUID> {
	Optional<ResumeExtractionEntity> findByResumeIdAndOwnerIdAndSourceObjectKey(UUID resumeId, UUID ownerId, String sourceObjectKey);
	@Modifying
	@Query("delete from ResumeExtractionEntity extraction where extraction.resumeId = :resumeId")
	int deleteByResumeId(@Param("resumeId") UUID resumeId);
}
