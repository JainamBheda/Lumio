package com.lumio.applications.infrastructure;
import java.util.List; import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
public interface ApplicationEventRepository extends JpaRepository<ApplicationEventEntity,UUID>{List<ApplicationEventEntity> findByApplicationIdOrderByCreatedAtAsc(UUID applicationId);}
