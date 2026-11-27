package com.lumio.resume.infrastructure;

import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ResumeRepository extends JpaRepository<ResumeEntity, UUID> {
	Optional<ResumeEntity> findByOwnerId(UUID ownerId);
	boolean existsByOwnerId(UUID ownerId);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select resume from ResumeEntity resume where resume.ownerId = :ownerId")
	Optional<ResumeEntity> findByOwnerIdForUpdate(@Param("ownerId") UUID ownerId);
}
