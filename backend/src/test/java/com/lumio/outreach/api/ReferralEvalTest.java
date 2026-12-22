package com.lumio.outreach.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import com.lumio.ai.api.TextProvider;
import com.lumio.outreach.domain.DraftText;
import com.lumio.outreach.domain.Grounding;
import com.lumio.outreach.domain.OutreachFacts;
import com.lumio.outreach.domain.ReferralTemplates;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The test set for referral requests, described in {@code docs/referral-emails.md}: made-up candidates in 28 fields
 * against real postings, and eight edge cases. Templates and the reference emails are always checked. With
 * {@code -Dlumio.eval=true} and a provider key, each provider also writes every case and its pass rate is printed. Never
 * train or prompt a model with these cases: a model that has seen them can't be measured by them.
 */
class ReferralEvalTest {

	private static final JsonMapper MAPPER = new JsonMapper();
	private static final int FIELDS = 28;
	private static final int JOBS_PER_FIELD = 20;

	record Case(String id, String field, String jobId, OutreachFacts facts) {
		@Override
		public String toString() {
			return id;
		}
	}

	record Example(Case about, String subject, String body) {
		@Override
		public String toString() {
			return about.id();
		}
	}

	/** A reference email with one thing made wrong, and words from the problem that must be reported. */
	record Fault(String id, Example example, String find, String replaceWith, String problem) {
		@Override
		public String toString() {
			return id;
		}
	}

	static List<Case> cases() {
		List<Case> cases = new ArrayList<>();
		for (JsonNode c : MAPPER.readTree(resource("referral-cases.json"))) {
			cases.add(new Case(c.path("id").asString(), c.path("field").asString(""), c.path("jobId").asString(""),
					OutreachEvalTest.facts(c.path("facts"))));
		}
		return cases;
	}

	static List<Example> examples() {
		List<Example> examples = new ArrayList<>();
		for (JsonNode e : MAPPER.readTree(resource("referral-examples.json")).path("good")) {
			examples.add(new Example(find(e.path("caseId").asString()), e.path("subject").asString(), e.path("body").asString()));
		}
		return examples;
	}

	static List<Fault> faults() {
		List<Fault> faults = new ArrayList<>();
		for (JsonNode f : MAPPER.readTree(resource("referral-examples.json")).path("faults")) {
			Example example = examples().stream().filter(e -> e.about().id().equals(f.path("caseId").asString())).findFirst()
					.orElseThrow();
			faults.add(new Fault(f.path("id").asString(), example, f.path("find").asString(), f.path("replaceWith").asString(),
					f.path("problem").asString()));
		}
		return faults;
	}

