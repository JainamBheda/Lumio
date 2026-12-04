package com.lumio.auth.api;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.lumio.auth.api.AuthRequests.CredentialsRequest;
import com.lumio.auth.api.AuthRequests.EmailRequest;
import com.lumio.auth.api.AuthRequests.PasswordRequest;
import com.lumio.auth.api.AuthRequests.PasswordResetRequest;
import com.lumio.auth.api.AuthRequests.VerifyEmailRequest;
import com.lumio.auth.api.AuthResponses.MessageResponse;
import com.lumio.auth.api.AuthResponses.SessionDetails;
import com.lumio.auth.api.AuthResponses.SessionResponse;
import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;

/** Email/password auth endpoints. All email responses are deliberately generic. */
@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "auth", description = "Identity and account security")
public final class AuthController {

	private final AuthService service;
	private final AuthSessionService sessions;
	private final GoogleOidcLinkService googleLinks;

	private final com.lumio.common.security.AdminAuthorizationService admins;

	public AuthController(AuthService service, AuthSessionService sessions, GoogleOidcLinkService googleLinks,
			com.lumio.common.security.AdminAuthorizationService admins) {
		this.admins = admins;
		this.service = service;
		this.sessions = sessions;
		this.googleLinks = googleLinks;
	}

	@PostMapping("/register")
	@Operation(summary = "Register an email account",
			description = "Creates an unverified account when eligible and sends a verification link. "
					+ "The response is the same for every syntactically valid address.")
	@ApiResponse(responseCode = "202", description = "Request accepted")
	public ResponseEntity<MessageResponse> register(@Valid @RequestBody CredentialsRequest request) {
		service.register(request.email(), request.password());
		return ResponseEntity.accepted().body(new MessageResponse(AuthService.GENERIC_EMAIL_RESPONSE));
	}

	@PostMapping("/login")
	@Operation(summary = "Start a server-side session", description = "Sets an HttpOnly session cookie on success.")
	@ApiResponse(responseCode = "200", description = "Authenticated")
	@ApiResponse(responseCode = "401", description = "Invalid credentials")
	public SessionResponse login(@Valid @RequestBody CredentialsRequest request,
			HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
		Authentication authentication = service.authenticate(request.email(), request.password());
		sessions.establish(httpRequest, httpResponse, authentication);
		return new SessionResponse("authenticated");
	}

	@PostMapping("/logout")
	@Operation(summary = "End the current session")
	@ApiResponse(responseCode = "204", description = "Session cleared")
	public ResponseEntity<Void> logout(HttpServletRequest request, HttpServletResponse response) {
		sessions.clear(request, response);
		return ResponseEntity.noContent().build();
	}

	@GetMapping("/me")
	@Operation(summary = "Describe the current session")
	@ApiResponse(responseCode = "200", description = "Authenticated session")
	@ApiResponse(responseCode = "401", description = "No authenticated session")
	public SessionDetails me(@AuthenticationPrincipal UserDetails principal) {
		if (principal == null) {
			throw new ApiException(401, ErrorCodes.UNAUTHORIZED, "Unauthorized", "Authentication is required.");
		}
		return new SessionDetails(true, principal.getUsername(), admins.isAdmin(principal.getUsername()));
	}

	@PostMapping("/verify-email/request")
	@Operation(summary = "Send or resend a verification link")
	@ApiResponse(responseCode = "202", description = "Request accepted")
	public ResponseEntity<MessageResponse> requestVerification(@Valid @RequestBody EmailRequest request) {
		service.requestVerification(request.email());
		return ResponseEntity.accepted().body(new MessageResponse(AuthService.GENERIC_EMAIL_RESPONSE));
	}

	@PostMapping("/verify-email")
	@Operation(summary = "Verify an email address",
			description = "Needs the emailed token and the account password, so a link alone cannot "
					+ "activate a password that someone else chose.")
	@ApiResponse(responseCode = "200", description = "Email verified")
	@ApiResponse(responseCode = "400", description = "Invalid or expired token")
	public SessionResponse verifyEmail(@Valid @RequestBody VerifyEmailRequest request) {
		service.verifyEmail(request.token(), request.password());
		return new SessionResponse("verified");
	}

	@PostMapping("/password-reset/request")
	@Operation(summary = "Send password reset instructions")
	@ApiResponse(responseCode = "202", description = "Request accepted")
	public ResponseEntity<MessageResponse> requestPasswordReset(@Valid @RequestBody EmailRequest request) {
		service.requestPasswordReset(request.email());
		return ResponseEntity.accepted().body(new MessageResponse(AuthService.GENERIC_RESET_RESPONSE));
	}

	@PostMapping("/password-reset/confirm")
	@Operation(summary = "Set a new password with a single-use token")
	@ApiResponse(responseCode = "200", description = "Password updated")
	@ApiResponse(responseCode = "400", description = "Invalid or expired token")
	public SessionResponse confirmPasswordReset(@Valid @RequestBody PasswordResetRequest request) {
		service.resetPassword(request.token(), request.password());
		return new SessionResponse("password-updated");
	}

	@PostMapping("/google/link/start")
	@Operation(summary = "Start an explicit Google account link",
			description = "Requires an authenticated session and the current account password. "
					+ "The opaque link token is kept in the server-side session, not in the response.")
	@ApiResponse(responseCode = "202", description = "Link started; continue with Google")
	@ApiResponse(responseCode = "401", description = "Authentication or password verification failed")
	public ResponseEntity<MessageResponse> startGoogleLink(
			@AuthenticationPrincipal UserDetails principal,
			@Valid @RequestBody PasswordRequest request,
			HttpServletRequest httpRequest) {
		String rawToken = googleLinks.issue(principal == null ? null : principal.getUsername(), request.password());
		httpRequest.getSession(true).setAttribute(GoogleOidcLinkService.LINK_SESSION_ATTRIBUTE, rawToken);
		return ResponseEntity.accepted().body(new MessageResponse(
				"Continue with Google to finish linking your account."));
	}

}
