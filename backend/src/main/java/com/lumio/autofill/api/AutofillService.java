package com.lumio.autofill.api;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.stereotype.Service;

import com.lumio.applications.api.ApplicationService;
import com.lumio.auth.api.AccountIdentityService;
import com.lumio.autofill.domain.FormAnswers;
import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;
import com.lumio.jobs.api.JobLinkService;
import com.lumio.profile.api.ApplicationAnswersService;
import com.lumio.profile.api.CandidateProfileService;
import com.lumio.profile.api.MatchProfileService;
import com.lumio.resume.api.CvFileService;
import com.lumio.resume.api.TailoredCvService;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.JsonNode;

/**
 * What the browser extension may do for the candidate: read their own answers for the form they have open, fetch their
 * CV, keep an answer they ticked, and record an application they say they sent. The form's questions stay in the
 * browser; only the page's address comes here, to find the listing.
 */
@Service
public class AutofillService {

	private static final Pattern ONGOING = Pattern.compile("(?i)present|current|now|ongoing|till date|to date");

	public record Me(String account) { }

	public record FormRequest(@NotBlank @Size(max = 2000) String pageUrl) { }

	public record SavedAnswer(String question, String answer) { }

	public record Cv(String filename, long size) { }

	/** The listing behind the page, when Lumio has it. {@code stage} is null until it is in the candidate's tracker. */
	public record Job(UUID id, String title, String company, String stage) { }

	/** {@code tailoredCv} says whether a CV ordered for {@code job} can be made from confirmed details. */
	public record Form(String account, List<FormAnswers.Answer> answers, List<String> workCountries, List<SavedAnswer> saved,
			Cv cv, Job job, boolean tailoredCv) { }

	/** {@code base64} is the file itself; in JSON, its name and type travel with it. */
	public record CvContent(String filename, String mimeType, byte[] base64) { }

	public record AppliedRequest(@NotBlank @Size(max = 2000) String pageUrl, @NotBlank @Size(max = 200) String title,
			@NotBlank @Size(max = 180) String company) { }

	private final AccountIdentityService identity;
	private final CandidateProfileService profiles;
	private final MatchProfileService matchProfiles;
	private final ApplicationAnswersService answers;
	private final CvFileService cvs;
	private final JobLinkService links;
	private final ApplicationService applications;
	private final TailoredCvService tailored;

	public AutofillService(AccountIdentityService identity, CandidateProfileService profiles, MatchProfileService matchProfiles,
			ApplicationAnswersService answers, CvFileService cvs, JobLinkService links, ApplicationService applications,
			TailoredCvService tailored) {
		this.identity = identity;
		this.profiles = profiles;
		this.matchProfiles = matchProfiles;
		this.answers = answers;
		this.cvs = cvs;
		this.links = links;
		this.applications = applications;
		this.tailored = tailored;
	}

	public Form form(String email, FormRequest request) {
		UUID owner = identity.requireUserId(email);
		var profile = profiles.get(email);
		var kept = answers.answers(owner);
		var details = kept.details();
		var fromCv = kept.fromCv();
		JsonNode current = currentRole(profiles.getVerifiedResumeFacts(email));
		var person = new FormAnswers.Person(profile.fullName(), email, profile.location(), profile.institution(), profile.degree(),
				profile.fieldOfStudy(), profile.graduationYear(), matchProfiles.outreachProfile(owner).experienceMonths(),
				text(current, "company"), text(current, "designation"));
		var saved = new FormAnswers.Saved(details.phone(), fromCv.phone(), details.linkedinUrl(), fromCv.linkedinUrl(),
				details.githubUrl(), fromCv.githubUrl(), details.portfolioUrl(), fromCv.portfolioUrl(), details.noticePeriod(),
				details.expectedPay(), details.currentPay(), details.willingToRelocate());
		Job job = links.find(owner, request.pageUrl()).map(found -> job(owner, found)).orElse(null);
		return new Form(email, FormAnswers.of(person, saved), details.workCountries(),
				kept.saved().stream().map(entry -> new SavedAnswer(entry.question(), entry.answer())).toList(),
				cvs.current(owner).map(cv -> new Cv(cv.filename(), cv.size())).orElse(null),
				job, job != null && tailored.available(email));
	}

	/** The CV ordered for one listing, as a PDF. */
	public CvContent cv(String email, UUID jobId) {
		CvFileService.CvFile file = tailored.file(email, jobId, TailoredCvService.Format.PDF);
		return new CvContent(file.filename(), file.mimeType(), file.content());
	}

	public CvContent cv(String email) {
		UUID owner = identity.requireUserId(email);
		Optional<CvFileService.Cv> current = cvs.current(owner);
		try {
			Optional<CvFileService.CvFile> file = current.isEmpty() ? Optional.empty()
					: cvs.read(owner, current.get().objectKey());
			return file.map(cv -> new CvContent(cv.filename(), cv.mimeType(), cv.content()))
					.orElseThrow(() -> new ApiException(404, ErrorCodes.RESUME_NOT_FOUND, "No CV",
							"There is no CV in Pentalamp. Upload one, then try again."));
		}
		catch (IOException unreadable) {
			throw new ApiException(503, ErrorCodes.RESUME_STORAGE_UNAVAILABLE, "CV unavailable",
					"Your CV can't be read right now. Attach it on the form yourself, or try again later.");
		}
	}

	public SavedAnswer keep(String email, ApplicationAnswersService.SaveAnswerRequest request) {
		var saved = answers.saveAnswer(email, request);
		return new SavedAnswer(saved.question(), saved.answer());
	}

	/** The candidate says they sent this application. A listing Lumio doesn't have is added privately for them. */
	public Job applied(String email, AppliedRequest request) {
		UUID owner = identity.requireUserId(email);
		JobLinkService.Linked job = links.findOrAdd(email, request.pageUrl(), request.title(), request.company());
		applications.recordFormSubmitted(owner, job.jobId());
		return job(owner, job);
	}

	private Job job(UUID owner, JobLinkService.Linked job) {
		return new Job(job.jobId(), job.title(), job.company(), applications.stage(owner, job.jobId()).orElse(null));
	}

	/** The first confirmed CV entry that says it is still going on; an entry without an end date isn't proof. */
	private static JsonNode currentRole(JsonNode facts) {
		for (JsonNode entry : facts.path("data").path("experience")) {
			String end = text(entry, "endDate");
			if (end != null && ONGOING.matcher(end).matches()) return entry;
		}
		return null;
	}

	private static String text(JsonNode node, String field) {
		JsonNode value = node == null ? null : node.path(field);
		return value != null && value.isTextual() && !value.asString().isBlank() ? value.asString().strip() : null;
	}
}
