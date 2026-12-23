package com.lumio.outreach.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import com.lumio.outreach.domain.DraftText;
import com.lumio.outreach.domain.OutreachFacts;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Turns the output of {@code scripts/referral-model/make_data.py} into training conversations with exactly the prompts
 * the app sends, keeping only emails that pass the checks a model's draft has to pass. Runs only with
 * {@code -Dlumio.training.raw} and {@code -Dlumio.training.out}. See {@code docs/referral-model.md}.
 */
class ReferralTrainingDataTest {

	private static final JsonMapper MAPPER = new JsonMapper();

	@Test
	@EnabledIfSystemProperty(named = "lumio.training.raw", matches = ".+")
	void writesOnlyEmailsThatPassAndNothingFromTheTestSet() throws IOException {
		List<ReferralEvalTest.Case> test = ReferralEvalTest.cases();
		Set<String> people = test.stream().map(c -> c.facts().candidateName()).filter(n -> n != null).collect(Collectors.toSet());
		Set<String> employers = test.stream().map(c -> c.facts().company()).collect(Collectors.toSet());
		Set<String> results = test.stream().flatMap(c -> c.facts().wins().stream()).map(OutreachFacts.Win::text)
				.collect(Collectors.toSet());
		Map<String, Integer> refused = new TreeMap<>();
		List<String> lines = new ArrayList<>();
		List<String> raw = Files.readAllLines(Path.of(System.getProperty("lumio.training.raw")));
		for (String line : raw) {
			JsonNode example = MAPPER.readTree(line);
			OutreachFacts facts = OutreachEvalTest.facts(example.path("facts"));
			assertThat(people).doesNotContain(String.valueOf(facts.candidateName()));
			assertThat(employers).doesNotContain(facts.company());
			assertThat(facts.wins()).noneMatch(win -> results.contains(win.text()));

			String reply = example.path("reply").asString();
			DraftText text = DraftText.parse(reply);
			String body = StyledDraftWriter.withGreeting(text.body(), "Hi,");
			List<String> problems = new ArrayList<>(ReferralEvalTest.problems(facts, text.subject(), body));
			// The rubric's length is looser than the prompt's; a model learns the length it is shown.
			int least = !facts.wins().isEmpty() ? 85 : facts.skills().size() > 2 && facts.degree() != null ? 60 : 45;
			if (DraftText.words(body) > 150 || DraftText.words(body) < least) problems.add("Length.");
			problems.addAll(ReferralEvalTest.missedByTheFactCheck(facts, body));
			problems.forEach(problem -> refused.merge(problem, 1, Integer::sum));
			if (!problems.isEmpty()) continue;
			var conversation = MAPPER.createObjectNode().put("id", example.path("id").asString());
			var messages = conversation.putArray("messages");
			messages.addObject().put("role", "system").put("content", ReferralRequestWriter.SYSTEM_PROMPT);
			messages.addObject().put("role", "user").put("content", ReferralRequestWriter.prompt(facts));
			messages.addObject().put("role", "assistant").put("content", reply);
			lines.add(MAPPER.writeValueAsString(conversation));
		}
		Files.write(Path.of(System.getProperty("lumio.training.out")), lines);
		System.out.printf("TRAINING kept %d of %d; refused: %s%n", lines.size(), raw.size(), refused);
		assertThat(lines.size()).isGreaterThan(raw.size() * 3 / 4);
	}
}
