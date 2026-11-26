package com.lumio.auth.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;

import com.lumio.auth.api.AuthRequestValidator;
import com.lumio.auth.api.AuthService;
import com.lumio.auth.api.GoogleOidcLinkService;
import com.lumio.auth.domain.AuthTokenGenerator;
import com.lumio.auth.domain.AuthTokenHasher;
import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;

/** Verifies hashed, single-use, password-confirmed Google link requests. */
class GoogleOidcLinkServiceTest {

	private static final String PASSWORD = "correct-password-123";
	private static final String RAW_TOKEN = "r".repeat(43);
	private static final String TOKEN_HASH = "h".repeat(64);

	private AuthService authService;
	private UserAccountRepository userRepository;
	private OidcLinkRequestRepository linkRepository;
	private GoogleOidcLinkService service;

	@BeforeEach
	void setUp() {
		authService = mock(AuthService.class);
		userRepository = mock(UserAccountRepository.class);
		linkRepository = mock(OidcLinkRequestRepository.class);
		AuthTokenGenerator generator = mock(AuthTokenGenerator.class);
		AuthTokenHasher hasher = mock(AuthTokenHasher.class);
		when(generator.generate()).thenReturn(RAW_TOKEN);
		when(hasher.hash(RAW_TOKEN)).thenReturn(TOKEN_HASH);
		service = new GoogleOidcLinkService(authService, userRepository, linkRepository,
				generator, hasher, new AuthRequestValidator(), GoogleOidcTestFixtures.properties(),
				Clock.fixed(GoogleOidcTestFixtures.NOW, ZoneOffset.UTC));
	}

	@Test
	void issueRequiresPasswordAndPersistsOnlyTheHash() {
		UUID userId = UUID.randomUUID();
		when(authService.authenticate(GoogleOidcTestFixtures.EMAIL, PASSWORD)).thenReturn(
				UsernamePasswordAuthenticationToken.authenticated(GoogleOidcTestFixtures.EMAIL, null, List.of()));
		when(userRepository.findByEmail(GoogleOidcTestFixtures.EMAIL)).thenReturn(Optional.of(
				new UserAccountEntity(userId, GoogleOidcTestFixtures.EMAIL, "stored-hash",
						GoogleOidcTestFixtures.NOW)));

		String rawToken = service.issue(GoogleOidcTestFixtures.EMAIL, PASSWORD);

		assertThat(rawToken).isEqualTo(RAW_TOKEN);
		ArgumentCaptor<OidcLinkRequestEntity> requestCaptor =
				ArgumentCaptor.forClass(OidcLinkRequestEntity.class);
		verify(linkRepository).save(requestCaptor.capture());
		OidcLinkRequestEntity request = requestCaptor.getValue();
		assertThat(request.userId()).isEqualTo(userId);
		assertThat(request.provider()).isEqualTo("google");
		assertThat(request.tokenHash()).isEqualTo(TOKEN_HASH).isNotEqualTo(RAW_TOKEN);
		assertThat(request.expiresAt()).isEqualTo(
				GoogleOidcTestFixtures.NOW.plus(Duration.ofMinutes(10)));
	}

	@Test
	void issueRejectsWrongPassword() {
		when(authService.authenticate(GoogleOidcTestFixtures.EMAIL, PASSWORD))
				.thenThrow(new ApiException(401, ErrorCodes.UNAUTHORIZED, "Unauthorized",
						"The email or password is incorrect."));

		assertThatThrownBy(() -> service.issue(GoogleOidcTestFixtures.EMAIL, PASSWORD))
				.isInstanceOf(ApiException.class);
		verify(linkRepository, never()).save(org.mockito.ArgumentMatchers.any());
	}

	@Test
	void consumeMarksTheRequestUsedAndReturnsTheAuthorizedAccount() {
		UUID userId = UUID.randomUUID();
		OidcLinkRequestEntity request = new OidcLinkRequestEntity(UUID.randomUUID(), userId,
				"google", TOKEN_HASH, GoogleOidcTestFixtures.NOW.plusSeconds(600));
		when(linkRepository.findConsumable(TOKEN_HASH, "google", GoogleOidcTestFixtures.NOW))
				.thenReturn(Optional.of(request));
		when(userRepository.findById(userId)).thenReturn(Optional.of(new UserAccountEntity(
				userId, GoogleOidcTestFixtures.EMAIL, "stored-hash", GoogleOidcTestFixtures.NOW)));

		UUID result = service.consume(RAW_TOKEN, GoogleOidcTestFixtures.EMAIL);

		assertThat(result).isEqualTo(userId);
		assertThat(request.consumedAt()).isEqualTo(GoogleOidcTestFixtures.NOW);
		verify(linkRepository).saveAndFlush(request);
	}

	@Test
	void consumeRejectsAnUnknownOrExpiredToken() {
		when(linkRepository.findConsumable(TOKEN_HASH, "google", GoogleOidcTestFixtures.NOW))
				.thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.consume(RAW_TOKEN, GoogleOidcTestFixtures.EMAIL))
				.isInstanceOf(ApiException.class)
				.satisfies(exception -> assertThat(((ApiException) exception).code())
						.isEqualTo(ErrorCodes.TOKEN_INVALID));
		verify(linkRepository, never()).saveAndFlush(org.mockito.ArgumentMatchers.any());
	}

	@Test
	void consumeRejectsAGoogleEmailThatDoesNotMatchTheAuthorizedAccount() {
		UUID userId = UUID.randomUUID();
		OidcLinkRequestEntity request = new OidcLinkRequestEntity(UUID.randomUUID(), userId,
				"google", TOKEN_HASH, GoogleOidcTestFixtures.NOW.plusSeconds(600));
		when(linkRepository.findConsumable(TOKEN_HASH, "google", GoogleOidcTestFixtures.NOW))
				.thenReturn(Optional.of(request));
		when(userRepository.findById(userId)).thenReturn(Optional.of(new UserAccountEntity(
				userId, "different@example.com", "stored-hash", GoogleOidcTestFixtures.NOW)));

		assertThatThrownBy(() -> service.consume(RAW_TOKEN, GoogleOidcTestFixtures.EMAIL))
				.isInstanceOf(ApiException.class)
				.satisfies(exception -> assertThat(((ApiException) exception).code())
						.isEqualTo(ErrorCodes.TOKEN_INVALID));
		assertThat(request.consumedAt()).isNull();
		verify(linkRepository, never()).saveAndFlush(org.mockito.ArgumentMatchers.any());
	}

}
