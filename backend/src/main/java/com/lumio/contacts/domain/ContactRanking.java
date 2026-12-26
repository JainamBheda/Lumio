package com.lumio.contacts.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.Set;

/**
 * How much to trust an address and which one to suggest. Confidence is a fixed figure per source and kind, lowered
 * for warning signs; it is an estimate, never a promise of delivery. The suggested address is the best of: one this
 * job's posting gives, then a checked or named hiring person, then a hiring inbox, then anyone else a posting names,
 * then a general inbox, then a person the employer's site lists without saying they hire.
 */
public final class ContactRanking {

	/** Warning signs shown with an address. */
	public enum Flag {
		/** The address is on a different domain from the employer's. */
		DIFFERENT_DOMAIN,
		/** A personal mail provider such as Gmail. */
		PERSONAL_MAILBOX,
		/** Whether the domain accepts mail couldn't be checked. */
		MAIL_UNCHECKED
	}

	/** What ranking needs to know about one stored address. */
	public record Candidate(String email, ContactType type, ContactSource source, boolean fromThisJob, boolean named,
			double confidence) { }

	private ContactRanking() {
	}

	public static double confidence(ContactSource source, ContactType type, boolean named, Set<Flag> flags) {
		double base = switch (source) {
			case JOB_POSTING -> switch (type) {
				case RECRUITER, HIRING_MANAGER -> named ? 0.90 : 0.85;
				case GENERIC_INBOX -> 0.85;
				case EMPLOYEE -> 0.70;
				case GENERAL_INBOX -> 0.60;
			};
			case COMPANY_SITE -> switch (type) {
				case GENERIC_INBOX -> 0.80;
				case RECRUITER, HIRING_MANAGER -> named ? 0.75 : 0.70;
				case GENERAL_INBOX -> 0.55;
				case EMPLOYEE -> 0.50;
			};
			case OPERATOR -> 0.90;
		};
		if (flags.contains(Flag.DIFFERENT_DOMAIN)) base -= 0.15;
		if (flags.contains(Flag.PERSONAL_MAILBOX)) base -= 0.10;
		if (flags.contains(Flag.MAIL_UNCHECKED)) base -= 0.05;
		return round(Math.max(0.05, Math.min(0.99, base)));
	}

	/** Lower is better. */
	public static int tier(Candidate candidate) {
		if (candidate.fromThisJob() && candidate.type() != ContactType.GENERAL_INBOX) return 0;
		if (candidate.source() == ContactSource.OPERATOR) return 1;
		return switch (candidate.type()) {
			case RECRUITER, HIRING_MANAGER -> 1;
			case GENERIC_INBOX -> 2;
			// Someone the site merely lists, such as an executive, comes after the inbox the employer offers everyone.
			case EMPLOYEE -> candidate.source() == ContactSource.COMPANY_SITE ? 5 : 3;
			case GENERAL_INBOX -> 4;
		};
	}

	/** Best first: tier, then confidence, then a name, then the address for a stable order. */
	public static final Comparator<Candidate> BEST_FIRST = Comparator.comparingInt(ContactRanking::tier)
			.thenComparing(Comparator.comparingDouble(Candidate::confidence).reversed())
			.thenComparing(candidate -> !candidate.named())
			.thenComparing(Candidate::email);

	/** Whether the best address is good enough that the employer's site needn't be read. */
	public static boolean enough(Candidate best) {
		return best != null && tier(best) <= 1;
	}

	/** A hiring or general inbox is suggested as such, even one the posting gives; a person is a found contact. */
	public static boolean genericOnly(Candidate best) {
		return best != null && best.type().inbox();
	}

	private static double round(double value) {
		return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).doubleValue();
	}
}
