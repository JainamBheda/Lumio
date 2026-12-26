package com.lumio.common.skills;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Locale;
import java.util.Random;

import org.junit.jupiter.api.Test;

class SkillMentionsTest {

	private static final List<String> NAMES = List.of("rtl", "zig", "c#x", "event storming", "é", "a.b", "x-ray", "ab",
			"Go", "Excel", "C");

	@Test
	void findsWholeWordsOnly() {
		assertThat(SkillCatalog.mentions("we use zig, and more", "zig")).isTrue();
		assertThat(SkillCatalog.mentions("zigzag, then zig.", "zig")).isTrue();
		assertThat(SkillCatalog.mentions("zigzag", "zig")).isFalse();
		assertThat(SkillCatalog.mentions("see zig.io and pre-zig", "zig")).isFalse();
		assertThat(SkillCatalog.mentions("zig++", "zig")).isFalse();
		assertThat(SkillCatalog.mentions("anything", " ")).isFalse();
	}

	@Test
	void answersAsThePatternDoes() {
		String[] pieces = {"rtl", "zig", "c#x", "event storming", "é", "a.b", "x-ray", "ab", " ", ".", "-", "+", "#", "&", ",",
				"\n", "a", "9", "²", "Ⅳ", "न", "(", "/", "RTL", "Zig", "Go", "go", "Excel", "C", ", ", "using "};
		Random random = new Random(7);
		for (int i = 0; i < 40_000; i++) {
			StringBuilder text = new StringBuilder();
			for (int n = random.nextInt(9); n >= 0; n--) text.append(pieces[random.nextInt(pieces.length)]);
			for (String name : NAMES) {
				assertThat(SkillCatalog.names(text.toString(), text.toString().toLowerCase(Locale.ROOT), name)).as("%s in [%s]", name, text)
						.isEqualTo(SkillCatalog.locate(text.toString(), name).isPresent());
			}
		}
	}
}
