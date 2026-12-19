package com.lumio.auth.api;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.lumio.auth.domain.AuthTokenGenerator;
import com.lumio.auth.domain.AuthTokenHasher;
import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;

/**
 * Connection keys for the browser extension. A key signs in to the form helper's API only ({@code /api/v1/extension/**}),
 * never to the account: it can't change the password, read email drafts or delete anything. The candidate creates it in
 * Settings, sees it once, and can end it there. A password reset ends it too, and so does not using it for 90 days.
 */
@Service
public class ExtensionKeyService {

	/** Marks the key for people and for log redaction. */
	public static final String PREFIX = "plx_";
	static final Duration UNUSED_LIMIT = Duration.ofDays(90);
	private static final Pattern KEY = Pattern.compile(PREFIX + "[A-Za-z0-9_-]{43}");
	private static final String STORE = "https://chromewebstore.google.com/";

	/** {@code available} is false while the extension is switched off; {@code storeUrl} is where to install it, if published. */
	public record Status(boolean available, String storeUrl, boolean connected, Instant createdAt, Instant lastUsedAt) { }

	/** {@code key} is shown to the candidate once and can't be read again. */
	public record Created(String key, Status status) { }

	private final AccountIdentityService identity;
	private final JdbcTemplate jdbc;
	private final AuthTokenGenerator generator;
	private final AuthTokenHasher hasher;
	private final Clock clock;
	private final boolean enabled;
	private final String storeUrl;

	public ExtensionKeyService(AccountIdentityService identity, JdbcTemplate jdbc, AuthTokenGenerator generator,
			AuthTokenHasher hasher, Clock clock, @Value("${lumio.extension.enabled:false}") boolean enabled,
			@Value("${lumio.extension.store-url:}") String storeUrl) {
		this.identity = identity;
		this.jdbc = jdbc;
		this.generator = generator;
		this.hasher = hasher;
		this.clock = clock;
		this.enabled = enabled;
		this.storeUrl = storeUrl != null && storeUrl.startsWith(STORE) ? storeUrl : null;
	}

	@Transactional(readOnly = true)
	public Status status(String email) {
		return status(identity.requireUserId(email));
	}

	/** Creates the account's key; a key created before stops working. */
	@Transactional
	public Created create(String email) {
		UUID owner = identity.requireUserId(email);
		if (!enabled) {
			throw new ApiException(409, ErrorCodes.CONFLICT, "Not available", "The browser extension isn't switched on yet.");
		}
		String key = PREFIX + generator.generate();
		jdbc.update("INSERT INTO extension_keys(user_id, key_hash, created_at) VALUES (?,?,?) ON CONFLICT (user_id) DO UPDATE "
				+ "SET key_hash=excluded.key_hash, created_at=excluded.created_at, last_used_at=NULL",
				owner, hasher.hash(key), at(clock.instant()));
		return new Created(key, status(owner));
	}

	@Transactional
	public Status revoke(String email) {
		UUID owner = identity.requireUserId(email);
		revoke(owner);
		return status(owner);
	}

	@Transactional
	public void revoke(UUID owner) {
		jdbc.update("DELETE FROM extension_keys WHERE user_id=?", owner);
	}

	/** The address of the account a key belongs to; empty for an unknown, ended or long unused key. */
	@Transactional
	public Optional<String> account(String key) {
		if (!enabled || key == null || !KEY.matcher(key).matches()) return Optional.empty();
		Instant now = clock.instant();
		String hash = hasher.hash(key);
		Optional<String> email = jdbc.queryForList("SELECT u.email FROM extension_keys k JOIN users u ON u.id=k.user_id "
				+ "WHERE k.key_hash=? AND coalesce(k.last_used_at, k.created_at) > ?", String.class, hash,
				at(now.minus(UNUSED_LIMIT))).stream().findFirst();
		// Hourly is precise enough for "last used", and spares a write on every request.
		if (email.isPresent()) {
			jdbc.update("UPDATE extension_keys SET last_used_at=? WHERE key_hash=? AND (last_used_at IS NULL OR last_used_at < ?)",
					at(now), hash, at(now.minus(Duration.ofHours(1))));
		}
		return email;
	}

	private Status status(UUID owner) {
		return jdbc.query("SELECT created_at, last_used_at FROM extension_keys WHERE user_id=? "
				+ "AND coalesce(last_used_at, created_at) > ?", (rs, n) -> {
					OffsetDateTime used = rs.getObject(2, OffsetDateTime.class);
					return new Status(enabled, storeUrl, true, rs.getObject(1, OffsetDateTime.class).toInstant(),
							used == null ? null : used.toInstant());
				}, owner, at(clock.instant().minus(UNUSED_LIMIT)))
				.stream().findFirst().orElseGet(() -> new Status(enabled, storeUrl, false, null, null));
	}

	private static OffsetDateTime at(Instant instant) {
		return instant.atOffset(ZoneOffset.UTC);
	}
}
