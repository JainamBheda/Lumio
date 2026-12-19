package com.lumio.alerts.api;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.lumio.alerts.domain.AlertEmail;
import com.lumio.alerts.domain.AlertSchedule;
import com.lumio.alerts.domain.AlertSchedule.Frequency;
import com.lumio.alerts.infrastructure.JobAlertMailer;
import com.lumio.alerts.infrastructure.JobAlertStore;
import com.lumio.alerts.infrastructure.JobAlertStore.Alert;
import com.lumio.applications.api.ApplicationService;
import com.lumio.auth.api.AccountIdentityService;
import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;
import com.lumio.common.security.VerifiedEmailLookup;
import com.lumio.common.tasks.TaskQueue;
import com.lumio.jobs.api.MatchListService;
import com.lumio.jobs.api.MatchListService.NewMatch;
import com.lumio.jobs.api.MatchRefreshService;
import com.lumio.profile.api.MatchProfileService;

/**
 * New matches by email. Off until the candidate chooses daily or weekly, sent only to an address they have proven is
 * theirs, and only when there is something new: Strong and Good matches Lumio first saw since the last email that they
 * haven't saved, hidden, tracked or been sent before. Every email can be stopped with one click and no sign-in.
 */
@Service
public class JobAlertService {

	public static final String TASK = "JOB_ALERT";
	static final int SHOWN = 10;
	private static final int SEARCHED = 200;
	private static final int PER_POLL = 500;
	private static final int MAX_FAILURES = 5;
	private static final Duration RETRY = Duration.ofHours(1);
	private static final Duration KEPT = Duration.ofDays(30);
	private static final Pattern TOKEN = Pattern.compile("ja1\\.[A-Za-z0-9_-]{43}");
	private static final Logger log = LoggerFactory.getLogger(JobAlertService.class);

	private final JobAlertStore store;
	private final JobAlertMailer mailer;
	private final AccountIdentityService identity;
	private final VerifiedEmailLookup verified;
	private final MatchRefreshService refresh;
	private final MatchListService matches;
	private final MatchProfileService profiles;
	private final ApplicationService applications;
	private final TaskQueue tasks;
	private final TransactionTemplate transaction;
	private final Clock clock;
	private final boolean enabled;
	private final String appUrl;
	private final String apiUrl;
	private final SecureRandom random = new SecureRandom();

	public JobAlertService(JobAlertStore store, JobAlertMailer mailer, AccountIdentityService identity,
			VerifiedEmailLookup verified, MatchRefreshService refresh, MatchListService matches,
			MatchProfileService profiles, ApplicationService applications, TaskQueue tasks,
			PlatformTransactionManager transactions, Clock authClock,
			@Value("${lumio.alerts.enabled:false}") boolean enabled,
			@Value("${lumio.auth.base-url:http://localhost:3000}") String appUrl,
			@Value("${lumio.public-api-url:http://localhost:8080}") String apiUrl) {
		this.store = store;
		this.mailer = mailer;
		this.identity = identity;
		this.verified = verified;
		this.refresh = refresh;
		this.matches = matches;
		this.profiles = profiles;
		this.applications = applications;
		this.tasks = tasks;
		this.transaction = new TransactionTemplate(transactions);
		this.clock = authClock;
		this.enabled = enabled;
		this.appUrl = appUrl.replaceAll("/+$", "");
		this.apiUrl = apiUrl.replaceAll("/+$", "");
	}

	/**
	 * {@code available} is false until alerts are switched on for this server. {@code addressProven}: the candidate can
	 * turn them on. {@code hasSkills}: without skills there are no matches to send.
	 */
	public record Settings(boolean available, Frequency frequency, boolean addressProven, boolean hasSkills,
			Instant nextAt, Instant lastSentAt) { }

	public Settings settings(String email) {
		UUID user = identity.requireUserId(email);
		Alert alert = store.find(user).orElse(null);
		var facts = profiles.candidateFacts(user);
		return new Settings(enabled, alert == null ? Frequency.OFF : alert.frequency(), verified.isVerified(email),
				!facts.listedSkills().isEmpty() || !facts.appliedSkills().isEmpty(),
				alert == null ? null : alert.nextAt(), alert == null ? null : alert.sentAt());
	}

	public Settings choose(String email, Frequency frequency) {
		if (frequency == null) {
			throw new ApiException(400, ErrorCodes.VALIDATION_FAILED, "Invalid request", "Choose daily, weekly or off.");
		}
		UUID user = identity.requireUserId(email);
		if (frequency != Frequency.OFF && !enabled) {
			throw new ApiException(409, ErrorCodes.CONFLICT, "Job alerts are off", "Job alerts aren't available yet.");
		}
		if (frequency != Frequency.OFF && !verified.isVerified(email)) {
			throw new ApiException(409, ErrorCodes.CONFLICT, "Confirm your email address",
					"Alerts go only to an address you have confirmed. Link Google in Settings, or reset your password by email.");
		}
		if (store.find(user).map(Alert::frequency).orElse(Frequency.OFF) != frequency) {
			store.save(user, frequency, newToken(), AlertSchedule.next(frequency, clock.instant()));
		}
		return settings(email);
	}

