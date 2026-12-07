package com.lumio.gmail.api;

import java.net.URI;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The candidate's connected Gmail: status, connect (through Google's consent page) and disconnect. */
@RestController
@RequestMapping("/api/v1/gmail")
public class GmailController {

	private final GmailConnections connections;

	public GmailController(GmailConnections connections) {
		this.connections = connections;
	}

	public record ConnectUrl(String url) { }

	@GetMapping
	public GmailConnections.Status status(@AuthenticationPrincipal UserDetails user) {
		return connections.status(email(user));
	}

	/** Returns Google's consent page; the browser goes there with a full-page navigation. */
	@PostMapping("/connect")
	public ConnectUrl connect(@AuthenticationPrincipal UserDetails user, HttpServletRequest request) {
		return new ConnectUrl(connections.connectUrl(email(user), request.getSession(true)));
	}

	/**
	 * Where Google sends the browser back. Open to the public so an expired session ends on the settings page rather
	 * than an error; the state kept in the session is what proves the request.
	 */
	@GetMapping("/callback")
	public ResponseEntity<Void> callback(@RequestParam(required = false) String code,
			@RequestParam(required = false) String state, @RequestParam(required = false) String error,
			@AuthenticationPrincipal UserDetails user, HttpServletRequest request) {
		String target = connections.callback(code, state, error, request.getSession(false), email(user));
		return ResponseEntity.status(HttpStatus.FOUND).header(HttpHeaders.LOCATION, URI.create(target).toString())
				.header(HttpHeaders.CACHE_CONTROL, "no-store").header("Referrer-Policy", "no-referrer").build();
	}

	@DeleteMapping
	public GmailConnections.Status disconnect(@AuthenticationPrincipal UserDetails user) {
		return connections.disconnect(email(user));
	}

	private static String email(UserDetails user) {
		return user == null ? null : user.getUsername();
	}
}
