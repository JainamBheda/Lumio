package com.lumio.auth.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;

import com.lumio.auth.api.GoogleOidcAccountService;
import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;

/** Verifies safe first login and explicit-only linking for Google identities. */
class GoogleOidcAccountServiceTest {

	private ExternalIdentityRepository identityRepository;
	private UserAccountRepository userRepository;
	private GoogleOidcAccountService service;

	@BeforeEach
	void setUp() {
		GoogleOidcClaimsValidator validator = mock(GoogleOidcClaimsValidator.class);
		identityRepository = mock(ExternalIdentityRepository.class);
		userRepository = mock(UserAccountRepository.class);
		AuthUserDetailsService userDetailsService = mock(AuthUserDetailsService.class);
		when(userDetailsService.loadUserByUsername(anyString())).thenReturn(
				User.withUsername(GoogleOidcTestFixtures.EMAIL).password("").roles("USER").build());
		when(userRepository.findById(any(UUID.class))).thenAnswer(invocation -> Optional.of(
				new UserAccountEntity(invocation.getArgument(0), GoogleOidcTestFixtures.EMAIL, null,
						GoogleOidcTestFixtures.NOW)));
		service = new GoogleOidcAccountService(validator, identityRepository, userRepository,
				userDetailsService, Clock.fixed(GoogleOidcTestFixtures.NOW, ZoneOffset.UTC));
	}

	@Test
	void firstLoginCreatesOidcOnlyAccountAndStoresSubject() {
		when(identityRepository.findByProviderAndSubject("google", GoogleOidcTestFixtures.SUBJECT))
				.thenReturn(Optional.empty());
		when(userRepository.findByEmail(GoogleOidcTestFixtures.EMAIL)).thenReturn(Optional.empty());

		UserDetails principal = service.signIn(
				GoogleOidcTestFixtures.oidcUser(GoogleOidcTestFixtures.idToken()),
				GoogleOidcTestFixtures.registration());

		ArgumentCaptor<UserAccountEntity> accountCaptor = ArgumentCaptor.forClass(UserAccountEntity.class);
		verify(userRepository).saveAndFlush(accountCaptor.capture());
		UserAccountEntity created = accountCaptor.getValue();
		assertThat(created.email()).isEqualTo(GoogleOidcTestFixtures.EMAIL);
		assertThat(created.passwordHash()).isNull();
		assertThat(created.emailVerifiedAt()).isEqualTo(GoogleOidcTestFixtures.NOW);

		ArgumentCaptor<ExternalIdentityEntity> identityCaptor =
				ArgumentCaptor.forClass(ExternalIdentityEntity.class);
		verify(identityRepository).saveAndFlush(identityCaptor.capture());
		ExternalIdentityEntity identity = identityCaptor.getValue();
		assertThat(identity.userId()).isEqualTo(created.id());
		assertThat(identity.provider()).isEqualTo("google");
		assertThat(identity.subject()).isEqualTo(GoogleOidcTestFixtures.SUBJECT);
		assertThat(principal.getUsername()).isEqualTo(GoogleOidcTestFixtures.EMAIL);
	}

	@Test
	void firstLoginNeverMergesIntoAnExistingEmailAccount() {
		when(identityRepository.findByProviderAndSubject("google", GoogleOidcTestFixtures.SUBJECT))
				.thenReturn(Optional.empty());
		when(userRepository.findByEmail(GoogleOidcTestFixtures.EMAIL))
				.thenReturn(Optional.of(new UserAccountEntity(UUID.randomUUID(),
						GoogleOidcTestFixtures.EMAIL, "stored-hash", GoogleOidcTestFixtures.NOW)));

		assertThatThrownBy(() -> service.signIn(
				GoogleOidcTestFixtures.oidcUser(GoogleOidcTestFixtures.idToken()),
				GoogleOidcTestFixtures.registration()))
				.isInstanceOf(ApiException.class)
				.satisfies(exception -> assertThat(((ApiException) exception).code())
						.isEqualTo(ErrorCodes.ACCOUNT_LINK_REQUIRED));
		verify(userRepository, never()).saveAndFlush(any());
		verify(identityRepository, never()).saveAndFlush(any());
	}

