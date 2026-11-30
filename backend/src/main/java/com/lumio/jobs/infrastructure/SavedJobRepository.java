package com.lumio.jobs.infrastructure;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
public interface SavedJobRepository extends JpaRepository<SavedJobEntity,SavedJobKey> { List<SavedJobEntity> findByIdUserIdOrderByCreatedAtDesc(UUID userId); boolean existsByIdUserIdAndIdJobId(UUID userId,UUID jobId); void deleteByIdUserIdAndIdJobId(UUID userId,UUID jobId); }
