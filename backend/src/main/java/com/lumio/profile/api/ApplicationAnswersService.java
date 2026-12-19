package com.lumio.profile.api;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.lumio.auth.api.AccountIdentityService;
import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;
import com.lumio.profile.domain.FormQuestion;
import com.lumio.profile.domain.ProfileLink;
import com.lumio.profile.infrastructure.ApplicationAnswerStore;
import com.lumio.profile.infrastructure.CandidateProfileEntity;
import com.lumio.profile.infrastructure.CandidateProfileRepository;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.JsonNode;

/**
 * Answers the candidate keeps for application forms: phone, links, notice period, pay, where they may work, and any
 * other question they chose to save. Everything is typed or approved by the candidate. What their confirmed CV says is
 * offered next to it, marked as such, and is not copied here until they save it.
 */
@Service
public class ApplicationAnswersService {

	public static final int MAX_SAVED = 100;
	public static final int MAX_ANSWER = 3000;

	/** Null or blank clears an answer. */
	public record DetailsRequest(
			@Size(max = 24) @Pattern(regexp = "\\s*|\\s*\\+?[0-9][0-9 ()-]{6,21}[0-9]\\s*") String phone,
			@Size(max = ProfileLink.MAX_LENGTH) String linkedinUrl,
			@Size(max = ProfileLink.MAX_LENGTH) String githubUrl,
			@Size(max = ProfileLink.MAX_LENGTH) String portfolioUrl,
			@Size(max = 80) String noticePeriod,
			@Size(max = 80) String expectedPay,
			@Size(max = 80) String currentPay,
			@NotNull @Size(max = 10) List<@NotBlank @Size(max = 60) String> workCountries,
			Boolean willingToRelocate) { }

	public record SaveAnswerRequest(@NotBlank @Size(max = FormQuestion.MAX_LENGTH) String question,
			@NotBlank @Size(max = MAX_ANSWER) String answer) { }

	public record Details(String phone, String linkedinUrl, String githubUrl, String portfolioUrl, String noticePeriod,
			String expectedPay, String currentPay, List<String> workCountries, Boolean willingToRelocate) {

		static final Details NONE = new Details(null, null, null, null, null, null, null, List.of(), null);
	}

	/** What the confirmed CV says, to offer while the matching answer is empty. */
	public record FromCv(String phone, String linkedinUrl, String githubUrl, String portfolioUrl) { }

	public record SavedAnswer(UUID id, String question, String answer, Instant updatedAt) { }

	public record Answers(Details details, FromCv fromCv, List<SavedAnswer> saved, int maxSaved) { }

	private final AccountIdentityService identity;
	private final ApplicationAnswerStore store;
	private final CandidateProfileRepository profiles;

	public ApplicationAnswersService(AccountIdentityService identity, ApplicationAnswerStore store,
			CandidateProfileRepository profiles) {
		this.identity = identity;
		this.store = store;
		this.profiles = profiles;
	}

	@Transactional(readOnly = true)
	public Answers get(String email) {
		return answers(identity.requireUserId(email));
	}

	/** By account id, for the form helper, which signs in with its own key. */
	@Transactional(readOnly = true)
	public Answers answers(UUID owner) {
		Details details = store.details(owner).map(d -> new Details(d.phone(), d.linkedinUrl(), d.githubUrl(),
				d.portfolioUrl(), d.noticePeriod(), d.expectedPay(), d.currentPay(), d.workCountries(), d.willingToRelocate()))
				.orElse(Details.NONE);
		return new Answers(details, fromCv(owner), store.saved(owner).stream().map(ApplicationAnswersService::view).toList(),
				MAX_SAVED);
	}

	@Transactional
	public Answers saveDetails(String email, DetailsRequest request) {
		UUID owner = identity.requireUserId(email);
		Map<String, String> countries = new LinkedHashMap<>();
		request.workCountries().forEach(name -> countries.putIfAbsent(name.strip().toLowerCase(Locale.ROOT), name.strip()));
		store.save(owner, new ApplicationAnswerStore.Details(clean(request.phone()),
				link(request.linkedinUrl(), "linkedin.com", "Enter your LinkedIn address, such as linkedin.com/in/your-name."),
				link(request.githubUrl(), "github.com", "Enter your GitHub address, such as github.com/your-name."),
				link(request.portfolioUrl(), null, "Enter your portfolio's web address, such as your-name.dev."),
				clean(request.noticePeriod()), clean(request.expectedPay()), clean(request.currentPay()),
				List.copyOf(countries.values()), request.willingToRelocate()));
		return answers(owner);
	}

	@Transactional
	public SavedAnswer saveAnswer(String email, SaveAnswerRequest request) {
		return saveAnswer(identity.requireUserId(email), request);
	}

	/** Saves one answer, replacing the one kept for the same question. */
	@Transactional
	public SavedAnswer saveAnswer(UUID owner, SaveAnswerRequest request) {
		String question = request.question().strip().replaceAll("\\s+", " ");
		String key = FormQuestion.key(question);
		if (key.isEmpty()) throw invalid("Enter the question in words.");
		if (FormQuestion.isPrivate(question)) {
			throw invalid("Pentalamp doesn't save answers about personal characteristics, health, identity documents or "
					+ "consent. Answer those on the form itself.");
		}
		if (store.lockAndCountOthers(owner, key) >= MAX_SAVED) {
			throw new ApiException(409, ErrorCodes.CONFLICT, "Too many answers",
					"You can keep " + MAX_SAVED + " answers. Delete one you no longer need first.");
		}
		return view(store.put(owner, question, key, request.answer().strip()));
	}

	@Transactional
	public void deleteAnswer(String email, UUID id) {
		if (!store.delete(identity.requireUserId(email), id)) {
			throw new ApiException(404, ErrorCodes.NOT_FOUND, "Not found", "That answer was already deleted.");
		}
	}

	private FromCv fromCv(UUID owner) {
		JsonNode facts = profiles.findById(owner).map(CandidateProfileEntity::verifiedResumeFacts).orElse(null);
		if (facts == null) return new FromCv(null, null, null, null);
		JsonNode person = facts.path("data").path("identity");
		return new FromCv(text(person, "phone"), ProfileLink.clean(text(person, "linkedIn"), "linkedin.com"),
				ProfileLink.clean(text(person, "gitHub"), "github.com"), ProfileLink.clean(text(person, "portfolio"), null));
	}

	private static SavedAnswer view(ApplicationAnswerStore.Saved saved) {
		return new SavedAnswer(saved.id(), saved.question(), saved.answer(), saved.updatedAt());
	}

	private static String link(String value, String site, String problem) {
		if (clean(value) == null) return null;
		String link = ProfileLink.clean(value, site);
		if (link == null) throw invalid(problem);
		return link;
	}

	private static String clean(String value) {
		return value == null || value.isBlank() ? null : value.strip();
	}

	private static String text(JsonNode node, String field) {
		JsonNode value = node.path(field);
		return value.isTextual() ? clean(value.asString()) : null;
	}

	private static ApiException invalid(String detail) {
		return new ApiException(400, ErrorCodes.VALIDATION_FAILED, "Check your answer", detail);
	}
}
