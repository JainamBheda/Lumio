package com.lumio.applications.api;
import java.util.UUID;import org.springframework.stereotype.Service;import com.lumio.applications.reminders.ApplicationReminderRepository;
@Service public class ReminderAnalyticsService{private final ApplicationReminderRepository reminders;public ReminderAnalyticsService(ApplicationReminderRepository r){reminders=r;}public long openCount(UUID user){return reminders.findByUserIdOrderByDueAtAsc(user).stream().filter(r->!r.status().equals("COMPLETED")).count();}}
