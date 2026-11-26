package com.lumio.auth.api;

import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.lumio.auth.api.AuthResponses.CsrfResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/** Gives the browser a CSRF token before it submits an auth form. */
@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "auth", description = "Identity and account security")
public final class CsrfController {

	private final CsrfTokenRepository csrfTokenRepository;

	public CsrfController(CsrfTokenRepository csrfTokenRepository) {
		this.csrfTokenRepository = csrfTokenRepository;
	}

	@GetMapping("/csrf")
	@Operation(summary = "Read the CSRF token",
			description = "Also sets the readable XSRF-TOKEN cookie used by the frontend client.")
	public CsrfResponse csrf(HttpServletRequest request, HttpServletResponse response) {
		// CsrfFilter exposes the XOR-masked token expected in the request header.
		// Reading it also persists the raw token in the XSRF-TOKEN cookie.
		CsrfToken token = (CsrfToken) request.getAttribute(CsrfToken.class.getName());
		if (token == null) {
			token = csrfTokenRepository.loadToken(request);
			if (token == null) {
				token = csrfTokenRepository.generateToken(request);
				csrfTokenRepository.saveToken(token, request, response);
			}
		}
		return new CsrfResponse(token.getToken());
	}

}
