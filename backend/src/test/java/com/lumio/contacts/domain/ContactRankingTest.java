package com.lumio.contacts.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.lumio.contacts.domain.ContactRanking.Candidate;
import com.lumio.contacts.domain.ContactRanking.Flag;

class ContactRankingTest {

	@Test
	void confidenceDependsOnSourceKindAndWarningSigns() {
		assertThat(ContactRanking.confidence(ContactSource.JOB_POSTING, ContactType.RECRUITER, true, Set.of())).isEqualTo(0.90);
		assertThat(ContactRanking.confidence(ContactSource.JOB_POSTING, ContactType.RECRUITER, false, Set.of())).isEqualTo(0.85);
		assertThat(ContactRanking.confidence(ContactSource.COMPANY_SITE, ContactType.GENERIC_INBOX, false, Set.of()))
				.isEqualTo(0.80);
		assertThat(ContactRanking.confidence(ContactSource.COMPANY_SITE, ContactType.EMPLOYEE, false, Set.of())).isEqualTo(0.50);
		assertThat(ContactRanking.confidence(ContactSource.OPERATOR, ContactType.RECRUITER, true, Set.of())).isEqualTo(0.90);
		assertThat(ContactRanking.confidence(ContactSource.JOB_POSTING, ContactType.RECRUITER, true,
				EnumSet.of(Flag.DIFFERENT_DOMAIN, Flag.MAIL_UNCHECKED))).isEqualTo(0.70);
		assertThat(ContactRanking.confidence(ContactSource.COMPANY_SITE, ContactType.EMPLOYEE, false,
				EnumSet.allOf(Flag.class))).isEqualTo(0.20);
	}

	@Test
	void suggestsThisListingsAddressThenAHiringPersonThenAnInbox() {
		Candidate general = candidate("hello@a.example", ContactType.GENERAL_INBOX, ContactSource.COMPANY_SITE, false, false, 0.55);
		Candidate employee = candidate("dev@a.example", ContactType.EMPLOYEE, ContactSource.COMPANY_SITE, false, true, 0.50);
		Candidate inbox = candidate("jobs@a.example", ContactType.GENERIC_INBOX, ContactSource.COMPANY_SITE, false, false, 0.80);
		Candidate recruiter = candidate("ravi@a.example", ContactType.RECRUITER, ContactSource.COMPANY_SITE, false, true, 0.75);
		Candidate checked = candidate("lead@a.example", ContactType.RECRUITER, ContactSource.OPERATOR, false, true, 0.90);
		Candidate thisListing = candidate("careers@a.example", ContactType.GENERIC_INBOX, ContactSource.JOB_POSTING, true,
				false, 0.85);
		Candidate generalOnThisListing = candidate("info@a.example", ContactType.GENERAL_INBOX, ContactSource.JOB_POSTING,
				true, false, 0.60);

		List<Candidate> all = new ArrayList<>(List.of(general, employee, inbox, recruiter, checked, thisListing,
				generalOnThisListing));
		all.sort(ContactRanking.BEST_FIRST);

		assertThat(all).containsExactly(thisListing, checked, recruiter, inbox, generalOnThisListing, general, employee);
		assertThat(ContactRanking.enough(thisListing)).isTrue();
		assertThat(ContactRanking.enough(recruiter)).isTrue();
		assertThat(ContactRanking.enough(inbox)).isFalse();
		assertThat(ContactRanking.enough(null)).isFalse();
		assertThat(ContactRanking.genericOnly(thisListing)).isTrue();
		assertThat(ContactRanking.genericOnly(recruiter)).isFalse();
	}

	private static Candidate candidate(String email, ContactType type, ContactSource source, boolean thisJob,
			boolean named, double confidence) {
		return new Candidate(email, type, source, thisJob, named, confidence);
	}
}
