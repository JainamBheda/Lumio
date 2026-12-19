package com.lumio.gmail.api;

import java.io.Serializable;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import jakarta.servlet.http.HttpSession;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.lumio.auth.api.AccountIdentityService;
import com.lumio.auth.api.GoogleOidcProperties;
import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;
import com.lumio.common.events.AccountDeleting;
import com.lumio.gmail.domain.GmailGrant;
import com.lumio.gmail.domain.TokenCipher;
import com.lumio.gmail.infrastructure.GmailConnectionStore;
import com.lumio.gmail.infrastructure.GoogleClient;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * The candidate's Gmail connection. Connecting is an OAuth code flow with state and PKCE kept in the candidate's
 * session; Lumio asks only for {@link GmailGrant#REQUESTED} and refuses (and revokes) any other grant. Tokens are
 * sealed before they are stored. Disconnecting and deleting the account revoke the grant at Google.
 */
@Service
public class GmailConnections {

	private static final Logger log = LoggerFactory.getLogger(GmailConnections.class);
	static final String SESSION_KEY = "lumio.gmail.connect";
	private static final Duration PENDING_FOR = Duration.ofMinutes(10);
	/** An access token this close to expiry is refreshed before use. */
	private static final Duration EARLY_REFRESH = Duration.ofSeconds(60);

	/** What the settings page shows. {@code address} is null when not connected. */
	public record Status(boolean available, boolean connected, boolean reconnect, String address, Instant connectedAt) { }

	public record Sent(String messageId, String threadId) { }

	/** A connect request waiting for Google's answer, kept in the session that started it. */
	record Pending(String state, String verifier, UUID userId, Instant createdAt) implements Serializable {
		private static final long serialVersionUID = 1L;
	}

	private final GmailProperties properties;
	private final GoogleOidcProperties google;
	private final GmailConnectionStore store;
	private final GoogleClient client;
	private final TokenCipher cipher;
	private final AccountIdentityService identity;
	private final ObjectMapper mapper;
	private final Clock clock;
	private final String frontend;

	public GmailConnections(GmailProperties properties, GoogleOidcProperties google, GmailConnectionStore store,
			GoogleClient client, TokenCipher cipher, AccountIdentityService identity, ObjectMapper mapper, Clock clock,
			@Value("${lumio.auth.base-url:http://localhost:3000}") String frontend) {
		this.properties = properties;
		this.google = google;
		this.store = store;
		this.client = client;
		this.cipher = cipher;
		this.identity = identity;
		this.mapper = mapper;
		this.clock = clock;
		this.frontend = frontend.endsWith("/") ? frontend.substring(0, frontend.length() - 1) : frontend;
	}

	/** Switched on, with a real Google client. */
	public boolean available() {
		return properties.enabled() && google.configured();
	}

	public Status status(String email) {
		return status(identity.requireUserId(email));
	}

	public Status status(UUID userId) {
		Optional<GmailConnectionStore.Row> row = store.find(userId);
		return new Status(available(), available() && row.map(GmailConnectionStore.Row::connected).orElse(false),
				row.map(r -> !r.connected()).orElse(false), row.map(GmailConnectionStore.Row::address).orElse(null),
				row.map(GmailConnectionStore.Row::connectedAt).orElse(null));
	}

	/** The address mail goes out from, while the connection works. */
	public Optional<String> address(UUID userId) {
		return store.find(userId).filter(GmailConnectionStore.Row::connected).map(GmailConnectionStore.Row::address);
	}

	/** Starts connecting: returns Google's consent page address and remembers state and verifier in the session. */
	public String connectUrl(String email, HttpSession session) {
		if (!available()) {
			throw new ApiException(409, ErrorCodes.GMAIL_UNAVAILABLE, "Gmail sending is off",
					"Sending from Gmail isn't switched on yet.");
		}
		UUID userId = identity.requireUserId(email);
		Pending pending = new Pending(GmailGrant.random(), GmailGrant.random(), userId, clock.instant());
		session.setAttribute(SESSION_KEY, pending);
		Map<String, String> query = new LinkedHashMap<>();
		query.put("response_type", "code");
		query.put("client_id", google.clientId());
		query.put("redirect_uri", properties.redirectUri());
		query.put("scope", GmailGrant.REQUESTED);
		// A refresh token, so queued emails can go out while the candidate is away; consent every time so Google
		// always returns one and the candidate always sees what is asked.
		query.put("access_type", "offline");
		query.put("prompt", "consent");
		query.put("state", pending.state());
		query.put("code_challenge", GmailGrant.challenge(pending.verifier()));
		query.put("code_challenge_method", "S256");
		return properties.authorizationUri() + "?" + query.entrySet().stream()
				.map(e -> e.getKey() + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
				.collect(Collectors.joining("&"));
	}

	/**
	 * Google's answer. Returns where to send the browser: the settings page with {@code gmail=} connected, denied,
	 * missing-scope, extra-scope, expired, unavailable or failed.
	 */
	public String callback(String code, String state, String error, HttpSession session, String signedInEmail) {
		Pending pending = session == null ? null : (Pending) session.getAttribute(SESSION_KEY);
		if (session != null) session.removeAttribute(SESSION_KEY);
		if (!available()) return settings("unavailable");
		if (pending == null || state == null || !pending.state().equals(state)
				|| pending.createdAt().plus(PENDING_FOR).isBefore(clock.instant())) {
			return settings("expired");
		}
		if (!signedInAs(signedInEmail, pending.userId())) return settings("expired");
		if (error != null && !error.isBlank()) return settings("access_denied".equals(error) ? "denied" : "failed");
		if (code == null || code.isBlank() || code.length() > 2048) return settings("failed");

		GoogleClient.Tokens tokens;
		try {
			tokens = client.exchange(code, pending.verifier());
		}
		catch (GoogleClient.TokenFailure failure) {
			log.warn("Gmail code exchange failed ({})", failure.error());
			return settings("failed");
		}
		GmailGrant.Verdict verdict = GmailGrant.check(tokens.scope());
		if (verdict != GmailGrant.Verdict.OK) {
			revoke(tokens);
			return settings(verdict == GmailGrant.Verdict.MISSING_SEND ? "missing-scope" : "extra-scope");
		}
		Optional<String> address = GmailGrant.address(claims(tokens.idToken()), google.clientId(), clock.instant());
		if (address.isEmpty() || tokens.refreshToken() == null) {
			log.warn("Gmail grant refused (no verified address or no refresh token)");
			revoke(tokens);
			return settings("failed");
		}
		UUID userId = pending.userId();
		Optional<GmailConnectionStore.Row> earlier = store.find(userId);
		store.save(userId, address.get(), GmailGrant.normalized(tokens.scope()),
				cipher.seal(tokens.refreshToken(), context(userId, "refresh")),
				cipher.seal(tokens.accessToken(), context(userId, "access")),
				clock.instant().plusSeconds(Math.max(60, tokens.expiresIn())), cipher.currentKeyId());
		// The grant this one replaces is of no further use.
		earlier.flatMap(row -> open(row.refreshSealed(), userId, "refresh"))
				.filter(old -> !old.equals(tokens.refreshToken())).ifPresent(client::revoke);
		return settings("connected");
	}

	/** Forgets the connection and revokes the grant at Google. Repeating it is harmless. */
	public Status disconnect(String email) {
		UUID userId = identity.requireUserId(email);
		Optional<GmailConnectionStore.Row> row = store.find(userId);
		if (row.isPresent() && store.delete(userId)) {
			open(row.get().refreshSealed(), userId, "refresh").ifPresent(client::revoke);
		}
		return status(userId);
	}

	/**
	 * Sends one finished message. Refreshes the access token when needed, and once more after a 401 (Gmail sent
	 * nothing then). Never retries a request whose outcome is unknown.
	 *
	 * @param threadId the Gmail thread to put it in, or null for a new one. When Gmail says it has no such thread (the
	 * candidate deleted it, or connected another account), nothing was sent, so it goes out as a new one.
	 * @throws GmailSendException with what is known about whether it went out
	 */
	public Sent send(UUID userId, byte[] message, String threadId) {
		if (!available()) throw new GmailSendException(GmailSendException.Kind.NOT_CONNECTED);
		GmailConnectionStore.Row row = store.find(userId)
				.orElseThrow(() -> new GmailSendException(GmailSendException.Kind.NOT_CONNECTED));
		if (!row.connected()) throw new GmailSendException(GmailSendException.Kind.RECONNECT);
		String access = accessToken(row, false);
		GoogleClient.SendReply reply = client.send(access, message, threadId);
		if (reply.status() == 401) {
			access = accessToken(row, true);
			reply = client.send(access, message, threadId);
			if (reply.status() == 401) {
				store.needsReconnect(userId, row.refreshSealed());
				throw new GmailSendException(GmailSendException.Kind.RECONNECT);
			}
		}
		if (reply.status() == 404 && threadId != null) reply = client.send(access, message, null);
		return outcome(reply);
	}

	/** Revokes the grant at Google once the account deletion commits; the row goes with the account. */
	@EventListener
	public void on(AccountDeleting event) {
		store.find(event.userId()).flatMap(row -> open(row.refreshSealed(), event.userId(), "refresh")).ifPresent(token -> {
			if (TransactionSynchronizationManager.isSynchronizationActive()) {
				TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
					@Override
					public void afterCommit() {
						client.revoke(token);
					}
				});
			}
			else {
				client.revoke(token);
			}
		});
	}

	static Sent outcome(GoogleClient.SendReply reply) {
		int status = reply.status();
		if (status >= 200 && status < 300) {
			return new Sent(reply.messageId() == null ? "unknown" : reply.messageId(), reply.threadId());
		}
		String reason = reply.reason() == null ? "" : reply.reason();
		GmailSendException.Kind kind;
		if (status == GoogleClient.SendReply.NOT_CONNECTED) kind = GmailSendException.Kind.UNREACHABLE;
		else if (status == GoogleClient.SendReply.NO_ANSWER || status >= 500) kind = GmailSendException.Kind.UNKNOWN;
		else if (status == 429 || (status == 403 && reason.toLowerCase(java.util.Locale.ROOT).contains("limit"))
				|| "RESOURCE_EXHAUSTED".equals(reason)) {
			kind = GmailSendException.Kind.RATE_LIMITED;
		}
		else if (status == 403 && ("insufficientPermissions".equals(reason) || "PERMISSION_DENIED".equals(reason))) {
			kind = GmailSendException.Kind.RECONNECT;
		}
		else kind = GmailSendException.Kind.REFUSED;
		throw new GmailSendException(kind);
	}

	private String accessToken(GmailConnectionStore.Row row, boolean force) {
		UUID userId = row.userId();
		String refresh = open(row.refreshSealed(), userId, "refresh").orElse(null);
		if (refresh == null) {
			// Sealed with a key this backend no longer has: only a new connection helps.
			store.needsReconnect(userId, row.refreshSealed());
			throw new GmailSendException(GmailSendException.Kind.RECONNECT);
		}
		if (!force && row.accessSealed() != null && row.accessExpiresAt() != null
				&& row.accessExpiresAt().isAfter(clock.instant().plus(EARLY_REFRESH))) {
			Optional<String> access = open(row.accessSealed(), userId, "access");
			if (access.isPresent()) {
				if (!cipher.current(row.refreshSealed())) reseal(row, refresh, access.get(), row.accessExpiresAt());
				return access.get();
			}
		}
		GoogleClient.Tokens fresh;
		try {
			fresh = client.refresh(refresh);
		}
		catch (GoogleClient.TokenFailure failure) {
			if (failure.invalidGrant()) {
				store.needsReconnect(userId, row.refreshSealed());
				throw new GmailSendException(GmailSendException.Kind.RECONNECT);
			}
			log.warn("Gmail token refresh failed ({})", failure.error());
			throw new GmailSendException(GmailSendException.Kind.UNREACHABLE);
		}
		Instant expires = clock.instant().plusSeconds(Math.max(60, fresh.expiresIn()));
		if (cipher.current(row.refreshSealed())) {
			store.access(userId, row.refreshSealed(), cipher.seal(fresh.accessToken(), context(userId, "access")), expires);
		}
		else {
			reseal(row, refresh, fresh.accessToken(), expires);
		}
		return fresh.accessToken();
	}

	/** Seals both tokens again with the current key, retiring the old one for this row. */
	private void reseal(GmailConnectionStore.Row row, String refresh, String access, Instant accessExpires) {
		UUID userId = row.userId();
		store.reseal(userId, row.refreshSealed(), cipher.seal(refresh, context(userId, "refresh")),
				cipher.seal(access, context(userId, "access")), accessExpires, cipher.currentKeyId());
	}

	private Optional<String> open(String sealed, UUID userId, String kind) {
		try {
			return Optional.of(cipher.open(sealed, context(userId, kind)));
		}
		catch (IllegalArgumentException exception) {
			return Optional.empty();
		}
	}

	/** The browser that returns from Google is still signed in to the account that started connecting. */
	private boolean signedInAs(String email, UUID userId) {
		if (email == null) return false;
		try {
			return identity.requireUserId(email).equals(userId);
		}
		catch (ApiException signedOut) {
			return false;
		}
	}

	private void revoke(GoogleClient.Tokens tokens) {
		client.revoke(tokens.refreshToken() != null ? tokens.refreshToken() : tokens.accessToken());
	}

	private JsonNode claims(String idToken) {
		if (idToken == null) return null;
		String[] parts = idToken.split("\\.");
		if (parts.length < 2) return null;
		try {
			return mapper.readTree(new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8));
		}
		catch (RuntimeException exception) {
			return null;
		}
	}

	private String settings(String result) {
		return frontend + "/settings?gmail=" + result + "#inbox";
	}

	private static String context(UUID userId, String kind) {
		return "gmail:" + userId + ":" + kind;
	}
}
