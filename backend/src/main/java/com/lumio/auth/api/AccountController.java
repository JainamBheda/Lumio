package com.lumio.auth.api;

import java.util.Map;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** The signed-in candidate's data rights. */
@RestController
@RequestMapping("/api/v1/account")
public class AccountController {

	private final AccountDataService data;
	private final AuthSessionService sessions;

	public AccountController(AccountDataService data, AuthSessionService sessions) {
		this.data = data;
		this.sessions = sessions;
	}

	@GetMapping("/export")
	public ResponseEntity<Object> export(@AuthenticationPrincipal UserDetails user) {
		return ResponseEntity.ok()
				.header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename("lumio-data.json").build().toString())
				.header(HttpHeaders.CACHE_CONTROL, "private, no-store")
				.body(data.export(email(user)));
	}

	@PostMapping("/delete")
	public ResponseEntity<Map<String, String>> delete(@AuthenticationPrincipal UserDetails user,
			@Valid @RequestBody DeleteRequest request, HttpServletRequest http, HttpServletResponse response) {
		data.delete(email(user), request.confirmation());
		sessions.clear(http, response);
		return ResponseEntity.ok(Map.of("status", "deleted"));
	}

	private static String email(UserDetails user) {
		return user == null ? null : user.getUsername();
	}

	public record DeleteRequest(@NotBlank @Size(max = 254) String confirmation) { }
}
