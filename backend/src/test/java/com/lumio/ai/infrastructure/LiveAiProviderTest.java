package com.lumio.ai.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import com.lumio.ai.api.TextProvider;
import com.lumio.outreach.domain.DraftFacts;
import com.lumio.outreach.domain.DraftGuard;
import com.lumio.outreach.domain.DraftType;

import tools.jackson.databind.json.JsonMapper;

/**
 * Opt-in call to the real providers with invented data only. Needs
 * {@code -Dlumio.live.ai=true} and the API keys in the environment.
 */
@EnabledIfSystemProperty(named = "lumio.live.ai", matches = "true")
class LiveAiProviderTest {

	private static final DraftFacts FACTS = new DraftFacts("Sample Candidate", "B.Tech", 2026, List.of("Java", "SQL"),
			List.of("Library Tracker"), "Java Developer", "Example Company");

	@Test
	void bothProvidersReturnStructuredDraftsThatTheGuardCanCheck() {
		var mapper = new JsonMapper();
		List<TextProvider> providers = List.of(
				new GroqTextProvider(mapper, "https://api.groq.com/openai/v1/chat/completions",
						env("LUMIO_GROQ_API_KEY"), "openai/gpt-oss-120b", true, true),
				new GeminiTextProvider(mapper, "https://generativelanguage.googleapis.com/v1beta/models/",
						env("LUMIO_GEMINI_API_KEY"),
						System.getProperty("lumio.live.gemini-model", "gemini-3.8-flash"), true, true));
		for (TextProvider provider : providers) {
			if (!provider.ready()) continue;
			for (DraftType type : DraftType.values()) {
				var completion = provider.complete("""
						You draft short, honest job application messages. Use only the facts given. Mention only the listed skills.
						Use placeholders in square brackets for anything unknown. Reply with JSON only: {"subject": string or null, "body": string}.""",
						"Write a " + type.description() + " of at most " + type.maxCharacters() + " characters.\nCANDIDATE\nName: "
								+ FACTS.candidateName() + "\nDegree: B.Tech\nGraduation year: 2026\nSkills: Java, SQL\nProjects: Library Tracker\n"
								+ "JOB\nTitle: Java Developer\nCompany: Example Company",
						4000);
				var body = mapper.readTree(completion.text()).path("body").asString("");
				var problems = new DraftGuard().problems(type, FACTS, body);
				System.out.printf("LIVEAI %-7s %-17s in=%d out=%d chars=%d accepted=%s %s%n", provider.id(), type,
						completion.inputTokens(), completion.outputTokens(), body.length(), problems.isEmpty(), problems);
				assertThat(body).isNotBlank();
			}
		}
	}

	private static String env(String name) {
		String value = System.getenv(name);
		return value == null ? "" : value;
	}
}
