package com.lumio.autofill.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import com.lumio.autofill.domain.FormAnswers.Answer;
import com.lumio.autofill.domain.FormAnswers.Key;
import com.lumio.autofill.domain.FormAnswers.Person;
import com.lumio.autofill.domain.FormAnswers.Saved;
import com.lumio.autofill.domain.FormAnswers.Source;

class FormAnswersTest {

	private static final Saved NOTHING = new Saved(null, null, null, null, null, null, null, null, null, null, null, null);

	private static Map<Key, Answer> answers(Person person, Saved saved) {
		return FormAnswers.of(person, saved).stream().collect(Collectors.toMap(Answer::key, Function.identity()));
	}

	private static Person named(String name) {
		return new Person(name, "a@example.com", null, null, null, null, null, null, null, null);
	}

	@Test
	void whatIsNotKnownIsLeftOut() {
		assertThat(answers(named(null), NOTHING)).containsOnlyKeys(Key.EMAIL);
		assertThat(answers(named("  "), new Saved(" ", null, null, null, null, null, null, null, "", null, null, null)))
				.containsOnlyKeys(Key.EMAIL);
	}

	@Test
	void aSingleNameGetsNoInventedLastName() {
		assertThat(answers(named("Asha"), NOTHING)).containsKeys(Key.FULL_NAME, Key.FIRST_NAME).doesNotContainKey(Key.LAST_NAME);
		var three = answers(named(" Asha  Devi Rao "), NOTHING);
		assertThat(three.get(Key.FULL_NAME).value()).isEqualTo("Asha Devi Rao");
		assertThat(three.get(Key.FIRST_NAME).value()).isEqualTo("Asha Devi");
		assertThat(three.get(Key.LAST_NAME).value()).isEqualTo("Rao");
	}

	@Test
	void aSavedAnswerWinsOverTheCvAndSaysSo() {
		var saved = answers(named(null), new Saved("1", "2", null, "in", null, null, null, null, null, null, null, false));
		assertThat(saved.get(Key.PHONE)).isEqualTo(new Answer(Key.PHONE, "1", Source.ANSWERS));
		assertThat(saved.get(Key.LINKEDIN)).isEqualTo(new Answer(Key.LINKEDIN, "in", Source.CV));
		assertThat(saved.get(Key.RELOCATE).value()).isEqualTo("No");
	}

	@Test
	void experienceIsNeverRoundedUp() {
		assertThat(FormAnswers.years(23)).isEqualTo("1.9");
		assertThat(FormAnswers.years(24)).isEqualTo("2");
		assertThat(FormAnswers.years(18)).isEqualTo("1.5");
		assertThat(FormAnswers.years(0)).isEqualTo("0");
		assertThat(FormAnswers.years(120)).isEqualTo("10");
		assertThat(FormAnswers.years(null)).isNull();
	}
}