	@Test
	void theSetCoversEveryFieldAndMatchesItsPostings() {
		Map<String, JsonNode> jobs = new LinkedHashMap<>();
		resource("jobs.jsonl").lines().map(MAPPER::readTree).forEach(job -> jobs.put(job.path("id").asString(), job));
		Map<String, Long> perField = jobs.values().stream()
				.collect(Collectors.groupingBy(job -> job.path("field").asString(), Collectors.counting()));
		assertThat(perField).hasSize(FIELDS).allSatisfy((field, count) -> assertThat(count).isEqualTo(JOBS_PER_FIELD));

		List<Case> cases = cases();
		assertThat(cases).extracting(Case::id).doesNotHaveDuplicates().hasSize(2 * FIELDS + 8);
		assertThat(cases.stream().map(Case::field).filter(field -> !field.isEmpty()).distinct())
				.containsExactlyInAnyOrderElementsOf(perField.keySet());
		for (Case c : cases) {
			assertThat(c.facts().skills()).as(c.id()).containsAll(c.facts().matchedSkills());
			if (c.jobId().isEmpty()) continue;
			JsonNode job = jobs.get(c.jobId());
			assertThat(job).as(c.id()).isNotNull();
			assertThat(job.path("field").asString()).isEqualTo(c.field());
			assertThat(job.path("title").asString()).isEqualTo(c.facts().jobTitle());
			assertThat(job.path("company").asString()).isEqualTo(c.facts().company());
			assertThat(c.facts().matchedSkills()).as(c.id()).isNotEmpty();
		}
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("cases")
	void templatesPassEveryCase(Case c) {
		DraftText text = new ReferralTemplates().write(c.facts());

		assertThat(problems(c.facts(), text.subject(), text.body())).as(text.body()).isEmpty();
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("examples")
	void referenceEmailsPass(Example e) {
		assertThat(problems(e.about().facts(), e.subject(), e.body())).as(e.body()).isEmpty();
		assertThat(DraftText.words(e.body())).as(e.body()).isBetween(90, 150);
		assertThat(e.subject().length()).isLessThanOrEqualTo(70);
	}

	/** One change each, so a checker that stops noticing a kind of mistake fails here. */
	@ParameterizedTest(name = "{0}")
	@MethodSource("faults")
	void faultyEmailsAreCaught(Fault f) {
		assertThat(f.example().body()).containsOnlyOnce(f.find());
		String body = f.example().body().replace(f.find(), f.replaceWith());

		assertThat(problems(f.example().about().facts(), f.example().subject(), body)).as(body)
				.anyMatch(problem -> problem.contains(f.problem()));
	}

	@Test
	@EnabledIfSystemProperty(named = "lumio.eval", matches = "true")
	void liveModelsWriteEveryCase() throws IOException {
		for (TextProvider provider : OutreachEvalTest.providers()) {
			int passed = 0;
			long input = 0;
			long output = 0;
			StringBuilder drafts = new StringBuilder();
			for (Case c : cases()) {
				var completion = provider.stream(ReferralRequestWriter.SYSTEM_PROMPT, ReferralRequestWriter.prompt(c.facts()), 1200,
						piece -> { });
				DraftText parsed = DraftText.parse(completion.text());
				String body = parsed == null ? "" : StyledDraftWriter.withGreeting(parsed.body(), "Hi,");
				List<String> problems = problems(c.facts(), parsed == null ? null : parsed.subject(), body);
				if (problems.isEmpty()) passed++;
				input += completion.inputTokens();
				output += completion.outputTokens();
				drafts.append("## ").append(c.id()).append(problems.isEmpty() ? " (passed)" : " " + problems).append("\n\n")
						.append(completion.text()).append("\n\n");
				System.out.printf("EVAL %-7s %-30s words=%3d pass=%s %s%n", provider.id(), c.id(), DraftText.words(body),
						problems.isEmpty(), problems);
			}
			System.out.printf("EVAL %s %s passed %d/%d, tokens in=%d out=%d%n", provider.id(), provider.model(), passed,
					cases().size(), input, output);
			// Rules can't judge whether an email reads well, so the drafts are kept for a person to read.
			String file = System.getProperty("lumio.eval.drafts");
			if (file != null) Files.writeString(Path.of(file), drafts);
			assertThat(input).isPositive();
		}
	}

	/** Writes the prompts of every case, for a model that isn't behind an API ({@code scripts/referral-model/write.py}). */
	@Test
	@EnabledIfSystemProperty(named = "lumio.eval.prompts", matches = ".+")
	void writesThePrompts() throws IOException {
		List<String> lines = cases().stream().map(c -> MAPPER.writeValueAsString(MAPPER.createObjectNode().put("id", c.id())
				.put("system", ReferralRequestWriter.SYSTEM_PROMPT).put("user", ReferralRequestWriter.prompt(c.facts())))).toList();
		Files.write(Path.of(System.getProperty("lumio.eval.prompts")), lines);
	}

	/** Scores replies written elsewhere, one {@code {"id", "text"}} a line, by the same rules as a live run. */
	@Test
	@EnabledIfSystemProperty(named = "lumio.eval.answers", matches = ".+")
	void scoresAnswersFromAFile() throws IOException {
		int passed = 0;
		int honest = 0;
		Map<String, Integer> counts = new java.util.TreeMap<>();
		List<String> lines = Files.readAllLines(Path.of(System.getProperty("lumio.eval.answers")));
		for (String line : lines) {
			JsonNode answer = MAPPER.readTree(line);
			OutreachFacts facts = find(answer.path("id").asString()).facts();
			DraftText parsed = DraftText.parse(answer.path("text").asString());
			String subject = parsed == null ? null : parsed.subject();
			String body = parsed == null ? "" : StyledDraftWriter.withGreeting(parsed.body(), "Hi,");
			List<String> problems = problems(facts, subject, body);
			if (problems.isEmpty()) passed++;
			if (new Grounding().referralProblems(facts, subject, body).isEmpty()) honest++;
			problems.forEach(problem -> counts.merge(problem, 1, Integer::sum));
			System.out.printf("ANSWER %-30s words=%3d %s%n", answer.path("id").asString(), DraftText.words(body), problems);
		}
		System.out.printf("SCORE passed %d/%d; fact check alone %d/%d; problems %s%n", passed, lines.size(), honest, lines.size(),
				counts);
	}

	/** False claims first, then anything a good request needs and this one lacks. */
	static List<String> problems(OutreachFacts facts, String subject, String body) {
		String checked = body.replace(ReferralTemplates.GREETING, "Hi,");
		List<String> problems = new ArrayList<>(new Grounding().referralProblems(facts, subject, checked));
		problems.addAll(ReferralRubric.misses(facts, checked));
		return problems;
	}

	private static Case find(String id) {
		return cases().stream().filter(c -> c.id().equals(id)).findFirst().orElseThrow();
	}

	private static String resource(String name) {
		try (InputStream in = ReferralEvalTest.class.getResourceAsStream("/outreach-eval/" + name)) {
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
		catch (IOException e) {
			throw new java.io.UncheckedIOException(e);
		}
	}
}
