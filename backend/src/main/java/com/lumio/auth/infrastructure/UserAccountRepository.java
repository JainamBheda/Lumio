package com.lumio.auth.infrastructure;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

/** Persistence access for the Flyway-owned users table. */
public interface UserAccountRepository extends JpaRepository<UserAccountEntity, UUID> {

	Optional<UserAccountEntity> findByEmail(String email);

	/** Replaces the stored hash only while it is still {@code current}; returns the number of rows changed. */
	@Transactional
	@Modifying
	@Query("UPDATE UserAccountEntity u SET u.passwordHash = :next WHERE u.email = :email AND u.passwordHash = :current")
	int replacePasswordHash(@Param("email") String email, @Param("current") String current, @Param("next") String next);

}
