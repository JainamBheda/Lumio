package com.lumio.contacts.api;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;
import com.lumio.common.privacy.EmailHash;
import com.lumio.company.api.PublicHiringContactService;
import com.lumio.contacts.domain.OptOutTokens;
import com.lumio.contacts.infrastructure.ContactStore;
import com.lumio.contacts.infrastructure.OptOutMailer;

/**
 * Lets anyone stop email to their address without an account: through the signed link every outreach email carries,
 * or by asking for a link by email. Opting out suppresses the address for every candidate and deletes the contacts
 * Lumio discovered for it; the person can also delete the record the Lumio team checked.
 */
@Service
public class OptOutService {

	/** Links emailed to one address per day, so the form can't be used to flood an inbox. */
	static final int LINKS_PER_DAY = 3;
	private static final Pattern ADDRESS = Pattern.compile("[^@\\s]{1,64}@[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?"
			+ "(?:\\.[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?)+");

	private final OptOutTokens tokens;
	private final SuppressionService suppression;
	private final PublicHiringContactService operatorContacts;
	private final ContactStore store;
	private final OptOutMailer mailer;
	private final TransactionTemplate transactions;
	private final String baseUrl;
	private final String apiUrl;

	public OptOutService(OptOutTokens tokens, SuppressionService suppression, PublicHiringContactService operatorContacts,
			ContactStore store, OptOutMailer mailer, PlatformTransactionManager transactionManager,
			@Value("${lumio.auth.base-url:http://localhost:3000}") String baseUrl,
			@Value("${lumio.public-api-url:http://localhost:8080}") String apiUrl) {
		this.tokens = tokens;
		this.suppression = suppression;
		this.operatorContacts = operatorContacts;
		this.store = store;
		this.mailer = mailer;
		this.transactions = new TransactionTemplate(transactionManager);
		this.baseUrl = trimSlash(baseUrl);
		this.apiUrl = trimSlash(apiUrl);
	}

	private static String trimSlash(String url) {
		return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
	}

	public record Status(boolean valid, boolean suppressed) { }

	public record Result(boolean suppressed, int deleted) { }

	/** The opt-out link for an address, for the footer of every outreach email. */
	public String link(String email) {
		return pageFor(tokens.issue(EmailHash.of(email)));
	}

	/**
	 * The one-click opt-out address for the {@code List-Unsubscribe} header (RFC 8058): mail providers POST to it
	 * without cookies; a person who opens it lands on the opt-out page.
	 */
	public String oneClickLink(String email) {
		return apiUrl + "/api/v1/opt-out/one-click?t=" + tokens.issue(EmailHash.of(email));
	}

	/** The opt-out page for a token, where a person who followed the one-click address by hand can confirm. */
	public String pageFor(String token) {
		return baseUrl + "/opt-out?t=" + (token == null ? "" : java.net.URLEncoder.encode(token, java.nio.charset.StandardCharsets.UTF_8));
	}

	/** A one-click opt-out from a mail provider: stops all email to the address; deletes nothing else. */
	public boolean oneClick(String token) {
		if (tokens.verify(token).isEmpty()) return false;
		confirm(token, false);
		return true;
	}

	public Status status(String token) {
		Optional<String> hash = tokens.verify(token);
		return new Status(hash.isPresent(), hash.map(store::suppressed).orElse(false));
	}

	/**
	 * Stops all email to the token's address. With {@code deleteData}, also deletes the record the Lumio team checked
	 * (name, role, profile link) and the address from candidates' drafts, sent ones included. Repeating it is harmless.
	 */
	public Result confirm(String token, boolean deleteData) {
		String hash = tokens.verify(token).orElseThrow(() -> new ApiException(400, ErrorCodes.TOKEN_INVALID,
				"Invalid link", "This link isn't valid. Ask for a new one below."));
		return transactions.execute(status -> {
			int deleted = suppression.suppressHash(hash, SuppressionService.Reason.OPTED_OUT, deleteData);
			if (deleteData) deleted += operatorContacts.deleteByEmailHash(hash);
			return new Result(true, deleted);
		});
	}

	/**
	 * Emails an opt-out link to an address. The reply never says whether Lumio holds the address or whether a link
	 * was sent, so the form can't be used to find out who is listed.
	 */
	public void request(String email) {
		String clean = email == null ? "" : email.strip().toLowerCase(Locale.ROOT);
		if (clean.length() > 254 || !ADDRESS.matcher(clean).matches()) {
			throw new ApiException(400, ErrorCodes.VALIDATION_FAILED, "Invalid address", "Enter a valid email address.");
		}
		String hash = EmailHash.of(clean);
		Boolean send = transactions.execute(status -> {
			store.lockOptOutRequests(hash);
			if (store.optOutRequestsSince(hash, Instant.now().minus(Duration.ofDays(1))) >= LINKS_PER_DAY) return false;
			store.recordOptOutRequest(hash);
			return true;
		});
		if (Boolean.TRUE.equals(send)) mailer.sendLink(clean, baseUrl + "/opt-out?t=" + tokens.issue(hash));
	}
}
