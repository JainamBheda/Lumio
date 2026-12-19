package com.lumio.autofill.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/**
 * The answers Lumio can offer an application form, each with where it came from. Only what the candidate typed or
 * confirmed is used, and an answer that isn't known is left out.
 */
public final class FormAnswers {

	/** ANSWERS: saved application answers. CV: confirmed CV. PROFILE: onboarding profile. ACCOUNT: sign-in address. */
	public enum Source { ANSWERS, CV, PROFILE, ACCOUNT }

	/** The questions the extension knows by these names (extension/src/match.js). */
	public enum Key {
		FULL_NAME, FIRST_NAME, LAST_NAME, EMAIL, PHONE, LOCATION, LINKEDIN, GITHUB, PORTFOLIO, NOTICE_PERIOD, EXPECTED_PAY,
		CURRENT_PAY, RELOCATE, CURRENT_COMPANY, CURRENT_TITLE, INSTITUTION, DEGREE, FIELD_OF_STUDY, GRADUATION_YEAR,
		EXPERIENCE_YEARS
	}

	public record Answer(Key key, String value, Source source) { }

	/** What the candidate saved for forms; {@code cv*} is what their confirmed CV says for the same thing. */
	public record Saved(String phone, String cvPhone, String linkedin, String cvLinkedin, String github, String cvGithub,
			String portfolio, String cvPortfolio, String noticePeriod, String expectedPay, String currentPay, Boolean relocate) { }

	/** {@code employer} and {@code role} are the CV entry that says it is still going on, if there is one. */
	public record Person(String fullName, String email, String location, String institution, String degree,
			String fieldOfStudy, Integer graduationYear, Integer experienceMonths, String employer, String role) { }

	private FormAnswers() {
	}

	public static List<Answer> of(Person person, Saved saved) {
		List<Answer> answers = new ArrayList<>();
		String name = clean(person.fullName());
		add(answers, Key.FULL_NAME, name, Source.PROFILE);
		if (name != null) {
			int space = name.lastIndexOf(' ');
			add(answers, Key.FIRST_NAME, space < 0 ? name : name.substring(0, space), Source.PROFILE);
			// Many people in India use one name: a form that insists on a last name is the candidate's to answer.
			if (space > 0) add(answers, Key.LAST_NAME, name.substring(space + 1), Source.PROFILE);
		}
		add(answers, Key.EMAIL, person.email(), Source.ACCOUNT);
		either(answers, Key.PHONE, saved.phone(), saved.cvPhone());
		either(answers, Key.LINKEDIN, saved.linkedin(), saved.cvLinkedin());
		either(answers, Key.GITHUB, saved.github(), saved.cvGithub());
		either(answers, Key.PORTFOLIO, saved.portfolio(), saved.cvPortfolio());
		add(answers, Key.NOTICE_PERIOD, saved.noticePeriod(), Source.ANSWERS);
		add(answers, Key.EXPECTED_PAY, saved.expectedPay(), Source.ANSWERS);
		add(answers, Key.CURRENT_PAY, saved.currentPay(), Source.ANSWERS);
		add(answers, Key.RELOCATE, saved.relocate() == null ? null : saved.relocate() ? "Yes" : "No", Source.ANSWERS);
		add(answers, Key.LOCATION, person.location(), Source.PROFILE);
		add(answers, Key.INSTITUTION, person.institution(), Source.PROFILE);
		add(answers, Key.DEGREE, person.degree(), Source.PROFILE);
		add(answers, Key.FIELD_OF_STUDY, person.fieldOfStudy(), Source.PROFILE);
		add(answers, Key.GRADUATION_YEAR, person.graduationYear() == null ? null : person.graduationYear().toString(), Source.PROFILE);
		add(answers, Key.CURRENT_COMPANY, person.employer(), Source.CV);
		add(answers, Key.CURRENT_TITLE, person.role(), Source.CV);
		add(answers, Key.EXPERIENCE_YEARS, years(person.experienceMonths()), Source.CV);
		return List.copyOf(answers);
	}

	/** "1.5" for 18 months: one decimal, rounded down so it never claims more than there is. */
	static String years(Integer months) {
		if (months == null || months < 0) return null;
		return new BigDecimal(months).divide(BigDecimal.valueOf(12), 1, RoundingMode.DOWN).stripTrailingZeros().toPlainString();
	}

	private static void either(List<Answer> answers, Key key, String saved, String fromCv) {
		if (clean(saved) != null) add(answers, key, saved, Source.ANSWERS);
		else add(answers, key, fromCv, Source.CV);
	}

	private static void add(List<Answer> answers, Key key, String value, Source source) {
		String text = clean(value);
		if (text != null) answers.add(new Answer(key, text, source));
	}

	private static String clean(String value) {
		return value == null || value.isBlank() ? null : value.strip().replaceAll("\\s+", " ");
	}
}
