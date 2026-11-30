package com.lumio.applications.infrastructure;
import java.util.List; import java.util.Optional; import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
public interface ApplicationRepository extends JpaRepository<ApplicationEntity,UUID>{List<ApplicationEntity> findByUserIdOrderByUpdatedAtDesc(UUID userId); Optional<ApplicationEntity> findByIdAndUserId(UUID id,UUID userId); Optional<ApplicationEntity> findByUserIdAndJobId(UUID userId,UUID jobId);}