	@Test
	void knownSubjectSignsInWithoutCreatingAnotherAccount() {
		UUID userId = UUID.randomUUID();
		when(identityRepository.findByProviderAndSubject("google", GoogleOidcTestFixtures.SUBJECT))
				.thenReturn(Optional.of(new ExternalIdentityEntity(UUID.randomUUID(), userId,
						"google", GoogleOidcTestFixtures.SUBJECT)));

		UserDetails principal = service.signIn(
				GoogleOidcTestFixtures.oidcUser(GoogleOidcTestFixtures.idToken()),
				GoogleOidcTestFixtures.registration());

		assertThat(principal.getUsername()).isEqualTo(GoogleOidcTestFixtures.EMAIL);
		verify(userRepository, never()).saveAndFlush(any());
		verify(identityRepository, never()).saveAndFlush(any());
	}

	@Test
	void explicitLinkCreatesIdentityAndVerifiesEmail() {
		UUID userId = UUID.randomUUID();
		UserAccountEntity account = new UserAccountEntity(userId, GoogleOidcTestFixtures.EMAIL,
				"stored-hash", GoogleOidcTestFixtures.NOW);
		when(userRepository.findById(userId)).thenReturn(Optional.of(account));
		when(identityRepository.findByProviderAndSubject("google", GoogleOidcTestFixtures.SUBJECT))
				.thenReturn(Optional.empty());

		UserDetails principal = service.linkAndSignIn(userId,
				GoogleOidcTestFixtures.oidcUser(GoogleOidcTestFixtures.idToken()),
				GoogleOidcTestFixtures.registration());

		ArgumentCaptor<ExternalIdentityEntity> identityCaptor =
				ArgumentCaptor.forClass(ExternalIdentityEntity.class);
		verify(identityRepository).saveAndFlush(identityCaptor.capture());
		assertThat(identityCaptor.getValue().userId()).isEqualTo(userId);
		assertThat(identityCaptor.getValue().subject()).isEqualTo(GoogleOidcTestFixtures.SUBJECT);
		assertThat(account.emailVerifiedAt()).isEqualTo(GoogleOidcTestFixtures.NOW);
		assertThat(principal.getUsername()).isEqualTo(GoogleOidcTestFixtures.EMAIL);
	}

	@Test
	void explicitLinkRejectsGoogleEmailThatDoesNotMatchTheAccount() {
		UUID userId = UUID.randomUUID();
		when(userRepository.findById(userId)).thenReturn(Optional.of(new UserAccountEntity(
				userId, "different@example.com", "stored-hash", GoogleOidcTestFixtures.NOW)));

		assertThatThrownBy(() -> service.linkAndSignIn(userId,
				GoogleOidcTestFixtures.oidcUser(GoogleOidcTestFixtures.idToken()),
				GoogleOidcTestFixtures.registration()))
				.isInstanceOf(ApiException.class)
				.satisfies(exception -> assertThat(((ApiException) exception).code())
						.isEqualTo(ErrorCodes.UNAUTHORIZED));
		verify(identityRepository, never()).saveAndFlush(any());
	}

	@Test
	void explicitLinkRejectsSubjectOwnedByAnotherAccount() {
		UUID userId = UUID.randomUUID();
		when(userRepository.findById(userId)).thenReturn(Optional.of(new UserAccountEntity(
				userId, GoogleOidcTestFixtures.EMAIL, "stored-hash", GoogleOidcTestFixtures.NOW)));
		when(identityRepository.findByProviderAndSubject("google", GoogleOidcTestFixtures.SUBJECT))
				.thenReturn(Optional.of(new ExternalIdentityEntity(UUID.randomUUID(), UUID.randomUUID(),
						"google", GoogleOidcTestFixtures.SUBJECT)));

		assertThatThrownBy(() -> service.linkAndSignIn(userId,
				GoogleOidcTestFixtures.oidcUser(GoogleOidcTestFixtures.idToken()),
				GoogleOidcTestFixtures.registration()))
				.isInstanceOf(ApiException.class)
				.satisfies(exception -> assertThat(((ApiException) exception).code())
						.isEqualTo(ErrorCodes.UNAUTHORIZED));
		verify(identityRepository, never()).saveAndFlush(any());
	}

}
