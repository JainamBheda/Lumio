package com.lumio.applications.reminders;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
public interface ApplicationReminderRepository extends JpaRepository<ApplicationReminderEntity,UUID>{
	List<ApplicationReminderEntity> findByUserIdOrderByDueAtAsc(UUID userId);
	Optional<ApplicationReminderEntity> findByIdAndUserId(UUID id,UUID userId);
	long countByUserIdAndStatusNot(UUID userId,String status);
	long countByUserIdAndCreatedAtAfter(UUID userId,java.time.Instant after);
}
