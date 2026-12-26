package com.lumio.outreach.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import com.lumio.ai.api.TextProvider;
import com.lumio.ai.infrastructure.GeminiTextProvider;
import com.lumio.ai.infrastructure.GroqTextProvider;
import com.lumio.outreach.domain.DraftText;
import com.lumio.outreach.domain.EmailStyle;
import com.lumio.outreach.domain.Grounding;
import com.lumio.outreach.domain.OutreachFacts;
import com.lumio.outreach.domain.StyledTemplates;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Ten made-up candidates and listings ({@code outreach-eval/cases.json}). Templates are always checked. With
 * {@code -Dlumio.eval=true} and a provider key in the environment ({@code LUMIO_GROQ_API_KEY},
 * {@code LUMIO_GEMINI_API_KEY}), each provider also writes every case and the pass rate, tokens (cached included) and
 * cost are printed, to pick the cheapest model that passes. Models: {@code -Dlumio.eval.groq-model},
 * {@code -Dlumio.eval.gemini-model}; prices per million tokens: {@code -Dlumio.eval.input-cost},
 * {@code -Dlumio.eval.output-cost}.
 */
class OutreachEvalTest {

	private static final JsonMapper MAPPER = new JsonMapper();

	record Case(String id, EmailStyle style, boolean sparse, OutreachFacts facts, List<String> mustMention) {
		@Override
		public String toString() {
			return id;
		}
	}

	static List<Case> cases() throws IOException {
		try (InputStream in = OutreachEvalTest.class.getResourceAsStream("/outreach-eval/cases.json")) {
			List<Case> cases = new ArrayList<>();
			for (JsonNode c : MAPPER.readTree(in)) {
				OutreachFacts facts = facts(c.path("facts"));
				cases.add(new Case(c.path("id").asString(), EmailStyle.valueOf(c.path("style").asString()),
						c.path("sparse").asBoolean(false), facts, strings(c.path("mustMention"))));
			}
			return cases;
		}
	}

