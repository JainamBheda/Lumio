package com.lumio.outreach.infrastructure;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface OutreachDraftRepository extends JpaRepository<OutreachDraftEntity, UUID> {

	List<OutreachDraftEntity> findByUserIdOrderByUpdatedAtDesc(UUID userId);

	Optional<OutreachDraftEntity> findByIdAndUserId(UUID id, UUID userId);

	long countByUserId(UUID userId);
}
