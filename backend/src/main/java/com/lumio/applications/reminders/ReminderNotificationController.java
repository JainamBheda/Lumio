package com.lumio.applications.reminders;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/reminders")
public class ReminderNotificationController {

	private final ReminderNotificationService service;

	public ReminderNotificationController(ReminderNotificationService service) {
		this.service = service;
	}

	@GetMapping("/notifications")
	public List<ReminderNotificationService.Notice> unread(@AuthenticationPrincipal UserDetails user) {
		return service.unread(email(user));
	}

	@PostMapping("/notifications/{id}/read")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void read(@AuthenticationPrincipal UserDetails user, @PathVariable UUID id) {
		service.markRead(email(user), id);
	}

	@GetMapping("/preferences")
	public ReminderNotificationService.Preferences preferences(@AuthenticationPrincipal UserDetails user) {
		return service.preferences(email(user));
	}

	@PutMapping("/preferences")
	public ReminderNotificationService.Preferences save(@AuthenticationPrincipal UserDetails user,
			@RequestBody ReminderNotificationService.Preferences preferences) {
		return service.save(email(user), preferences);
	}

	private static String email(UserDetails user) {
		return user == null ? null : user.getUsername();
	}
}
