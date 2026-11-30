package com.lumio.applications.reminders;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

@RestController @RequestMapping("/api/v1/reminders")
public class ApplicationReminderController {
	private final ApplicationReminderService service;
	public ApplicationReminderController(ApplicationReminderService service){this.service=service;}
	@GetMapping public List<ApplicationReminderService.Reminder> list(@AuthenticationPrincipal UserDetails user){return service.list(email(user));}
	@PostMapping @ResponseStatus(HttpStatus.CREATED) public ApplicationReminderService.Reminder create(@AuthenticationPrincipal UserDetails user,@Valid @RequestBody CreateRequest request){return service.create(email(user),request);}
	@PostMapping("/{id}/snooze") public ApplicationReminderService.Reminder snooze(@AuthenticationPrincipal UserDetails user,@PathVariable UUID id,@Valid @RequestBody SnoozeRequest request){return service.snooze(email(user),id,request.snoozedUntil());}
	@PostMapping("/{id}/complete") public ApplicationReminderService.Reminder complete(@AuthenticationPrincipal UserDetails user,@PathVariable UUID id){return service.complete(email(user),id);}
	@DeleteMapping("/{id}") @ResponseStatus(HttpStatus.NO_CONTENT) public void delete(@AuthenticationPrincipal UserDetails user,@PathVariable UUID id){service.delete(email(user),id);}
	private static String email(UserDetails user){return user==null?null:user.getUsername();}
	public record CreateRequest(@NotNull UUID applicationId,@NotNull Instant dueAt,@NotBlank @Size(max=80) String timezone,@Size(max=500) String note){}
	public record SnoozeRequest(@NotNull Instant snoozedUntil){}
}
