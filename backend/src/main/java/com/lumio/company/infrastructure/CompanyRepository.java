package com.lumio.company.infrastructure;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CompanyRepository extends JpaRepository<CompanyEntity, UUID> {

	Optional<CompanyEntity> findByNormalizedName(String normalizedName);

	java.util.List<CompanyEntity> findTop50ByNameContainingIgnoreCase(String text);

	/**
	 * Adds the company unless one with the same normalized name exists or is being added by another
	 * transaction, in which case PostgreSQL waits for it and inserts nothing. Two job sources syncing at
	 * once can name the same employer; a plain insert made one of them fail on the unique constraint.
	 */
	@Modifying
	@Query(value = "INSERT INTO companies (id, name, normalized_name) VALUES (:id, :name, :normalized) "
			+ "ON CONFLICT (normalized_name) DO NOTHING", nativeQuery = true)
	int insertIfAbsent(@Param("id") UUID id, @Param("name") String name, @Param("normalized") String normalized);
}
