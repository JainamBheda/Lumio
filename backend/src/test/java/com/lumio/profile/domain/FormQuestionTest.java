package com.lumio.profile.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class FormQuestionTest {

	@Test
	void theSameQuestionOnTwoFormsHasOneKey() {
		assertThat(FormQuestion.key("How did you hear about us? *"))
				.isEqualTo(FormQuestion.key("  how did you hear about us (required)"))
				.isEqualTo("how did you hear about us");
		assertThat(FormQuestion.key("Years of C++ experience")).isEqualTo("years of c++ experience");
		assertThat(FormQuestion.key(" ?! ")).isEmpty();
		assertThat(FormQuestion.key(null)).isEmpty();
	}

	@Test
	void aQuestionAboutAnotherEmployerIsAnotherQuestion() {
		assertThat(FormQuestion.key("Why do you want to work at Acme?"))
				.isNotEqualTo(FormQuestion.key("Why do you want to work at Beta?"));
	}

	@ParameterizedTest
	@ValueSource(strings = {"What is your gender?", "Race / Ethnicity", "Do you have a disability?", "Are you a protected veteran?",
			"Date of Birth", "Aadhaar number", "PAN number", "Passport No.", "I agree to the privacy policy", "Caste category",
			"Have you ever been convicted of a crime?", "What is your age?"})
	void personalAndConsentQuestionsAreNeverSaved(String question) {
		assertThat(FormQuestion.isPrivate(question)).isTrue();
	}

	@ParameterizedTest
	@ValueSource(strings = {"Why do you want to join our company?", "Which programming language do you use most?",
			"Describe a project you are proud of", "What is your notice period in terms of days?",
			"Are you able to manage several tasks?", "Tell us about a race condition... in Java"})
	void ordinaryQuestionsCanBeSaved(String question) {
		// "Race" on its own reads as a personal question, so that one is left to the form: better asked again than kept.
		assertThat(FormQuestion.isPrivate(question)).isEqualTo(question.contains("race condition"));
	}

	@Test
	void linksAreCompletedAndCheckedAgainstTheirSite() {
		assertThat(ProfileLink.clean(" linkedin.com/in/jo ", "linkedin.com")).isEqualTo("https://linkedin.com/in/jo");
		assertThat(ProfileLink.clean("https://in.linkedin.com/in/jo", "linkedin.com")).isEqualTo("https://in.linkedin.com/in/jo");
		assertThat(ProfileLink.clean("https://linkedin.com.evil.example/in/jo", "linkedin.com")).isNull();
		assertThat(ProfileLink.clean("javascript:alert(1)", null)).isNull();
		assertThat(ProfileLink.clean("javascript://jo.dev/%0aalert(1)", null)).isNull();
		assertThat(ProfileLink.clean("https://user:pass@jo.dev", null)).isNull();
		assertThat(ProfileLink.clean("not a link", null)).isNull();
		assertThat(ProfileLink.clean("jo.dev/" + "a".repeat(300), null)).isNull();
		assertThat(ProfileLink.clean("  ", null)).isNull();
	}
}
