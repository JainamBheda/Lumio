package com.lumio.contacts.api;

import java.net.URI;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Public opt-out for people who receive outreach email. No account needed; responses never reveal an address. */
@RestController
@RequestMapping("/api/v1/opt-out")
public class OptOutController {

	private final OptOutService optOut;

	public OptOutController(OptOutService optOut) {
		this.optOut = optOut;
	}

	@GetMapping
	public OptOutService.Status status(@RequestParam(name = "t", required = false) String token) {
		return optOut.status(token);
	}

	@PostMapping
	public OptOutService.Result confirm(@RequestBody ConfirmRequest request) {
		return optOut.confirm(request.token(), Boolean.TRUE.equals(request.deleteData()));
	}

	/** Always 202, whether or not a link was sent. */
	@PostMapping("/request")
	@ResponseStatus(HttpStatus.ACCEPTED)
	public void request(@RequestBody LinkRequest request) {
		optOut.request(request.email());
	}

	/**
	 * RFC 8058 one-click unsubscribe, named in the {@code List-Unsubscribe} header of every email sent through Gmail.
	 * Mail providers POST {@code List-Unsubscribe=One-Click} here without cookies, so this path takes no CSRF token;
	 * the signed token is the proof.
	 */
	@PostMapping("/one-click")
	public ResponseEntity<Void> oneClick(@RequestParam(name = "t", required = false) String token) {
		return optOut.oneClick(token) ? ResponseEntity.ok().build() : ResponseEntity.badRequest().build();
	}

	/** A person who opened the one-click address in a browser confirms on the opt-out page; a GET changes nothing. */
	@GetMapping("/one-click")
	public ResponseEntity<Void> oneClickPage(@RequestParam(name = "t", required = false) String token) {
		return ResponseEntity.status(HttpStatus.SEE_OTHER).location(URI.create(optOut.pageFor(token)))
				.header("Referrer-Policy", "no-referrer").build();
	}

	public record ConfirmRequest(String token, Boolean deleteData) { }

	public record LinkRequest(String email) { }
}
