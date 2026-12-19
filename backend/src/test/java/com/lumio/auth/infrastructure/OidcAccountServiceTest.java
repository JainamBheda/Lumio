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
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

import com.lumio.auth.api.AuthSessionService;
import com.lumio.auth.api.OidcAccountService;
import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;

/** Verifies sign-up, sign-in to existing accounts and explicit linking with Google and LinkedIn. */
class OidcAccountServiceTest {

	private ExternalIdentityRepository identityRepository;
	private UserAccountRepository userRepository;
	private AuthSessionService sessions;
	private OidcAccountService service;

	@BeforeEach
	void setUp() {
		OidcClaimsValidator validator = mock(OidcClaimsValidator.class);
		identityRepository = mock(ExternalIdentityRepository.class);
		userRepository = mock(UserAccountRepository.class);
		sessions = mock(AuthSessionService.class);
		AuthUserDetailsService userDetailsService = mock(AuthUserDetailsService.class);
		when(userDetailsService.loadUserByUsername(anyString())).thenReturn(
				User.withUsername(GoogleOidcTestFixtures.EMAIL).password("").roles("USER").build());
		when(userRepository.findById(any(UUID.class))).thenAnswer(invocation -> Optional.of(
				new UserAccountEntity(invocation.getArgument(0), GoogleOidcTestFixtures.EMAIL, null,
						GoogleOidcTestFixtures.NOW)));
		service = new OidcAccountService(validator, identityRepository, userRepository,
				userDetailsService, Clock.fixed(GoogleOidcTestFixtures.NOW, ZoneOffset.UTC), sessions);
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
	void googleSignInLinksAProvenAccountAndKeepsItsPassword() {
		UserAccountEntity account = existingAccount();
		account.setEmailVerifiedAt(GoogleOidcTestFixtures.NOW);

		service.signIn(GoogleOidcTestFixtures.workspaceUser(), GoogleOidcTestFixtures.registration());

		ArgumentCaptor<ExternalIdentityEntity> identity = ArgumentCaptor.forClass(ExternalIdentityEntity.class);
		verify(identityRepository).saveAndFlush(identity.capture());
		assertThat(identity.getValue().userId()).isEqualTo(account.id());
		assertThat(identity.getValue().subject()).isEqualTo(GoogleOidcTestFixtures.SUBJECT);
		assertThat(account.passwordHash()).isEqualTo("stored-hash");
		verify(sessions, never()).revokeAll(anyString());
	}

	@Test
	void googleSignInRemovesAnUnprovenPasswordAndEndsItsSessions() {
		UserAccountEntity account = existingAccount();

		service.signIn(GoogleOidcTestFixtures.workspaceUser(), GoogleOidcTestFixtures.registration());

		verify(identityRepository).saveAndFlush(any(ExternalIdentityEntity.class));
		assertThat(account.passwordHash()).isNull();
		assertThat(account.emailVerifiedAt()).isEqualTo(GoogleOidcTestFixtures.NOW);
		verify(sessions).revokeAll(GoogleOidcTestFixtures.EMAIL);
	}

	@Test
	void addressGoogleDoesNotRunStillNeedsThePassword() {
		existingAccount();

		assertLinkRequired(GoogleOidcTestFixtures.oidcUser(GoogleOidcTestFixtures.idToken()));
	}

	@Test
	void accountAlreadyLinkedToAnotherGoogleSubjectIsNotRelinked() {
		UserAccountEntity account = existingAccount();
		when(identityRepository.findByUserId(account.id())).thenReturn(List.of(
				new ExternalIdentityEntity(UUID.randomUUID(), account.id(), "google", "another-subject")));

		assertLinkRequired(GoogleOidcTestFixtures.workspaceUser());
	}

	private UserAccountEntity existingAccount() {
		UserAccountEntity account = new UserAccountEntity(UUID.randomUUID(), GoogleOidcTestFixtures.EMAIL,
				"stored-hash", GoogleOidcTestFixtures.NOW);
		when(userRepository.findByEmail(GoogleOidcTestFixtures.EMAIL)).thenReturn(Optional.of(account));
		return account;
	}

	private void assertLinkRequired(OidcUser user) {
		assertThatThrownBy(() -> service.signIn(user, GoogleOidcTestFixtures.registration()))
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

	@Test
	void firstLinkedInLoginCreatesAnAccountWithoutProvingItsAddress() {
		when(userRepository.findByEmail(GoogleOidcTestFixtures.EMAIL)).thenReturn(Optional.empty());

		service.signIn(GoogleOidcTestFixtures.linkedInUser("true"), GoogleOidcTestFixtures.linkedInRegistration());

		ArgumentCaptor<UserAccountEntity> account = ArgumentCaptor.forClass(UserAccountEntity.class);
		verify(userRepository).saveAndFlush(account.capture());
		assertThat(account.getValue().email()).isEqualTo(GoogleOidcTestFixtures.EMAIL);
		assertThat(account.getValue().passwordHash()).isNull();
		// Admin access needs a proven address; LinkedIn's word is not enough for that.
		assertThat(account.getValue().emailVerifiedAt()).isNull();
		ArgumentCaptor<ExternalIdentityEntity> identity = ArgumentCaptor.forClass(ExternalIdentityEntity.class);
		verify(identityRepository).saveAndFlush(identity.capture());
		assertThat(identity.getValue().provider()).isEqualTo("linkedin");
		assertThat(identity.getValue().subject()).isEqualTo(GoogleOidcTestFixtures.LINKEDIN_SUBJECT);
	}

	@Test
	void linkedInNeverTakesOverARegisteredEmailNotEvenGmail() {
		UserAccountEntity account = new UserAccountEntity(UUID.randomUUID(), "person@gmail.com",
				"stored-hash", GoogleOidcTestFixtures.NOW);
		when(userRepository.findByEmail("person@gmail.com")).thenReturn(Optional.of(account));
		OidcUser user = GoogleOidcTestFixtures.oidcUser(GoogleOidcTestFixtures.idToken(
				"https://www.linkedin.com/oauth", "linkedin-client-id", GoogleOidcTestFixtures.NOW.plusSeconds(3600),
				"", "person@gmail.com", true));

		assertThatThrownBy(() -> service.signIn(user, GoogleOidcTestFixtures.linkedInRegistration()))
				.isInstanceOf(ApiException.class)
				.satisfies(exception -> {
					assertThat(((ApiException) exception).code()).isEqualTo(ErrorCodes.ACCOUNT_LINK_REQUIRED);
					assertThat(exception).hasMessageContaining("LinkedIn");
				});
		assertThat(account.passwordHash()).isEqualTo("stored-hash");
		verify(identityRepository, never()).saveAndFlush(any());
		verify(sessions, never()).revokeAll(anyString());
	}

	@Test
	void aPasswordConfirmedLinkedInLinkStoresTheIdentityOnly() {
		UUID userId = UUID.randomUUID();
		UserAccountEntity account = new UserAccountEntity(userId, GoogleOidcTestFixtures.EMAIL,
				"stored-hash", GoogleOidcTestFixtures.NOW);
		when(userRepository.findById(userId)).thenReturn(Optional.of(account));

		service.linkAndSignIn(userId, GoogleOidcTestFixtures.linkedInUser("true"),
				GoogleOidcTestFixtures.linkedInRegistration());

		ArgumentCaptor<ExternalIdentityEntity> identity = ArgumentCaptor.forClass(ExternalIdentityEntity.class);
		verify(identityRepository).saveAndFlush(identity.capture());
		assertThat(identity.getValue().userId()).isEqualTo(userId);
		assertThat(identity.getValue().provider()).isEqualTo("linkedin");
		assertThat(account.passwordHash()).isEqualTo("stored-hash");
		assertThat(account.emailVerifiedAt()).isNull();
	}

}
