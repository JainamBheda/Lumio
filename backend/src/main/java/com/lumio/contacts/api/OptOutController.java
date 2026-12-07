package com.lumio.contacts.api;

import org.springframework.http.HttpStatus;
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

	public record ConfirmRequest(String token, Boolean deleteData) { }

	public record LinkRequest(String email) { }
}