	/** Turns alerts off for whoever holds the link from an email. False for a link that was never sent. */
	public boolean stop(String token) {
		return genuineShape(token) && store.stop(token);
	}

	/** Where a person who opens the one-click address in a browser confirms; opening a link changes nothing by itself. */
	public String stopPage(String token) {
		return appUrl + "/job-alerts/stop" + (genuineShape(token) ? "?t=" + token : "");
	}

	private static boolean genuineShape(String token) {
		return token != null && TOKEN.matcher(token).matches();
	}

	public int queueDue() {
		if (!enabled) return 0;
		int queued = 0;
		for (UUID user : store.due(clock.instant(), PER_POLL)) {
			if (tasks.enqueue(TASK, user.toString(), Map.of("user", user.toString()))) queued++;
		}
		return queued;
	}

	public void deleteOldItems() {
		store.deleteItemsBefore(clock.instant().minus(KEPT));
	}

	private record Prepared(String recipient, AlertEmail email, String stopToken, List<UUID> jobs, Alert before,
			Instant nextAt) { }

	/**
	 * Sends one candidate's alert if it is due. What goes out is recorded before the email is sent, so a crash can lose
	 * one email but never repeat one; a refused email is put back and tried again an hour later.
	 */
	public void send(UUID user) {
		if (!enabled) return;
		Instant started = clock.instant();
		if (store.find(user).filter(alert -> alert.nextAt() != null && !alert.nextAt().isAfter(started)).isEmpty()) return;
		refresh.ensureFresh(user, true);
		Prepared prepared = transaction.execute(status -> prepare(user));
		if (prepared == null) return;
		try {
			mailer.send(prepared.recipient(), prepared.email(),
					apiUrl + "/api/v1/job-alerts/one-click?t=" + prepared.stopToken());
		}
		catch (MailException exception) {
			// Only the exception type is logged: messages can contain addresses or links.
			log.warn("Job alert delivery failed ({})", exception.getClass().getSimpleName());
			transaction.executeWithoutResult(status -> putBack(user, prepared));
		}
	}

	/** Chooses what to send and moves the due time on; null when there is nothing to send. */
	private Prepared prepare(UUID user) {
		Instant now = clock.instant();
		Alert alert = store.lockDue(user, now).orElse(null);
		if (alert == null) return null;
		Instant next = AlertSchedule.next(alert.frequency(), now);
		String recipient = identity.email(user).filter(verified::isVerified).orElse(null);
		if (recipient == null) {
			store.schedule(user, next, alert.searchedAt(), alert.sentAt(), 0);
			return null;
		}
		Set<UUID> seen = new HashSet<>(store.sent(user));
		seen.addAll(applications.trackedJobs(user));
		List<NewMatch> fresh = matches.newMatches(user, AlertSchedule.newSince(alert.searchedAt(), now), SEARCHED)
				.stream().filter(match -> !seen.contains(match.id())).toList();
		if (fresh.isEmpty()) {
			store.schedule(user, next, now, alert.sentAt(), 0);
			return null;
		}
		List<NewMatch> shown = fresh.stream().limit(SHOWN).toList();
		List<UUID> jobs = shown.stream().map(NewMatch::id).toList();
		store.record(user, jobs, now);
		store.schedule(user, next, now, now, 0);
		AlertEmail email = AlertEmail.of(appUrl, alert.stopToken(), alert.frequency(),
				shown.stream().map(JobAlertService::listing).toList(), fresh.size() - shown.size());
		return new Prepared(recipient, email, alert.stopToken(), jobs, alert, next);
	}

	/** After {@link #MAX_FAILURES} refusals in a row the listings wait for the next regular email. */
	private void putBack(UUID user, Prepared prepared) {
		store.forget(user, prepared.jobs());
		Instant scheduled = store.lock(user).map(Alert::nextAt).orElse(null);
		// The candidate changed their choice, or stopped alerts, while the email was being sent: that stands.
		if (!prepared.nextAt().equals(scheduled)) return;
		Alert before = prepared.before();
		int failures = before.failures() + 1;
		boolean again = failures < MAX_FAILURES;
		store.schedule(user, again ? clock.instant().plus(RETRY) : prepared.nextAt(), before.searchedAt(),
				before.sentAt(), again ? failures : 0);
	}

	private static AlertEmail.Listing listing(NewMatch match) {
		return new AlertEmail.Listing(match.id(), match.title(), match.company(), match.location(), match.workMode(),
				match.employmentType(), match.postedAt(), match.strong(), match.matchedSkills(), match.missingSkills(),
				match.credit(), match.sourceUrl());
	}

	private String newToken() {
		byte[] bytes = new byte[32];
		random.nextBytes(bytes);
		return "ja1." + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}
}
