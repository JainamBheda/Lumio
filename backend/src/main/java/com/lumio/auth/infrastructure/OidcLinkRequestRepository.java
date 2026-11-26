package com.lumio.auth.infrastructure;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

/** Persistence access for hashed, single-use OIDC link requests. */
public interface OidcLinkRequestRepository extends JpaRepository<OidcLinkRequestEntity, UUID> {

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("""
			select request from OidcLinkRequestEntity request
			where request.tokenHash = :tokenHash
			  and request.provider = :provider
			  and request.consumedAt is null
			  and request.expiresAt > :now
			""")
	Optional<OidcLinkRequestEntity> findConsumable(@Param("tokenHash") String tokenHash,
			@Param("provider") String provider, @Param("now") Instant now);

}
