package com.lumio.auth.api;

import java.time.Clock;
import java.time.Duration;
import java.util.UUID;

import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.lumio.auth.domain.AuthTokenGenerator;
import com.lumio.auth.domain.AuthTokenHasher;
import com.lumio.auth.domain.EmailAddress;
import com.lumio.auth.infrastructure.GoogleOidcClaimsValidator;
import com.lumio.auth.infrastructure.OidcLinkRequestEntity;
import com.lumio.auth.infrastructure.OidcLinkRequestRepository;
import com.lumio.auth.infrastructure.UserAccountEntity;
import com.lumio.auth.infrastructure.UserAccountRepository;
import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;

/** Issues and consumes the explicit, single-use Google account-link request. */
@Service
public final class GoogleOidcLinkService {

	public static final String LINK_SESSION_ATTRIBUTE = "lumio.oidc.link-token";

	private final AuthService authService;
	private final UserAccountRepository userRepository;
	private final OidcLinkRequestRepository linkRepository;
	private final AuthTokenGenerator tokenGenerator;
	private final AuthTokenHasher tokenHasher;
	private final AuthRequestValidator validator;
	private final GoogleOidcProperties properties;
	private final Clock clock;

	public GoogleOidcLinkService(AuthService authService, UserAccountRepository userRepository,
			OidcLinkRequestRepository linkRepository, AuthTokenGenerator tokenGenerator,
			AuthTokenHasher tokenHasher, AuthRequestValidator validator, GoogleOidcProperties properties,
			Clock clock) {
		this.authService = authService;
		this.userRepository = userRepository;
		this.linkRepository = linkRepository;
		this.tokenGenerator = tokenGenerator;
		this.tokenHasher = tokenHasher;
		this.validator = validator;
		this.properties = properties;
		this.clock = clock;
	}

	/** Requires proof of the current account password before starting a link. */
	@Transactional
	public String issue(String authenticatedEmail, String password) {
		if (authenticatedEmail == null || authenticatedEmail.isBlank()) {
			throw unauthorized();
		}
		Authentication verified = authService.authenticate(authenticatedEmail, password);
		String email = EmailAddress.normalize(verified.getName());
		UserAccountEntity account = userRepository.findByEmail(email).orElseThrow(GoogleOidcLinkService::unauthorized);

		String rawToken = tokenGenerator.generate();
		OidcLinkRequestEntity request = new OidcLinkRequestEntity(UUID.randomUUID(), account.id(),
				GoogleOidcClaimsValidator.PROVIDER, tokenHasher.hash(rawToken),
				clock.instant().plus(Duration.ofMinutes(properties.linkTokenMinutes())));
		linkRepository.save(request);
		return rawToken;
	}

	/** Atomically consumes a link token and returns the account it authorized. */
	@Transactional
	public UUID consume(String rawToken, String claimedEmail) {
		validator.validateToken(rawToken);
		String tokenHash = tokenHasher.hash(rawToken);
		OidcLinkRequestEntity request = linkRepository
				.findConsumable(tokenHash, GoogleOidcClaimsValidator.PROVIDER, clock.instant())
				.orElseThrow(GoogleOidcLinkService::invalidToken);
		UserAccountEntity account = userRepository.findById(request.userId())
				.orElseThrow(GoogleOidcLinkService::invalidToken);
		if (!account.email().equals(EmailAddress.normalize(claimedEmail))) {
			throw invalidToken();
		}
		request.consume(clock.instant());
		linkRepository.saveAndFlush(request);
		return account.id();
	}

	private static ApiException unauthorized() {
		return new ApiException(401, ErrorCodes.UNAUTHORIZED, "Unauthorized", "Authentication is required.");
	}

	private static ApiException invalidToken() {
		return new ApiException(400, ErrorCodes.TOKEN_INVALID, "Invalid token",
				"The link is invalid or has expired.");
	}

}
