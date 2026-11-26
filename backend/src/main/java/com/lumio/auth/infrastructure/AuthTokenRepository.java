package com.lumio.auth.infrastructure;

import java.time.Instant;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.lumio.auth.domain.TokenType;

import jakarta.persistence.LockModeType;

/** Persistence access for hashed auth tokens. */
public interface AuthTokenRepository extends JpaRepository<AuthTokenEntity, java.util.UUID> {

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("""
			select token from AuthTokenEntity token
			where token.tokenHash = :tokenHash
			  and token.type = :type
			  and token.consumedAt is null
			  and token.expiresAt > :now
			""")
	Optional<AuthTokenEntity> findConsumable(@Param("tokenHash") String tokenHash,
			@Param("type") TokenType type, @Param("now") Instant now);

}
