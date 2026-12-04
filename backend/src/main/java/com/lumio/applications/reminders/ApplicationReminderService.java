package com.lumio.applications.reminders;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.lumio.applications.infrastructure.ApplicationRepository;
import com.lumio.auth.api.AccountIdentityService;
import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;

@Service
public class ApplicationReminderService {
	private final ApplicationReminderRepository reminders;private final ApplicationRepository applications;private final AccountIdentityService identity;
	public ApplicationReminderService(ApplicationReminderRepository reminders,ApplicationRepository applications,AccountIdentityService identity){this.reminders=reminders;this.applications=applications;this.identity=identity;}
	static final int MAX_OPEN=100;static final int MAX_PER_HOUR=30;
	private static ApiException tooMany(){return new ApiException(429,ErrorCodes.RATE_LIMITED,"Too many reminders","Complete or delete some reminders, or try again later.");}
	@Transactional(readOnly=true) public List<Reminder> list(String email){UUID owner=identity.requireUserId(email);return reminders.findByUserIdOrderByDueAtAsc(owner).stream().map(this::view).toList();}
	@Transactional public Reminder create(String email,ApplicationReminderController.CreateRequest request){UUID owner=identity.requireUserId(email);applications.findByIdAndUserId(request.applicationId(),owner).orElseThrow(ApplicationReminderService::notFound);ZoneId zone=zone(request.timezone());if(request.dueAt().isBefore(Instant.now().minusSeconds(86400)))throw invalid();if(reminders.countByUserIdAndStatusNot(owner,"COMPLETED")>=MAX_OPEN)throw tooMany();if(reminders.countByUserIdAndCreatedAtAfter(owner,Instant.now().minusSeconds(3600))>=MAX_PER_HOUR)throw tooMany();var item=reminders.save(new ApplicationReminderEntity(UUID.randomUUID(),request.applicationId(),owner,request.dueAt(),zone.getId(),clean(request.note())));return view(item);}
	@Transactional public Reminder snooze(String email,UUID id,Instant until){var item=owned(email,id);if(item.status().equals("COMPLETED")||!until.isAfter(Instant.now()))throw invalid();item.snooze(until);return view(item);}
	@Transactional public Reminder complete(String email,UUID id){var item=owned(email,id);if(item.status().equals("COMPLETED"))return view(item);item.complete(Instant.now());return view(item);}
	@Transactional public void delete(String email,UUID id){reminders.delete(owned(email,id));}
	private ApplicationReminderEntity owned(String email,UUID id){UUID owner=identity.requireUserId(email);return reminders.findByIdAndUserId(id,owner).orElseThrow(ApplicationReminderService::notFound);}
	private Reminder view(ApplicationReminderEntity item){return new Reminder(item.id(),item.applicationId(),item.dueAt(),item.timezone(),item.status(),item.snoozedUntil(),item.completedAt(),item.note(),item.createdAt());}
	private static ZoneId zone(String value){try{return ZoneId.of(value);}catch(Exception ignored){throw invalid();}}
	private static String clean(String value){return value==null?null:value.strip();}
	private static ApiException invalid(){return new ApiException(400,ErrorCodes.VALIDATION_FAILED,"Invalid reminder","Check the reminder date, timezone, and note.");}
	private static ApiException notFound(){return new ApiException(HttpStatus.NOT_FOUND.value(),ErrorCodes.NOT_FOUND,"Reminder not found","The requested reminder is unavailable.");}
	public record Reminder(UUID id,UUID applicationId,Instant dueAt,String timezone,String status,Instant snoozedUntil,Instant completedAt,String note,Instant createdAt){}
}
