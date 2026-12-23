package com.lumio.jobs.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import com.lumio.jobs.analysis.JobDescriptionAnalysisService;
import com.lumio.jobs.domain.IndiaLocations;
import com.lumio.jobs.domain.JobNormalizationService;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Opt-in check of every verified registry board through the real adapters. It
 * stores nothing. Run with {@code -Dlumio.live=true -Dtest=LiveSourceCheckTest}.
 */
@EnabledIfSystemProperty(named = "lumio.live", matches = "true")
class LiveSourceCheckTest {

	@Test
	void everyVerifiedBoardCanBeReadAndMapped() throws Exception {
		var mapper = new JsonMapper();
		var client = new ProviderClient(mapper, 1000, 2000);
		var pages = new WebPageFetcher(client, false);
		// -Dlumio.live.platforms=KEKA,ORACLE checks only those; -Dlumio.live.every=20 checks every twentieth board.
		var only = List.of(System.getProperty("lumio.live.platforms", "").split(","));
		int every = Integer.getInteger("lumio.live.every", 1);
		int position = 0;
		var adapters = List.of(new GreenhouseAdapter(client, "https://boards-api.greenhouse.io"),
				new LeverAdapter(client, "https://api.lever.co", 100), new AshbyAdapter(client, "https://api.ashbyhq.com"),
				new JobicyAdapter(client, "https://jobicy.com", java.time.Clock.systemUTC()),
				new RemoteOkAdapter(client, "https://remoteok.com"), new KekaAdapter(client, pages, "https://%s.keka.com"),
				new ZohoRecruitAdapter(pages, mapper, java.time.Clock.systemUTC(), "https://%s"),
				new OracleRecruitingAdapter(client, pages, ""));
		var normalization = new JobNormalizationService();
		var analysis = new JobDescriptionAnalysisService();
		JsonNode registry = mapper.readTree(getClass().getResourceAsStream("/job-source-registry.json").readAllBytes());
		List<String> failures = new ArrayList<>();
		for (JsonNode source : registry.path("sources")) {
			if (!"VERIFIED".equals(source.path("status").asString(""))) continue;
			if (!only.contains("") && !only.contains(source.path("platform").asString(""))) continue;
			if (position++ % every != 0) continue;
			String board = source.path("boardId").asString("");
			var adapter = adapters.stream().filter(a -> a.type().name().equals(source.path("platform").asString("")))
					.findFirst().orElseThrow();
			try {
				var listings = adapter.fetch(board, true).listings();
				var india = listings.stream().filter(job -> IndiaLocations.openToIndia(job.location(), job.workMode())).toList();
				var results = india.stream().map(job -> analysis.analyze(job.title(), job.location(), job.employmentType(),
						normalization.readableDescription(job.description()))).toList();
				System.out.printf("LIVE %-10s %-12s total=%d india=%d exp=%d degree=%d batch=%d reqSkills=%d over5y=%d%n",
						adapter.type(), board, listings.size(), india.size(),
						results.stream().filter(r -> r.experience() != null).count(),
						results.stream().filter(r -> r.education() != null).count(),
						results.stream().filter(r -> r.graduation() != null).count(),
						results.stream().filter(r -> !r.requiredSkills().isEmpty()).count(),
						results.stream().filter(r -> r.experience() != null && r.experience().minimumYears() > 5).count());
				for (int i = 0; i < india.size(); i++) {
					var experience = results.get(i).experience();
					if (experience != null && i % 12 == 0) {
						System.out.println("SAMPLE " + experience.minimumYears() + "y | " + india.get(i).title() + " | " + experience.evidence());
					}
				}
			}
			catch (RuntimeException exception) {
				failures.add(board + ": " + exception.getMessage());
			}
		}
		assertThat(failures).isEmpty();
	}
}
