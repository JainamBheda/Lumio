package com.lumio.jobs.infrastructure;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
public interface JobRepository extends JpaRepository<JobEntity, UUID> {
	Optional<JobEntity> findBySourceIdAndExternalId(UUID sourceId, String externalId);
	List<JobEntity> findByContentFingerprintAndStatusAndDeduplicationStatus(String contentFingerprint, String status, String deduplicationStatus);
	List<JobEntity> findByNormalizedTitleAndStatusAndDeduplicationStatus(String normalizedTitle, String status, String deduplicationStatus);
	@Query("select j from JobEntity j where j.status = :status and j.deduplicationStatus = 'CONFIRMED' and (j.ownerUserId is null or j.ownerUserId = :owner) order by j.lastVerifiedAt desc")
	List<JobEntity> findVisibleByStatusOrderByLastVerifiedAtDesc(@Param("status") String status, @Param("owner") UUID owner);
	@Query("select j from JobEntity j where j.id = :id and j.deduplicationStatus = 'CONFIRMED' and (j.ownerUserId is null or j.ownerUserId = :owner)")
	Optional<JobEntity> findVisibleById(@Param("id") UUID id, @Param("owner") UUID owner);
	List<JobEntity> findByCompanyId(UUID companyId);
	long countByOwnerUserId(UUID ownerUserId);
	List<JobEntity> findByDeduplicationStatusAndStatusAndOwnerUserIdIsNullOrderByFirstSeenAtDesc(String deduplicationStatus, String status);
}
