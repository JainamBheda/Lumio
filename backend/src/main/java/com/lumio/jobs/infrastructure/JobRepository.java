package com.lumio.jobs.infrastructure;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
public interface JobRepository extends JpaRepository<JobEntity, UUID> {
	Optional<JobEntity> findBySourceIdAndExternalId(UUID sourceId, String externalId);
	List<JobEntity> findByStatusOrderByLastVerifiedAtDesc(String status);
	List<JobEntity> findByCompanyId(UUID companyId);
}