	@Test
	void theSetCoversEveryStyle() throws IOException {
		assertThat(cases()).hasSize(10);
		assertThat(cases().stream().map(Case::style).distinct()).containsExactlyInAnyOrder(EmailStyle.values());
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("cases")
	void templatesPassEveryCase(Case c) {
		DraftText text = new StyledTemplates().write(c.style(), c.facts());
		List<String> problems = new Grounding().problems(c.style(), c.facts(), text.subject(), text.body());

		if (c.sparse()) assertThat(problems).allMatch(problem -> problem.contains("too short"));
		else {
			assertThat(problems).as(text.body()).isEmpty();
			assertThat(text.words()).as(text.body()).isBetween(c.style().minWords(), c.style().maxWords());
		}
		assertThat(text.body()).as(text.body()).contains(c.mustMention()).doesNotContain("[", "]");
	}

	@Test
	@EnabledIfSystemProperty(named = "lumio.eval", matches = "true")
	void liveModelsWriteEveryCase() throws IOException {
		BigDecimal inputCost = new BigDecimal(System.getProperty("lumio.eval.input-cost", "0"));
		BigDecimal outputCost = new BigDecimal(System.getProperty("lumio.eval.output-cost", "0"));
		List<TextProvider> providers = providers();
		Grounding grounding = new Grounding();
		for (TextProvider provider : providers) {
			int passed = 0;
			long input = 0;
			long output = 0;
			long cached = 0;
			for (Case c : cases()) {
				var completion = provider.stream(StyledDraftWriter.SYSTEM_PROMPT,
						StyledDraftWriter.prompt(c.style(), c.facts(), List.of()), 1200, piece -> { });
				DraftText parsed = DraftText.parse(completion.text());
				// As in the app: Lumio, not the model, writes the greeting.
				DraftText text = parsed == null ? null : new DraftText(parsed.subject(),
						StyledDraftWriter.withGreeting(parsed.body(), StyledTemplates.greeting(c.facts())));
				List<String> problems = text == null ? List.of("The draft was empty.")
						: grounding.problems(c.style(), c.facts(), text.subject(), text.body());
				if (problems.isEmpty()) passed++;
				input += completion.inputTokens();
				output += completion.outputTokens();
				cached += completion.cachedInputTokens();
				System.out.printf("EVAL %-7s %-34s words=%3d pass=%s %s%n", provider.id(), c.id(),
						text == null ? 0 : text.words(), problems.isEmpty(), problems);
			}
			BigDecimal cost = inputCost.multiply(BigDecimal.valueOf(input)).add(outputCost.multiply(BigDecimal.valueOf(output)))
					.divide(BigDecimal.valueOf(1_000_000), 6, RoundingMode.HALF_UP);
			System.out.printf("EVAL %s %s passed %d/10, tokens in=%d (cached %d) out=%d, cost $%s (%s per draft)%n",
					provider.id(), provider.model(), passed, input, cached, output, cost,
					cost.divide(BigDecimal.TEN, 6, RoundingMode.HALF_UP));
			assertThat(passed).isPositive();
		}
	}

	/** Reads the facts of one case; the referral cases ({@link ReferralEvalTest}) are written the same way. */
	static OutreachFacts facts(JsonNode f) {
		List<OutreachFacts.Win> wins = new ArrayList<>();
		f.path("wins").forEach(w -> wins.add(new OutreachFacts.Win(w.path("text").asString(), text(w.path("place")),
				w.path("workplace").asBoolean(false), List.of())));
		return new OutreachFacts(text(f.path("candidateName")), text(f.path("degree")), text(f.path("fieldOfStudy")),
				text(f.path("institution")), integer(f.path("graduationYear")), integer(f.path("experienceMonths")),
				strings(f.path("skills")), strings(f.path("matchedSkills")), wins, strings(f.path("employers")),
				strings(f.path("roles")), strings(f.path("projects")), f.path("jobTitle").asString(),
				f.path("company").asString(), text(f.path("observation")), text(f.path("recipientName")), 2026, places(f.path("places")),
				strings(f.path("duties")), f.path("wanted").asBoolean(false));
	}

	private static List<OutreachFacts.Place> places(JsonNode places) {
		List<OutreachFacts.Place> read = new ArrayList<>();
		places.forEach(p -> read.add(new OutreachFacts.Place(p.path("name").asString(), p.path("workplace").asBoolean(false),
				text(p.path("role")), strings(p.path("skills")), strings(p.path("lines")))));
		return read;
	}

	/**
	 * With {@code -Dlumio.eval.ollama-model}, only that model on this computer's Ollama, so no hosted provider is called.
	 * Otherwise the providers with a key in the environment; none unless someone set one up for a live run.
	 */
	static List<TextProvider> providers() {
		String local = System.getProperty("lumio.eval.ollama-model");
		// Ollama speaks the same protocol as Groq; it needs no key, only a header that isn't empty.
		if (local != null) return List.of(new GroqTextProvider(MAPPER, System.getProperty("lumio.eval.ollama-url",
				"http://127.0.0.1:11434") + "/v1/chat/completions", "ollama", local, true, true));
		return Stream.of(
				new GroqTextProvider(MAPPER, "https://api.groq.com/openai/v1/chat/completions", env("LUMIO_GROQ_API_KEY"),
						System.getProperty("lumio.eval.groq-model", "openai/gpt-oss-120b"), true, true),
				new GeminiTextProvider(MAPPER, "https://generativelanguage.googleapis.com/v1beta/models/",
						env("LUMIO_GEMINI_API_KEY"), System.getProperty("lumio.eval.gemini-model", "gemini-3.8-flash"), true,
						true)).map(TextProvider.class::cast).filter(TextProvider::ready).toList();
	}

	private static String text(JsonNode node) {
		return node.isMissingNode() || node.isNull() ? null : node.asString();
	}

	private static Integer integer(JsonNode node) {
		return node.isMissingNode() || node.isNull() ? null : node.asInt();
	}

	static List<String> strings(JsonNode node) {
		List<String> values = new ArrayList<>();
		node.forEach(value -> values.add(value.asString()));
		return values;
	}

	private static String env(String name) {
		String value = System.getenv(name);
		return value == null ? "" : value;
	}
}
