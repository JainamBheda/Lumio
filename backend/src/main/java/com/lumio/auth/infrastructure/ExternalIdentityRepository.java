package com.lumio.auth.infrastructure;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

/** Persistence access for linked external identities. */
public interface ExternalIdentityRepository extends JpaRepository<ExternalIdentityEntity, UUID> {

	Optional<ExternalIdentityEntity> findByProviderAndSubject(String provider, String subject);

	List<ExternalIdentityEntity> findByUserId(UUID userId);

}
