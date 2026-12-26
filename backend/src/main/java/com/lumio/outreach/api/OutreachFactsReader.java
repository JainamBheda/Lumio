package com.lumio.outreach.api;

import java.time.Clock;
import java.time.Year;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Component;

import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;
import com.lumio.common.skills.SkillCatalog;
import com.lumio.jobs.api.JobPostingFacts;
import com.lumio.outreach.domain.ListingReader;
import com.lumio.outreach.domain.OutreachFacts;
import com.lumio.profile.api.MatchProfileService;

/** Gathers what a styled email may say: the candidate's confirmed facts and a few facts from the listing. */
@Component
public class OutreachFactsReader {

	private final MatchProfileService profiles;
	private final JobPostingFacts postings;
	private final Clock clock;

	public OutreachFactsReader(MatchProfileService profiles, JobPostingFacts postings, Clock clock) {
		this.profiles = profiles;
		this.postings = postings;
		this.clock = clock;
	}

	/** Whether the candidate has confirmed enough to write from. */
	public boolean ready(UUID owner) {
		var profile = profiles.outreachProfile(owner);
		return profile.resumeConfirmed() && !profile.skills().isEmpty();
	}

	/** @throws ApiException 404 when the listing is gone */
	public OutreachFacts read(UUID owner, UUID jobId, String recipientName) {
		var posting = postings.posting(jobId)
				.orElseThrow(() -> new ApiException(404, ErrorCodes.NOT_FOUND, "Not found", "The listing is unavailable."));
		var profile = profiles.outreachProfile(owner);
		List<String> matched = matched(profile.skills(), postings.skillsAsked(jobId));
		List<OutreachFacts.Win> wins = profile.wins().stream()
				.map(win -> new OutreachFacts.Win(win.text(), win.place(), "EXPERIENCE".equals(win.kind()), win.metrics()))
				.toList();
		String company = posting.company() == null ? "" : posting.company().strip();
		return new OutreachFacts(profile.fullName(), profile.degree(), profile.fieldOfStudy(), profile.institution(),
				profile.graduationYear(), profile.experienceMonths(), profile.skills(), matched, wins, profile.employers(),
				profile.roles(), profile.projects(), posting.title(), company,
				ListingReader.observation(company, posting.description()), recipientName, Year.now(clock).getValue(),
				profile.places().stream().map(place -> new OutreachFacts.Place(place.name(), place.workplace(), place.role(),
						place.skills(), place.lines())).toList(),
				ListingReader.duties(postings.duties(jobId), profile.skills(), 4), wanted(profile.targetRoles(), posting.title()));
	}

	/** Whether the title contains one of the roles the candidate said they are looking for. */
	static boolean wanted(List<String> targetRoles, String title) {
		String words = plain(title);
		return targetRoles.stream().map(OutreachFactsReader::plain).anyMatch(role -> role.length() > 2 && words.contains(role));
	}

	private static String plain(String text) {
		return " " + (text == null ? "" : text.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}+#]+", " ").strip()) + " ";
	}

	/** The candidate's skills the listing asks for, in the listing's order, spelled as the candidate spells them. */
	static List<String> matched(List<String> skills, List<String> asked) {
		Map<String, String> mine = new LinkedHashMap<>();
		skills.forEach(skill -> mine.putIfAbsent(key(skill), skill));
		return asked.stream().map(OutreachFactsReader::key).distinct().filter(mine::containsKey).map(mine::get).toList();
	}

	private static String key(String skill) {
		return SkillCatalog.canonical(skill.strip()).toLowerCase(Locale.ROOT);
	}
}
