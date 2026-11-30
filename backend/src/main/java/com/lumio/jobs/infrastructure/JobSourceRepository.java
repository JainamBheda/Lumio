package com.lumio.jobs.infrastructure;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import com.lumio.jobs.domain.JobSourceType;
public interface JobSourceRepository extends JpaRepository<JobSourceEntity, UUID> {
	List<JobSourceEntity> findByEnabledTrueAndTermsReviewedTrue();
	Optional<JobSourceEntity> findByProviderAndBoardId(JobSourceType provider, String boardId);
	List<JobSourceEntity> findByProviderNotOrderByCreatedAtDesc(JobSourceType provider);
}
