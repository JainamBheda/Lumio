package com.lumio.jobs.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;

import com.lumio.jobs.analysis.JobDescriptionAnalysisService;
import com.lumio.jobs.domain.IndiaLocations;
import com.lumio.jobs.domain.JobListing;
import com.lumio.jobs.domain.JobNormalizationService;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Mapping of real provider responses (trimmed fixtures) and HTTP failure behaviour. */
class JobSourceAdapterTest {

	private final JsonMapper mapper = new JsonMapper();
	private final JobNormalizationService normalization = new JobNormalizationService();
	private final ProviderClient client = new ProviderClient(mapper, 0, 0);
	private HttpServer server;
	private final List<String> requests = new ArrayList<>();

	@AfterEach
	void stop() {
		if (server != null) server.stop(0);
	}

	@Test
	void statedExperienceIsReadTheWayTheEmployerMeantIt() {
		var analysis = new com.lumio.jobs.analysis.JobDescriptionAnalysisService();
		java.util.function.Function<String, Integer> years = stated -> {
			var found = analysis.analyze("Developer", "Pune", "FULL_TIME", JobSourceAdapter.experienceLine(stated) + "Java.").experience();
			return found == null ? null : found.minimumYears();
		};
		assertThat(years.apply("Fresher to 1 year")).isZero();
		assertThat(years.apply("Fresher")).isZero();
		assertThat(years.apply("0")).isZero();
		assertThat(years.apply("0 - 1")).isZero();
		assertThat(years.apply("3 – 5 years")).isEqualTo(3);
		assertThat(years.apply("4+ Yrs")).isEqualTo(4);
		assertThat(JobSourceAdapter.experienceLine("As per norms")).isEmpty();
		assertThat(JobSourceAdapter.experienceLine(null)).isEmpty();
	}

	@Test
	void greenhouseFixtureMapsEveryPosting() {
		var listings = new GreenhouseAdapter(client, "unused").map(fixture("greenhouse-rubrik"));

		assertComplete(listings);
		assertThat(listings).allSatisfy(job -> {
			assertThat(job.publishedAt()).isNotNull();
			assertThat(IndiaLocations.matches(job.location())).isTrue();
			String text = normalization.readableDescription(job.description());
			assertThat(text).contains("\n").doesNotContain("<p", "&lt;", "&quot;");
		});
	}

	@Test
	void leverFixtureKeepsRequirementListsAndWorkplaceType() {
		JsonNode raw = fixture("lever-meesho");
		var listings = new LeverAdapter(client, "unused", 100).map(raw);

		assertComplete(listings);
		for (int i = 0; i < listings.size(); i++) {
			String heading = raw.get(i).path("lists").path(0).path("text").asString("");
			assertThat(heading).isNotBlank();
			assertThat(normalization.readableDescription(listings.get(i).description()))
					.contains(normalization.readableDescription(heading)).contains("• ");
		}
		assertThat(new LeverAdapter(client, "unused", 100).map(fixture("lever-drivetrain")))
				.anySatisfy(job -> assertThat(job.employmentType()).isEqualTo("INTERNSHIP"));
		assertThat(listings).allSatisfy(job -> {
			assertThat(job.workMode()).isIn("ONSITE", "HYBRID", "REMOTE");
			assertThat(job.applyUrl()).endsWith("/apply");
			assertThat(job.sourceUrl()).doesNotEndWith("/apply");
		});
	}

	@Test
	void ashbyFixtureMapsAndDoesNotInventCompensation() {
		var listings = new AshbyAdapter(client, "unused").map(fixture("ashby-sarvam"));

		assertComplete(listings);
		assertThat(listings).allSatisfy(job -> assertThat(job.employmentType()).isEqualTo("FULL_TIME"));
		assertThat(listings).allSatisfy(job -> assertThat(job.compensation()).isNull());
	}

	@Test
	void fixturesYieldReadableRequirements() {
		var analysis = new JobDescriptionAnalysisService();
		var skills = new LeverAdapter(client, "unused", 100).map(fixture("lever-meesho")).stream()
				.flatMap(job -> {
					var result = analysis.analyze(job.title(), job.location(), job.employmentType(),
							normalization.readableDescription(job.description()));
					return java.util.stream.Stream.of(result.requiredSkills(), result.preferredSkills(), result.mentionedSkills())
							.flatMap(List::stream);
				}).map(JobDescriptionAnalysisService.Fact::value).toList();

		assertThat(skills).isNotEmpty();
	}

	@Test
	void missingFieldsStayUnknown() {
		var greenhouse = new GreenhouseAdapter(client, "unused").map(read("{\"jobs\":[{\"id\":1,\"title\":\"Analyst\"}]}"));
		var lever = new LeverAdapter(client, "unused", 100).map(read("[{\"id\":\"a\",\"text\":\"Analyst\",\"categories\":{\"commitment\":\"Mid-Senior Level\"}}]"));
		var ashby = new AshbyAdapter(client, "unused").map(read("{\"jobs\":[{\"id\":\"a\",\"title\":\"Analyst\",\"isRemote\":true,\"workplaceType\":null},{\"id\":\"b\",\"title\":\"Hidden\",\"isListed\":false}]}"));

		for (var listings : List.of(greenhouse, lever, ashby)) {
			assertThat(listings).singleElement().satisfies(job -> {
				assertThat(job.location()).isEmpty();
				assertThat(job.workMode()).isEqualTo("UNKNOWN");
				assertThat(job.employmentType()).isEqualTo("UNKNOWN");
				assertThat(job.publishedAt()).isNull();
				assertThat(job.applyUrl()).isEmpty();
			});
		}
	}

	@Test
	void locationsAreCombinedAndCompensationShownOnlyWhenPublished() {
		var listings = new AshbyAdapter(client, "unused").map(read("""
				{"jobs":[
				 {"id":"a","title":"Engineer","location":"Pune","secondaryLocations":[{"location":"Remote - India"},{"location":"Pune"}],
				  "workplaceType":"OnSite","employmentType":"Intern","shouldDisplayCompensationOnJobPostings":true,
				  "compensation":{"compensationTierSummary":"₹6L – ₹8L"}},
				 {"id":"b","title":"Engineer","shouldDisplayCompensationOnJobPostings":false,
				  "compensation":{"compensationTierSummary":"hidden"}}]}"""));

		assertThat(listings.get(0).location()).isEqualTo("Pune; Remote - India");
		assertThat(listings.get(0).employmentType()).isEqualTo("INTERNSHIP");
		assertThat(listings.get(0).compensation()).isEqualTo("₹6L – ₹8L");
		assertThat(listings.get(1).compensation()).isNull();
		assertThat(IndiaLocations.matches("Bengaluru, Karnataka")).isTrue();
		assertThat(IndiaLocations.matches("Bhopal")).isTrue();
		assertThat(IndiaLocations.matches("Remote, Kerala")).isTrue();
		assertThat(IndiaLocations.matches("Indianapolis, US")).isFalse();
	}

	@Test
	void leverReadsEveryPage() {
		String base = serve(path -> path.contains("skip=0")
				? "200 [{\"id\":\"1\",\"text\":\"A\"},{\"id\":\"2\",\"text\":\"B\"}]"
				: "200 [{\"id\":\"3\",\"text\":\"C\"}]");

		var fetched = new LeverAdapter(client, base, 2).fetch("acme");

		assertThat(fetched.listings()).extracting(JobListing::externalId).containsExactly("1", "2", "3");
		assertThat(requests).hasSize(2);
		assertThat(requests.get(1)).contains("skip=2", "limit=2");
	}

	@Test
	void rateLimitsAreRetriedAndCounted() {
		String base = serve(path -> requests.size() == 1 ? "429 {}" : "200 {\"jobs\":[]}");

		var fetched = new GreenhouseAdapter(client, base).fetch("acme");

		assertThat(fetched.rateLimitResponses()).isEqualTo(1);
		assertThat(requests).hasSize(2);
	}

	@Test
	void serverErrorsAreRetriedThenReportedAndClientErrorsAreNot() {
		String base = serve(path -> path.contains("down") ? "503 {}" : "404 {}");
		var adapter = new GreenhouseAdapter(client, base);

		assertThatThrownBy(() -> adapter.fetch("down")).isInstanceOf(ProviderException.class).hasMessage("HTTP_503");
		assertThat(requests).hasSize(3);
		requests.clear();
		assertThatThrownBy(() -> adapter.fetch("missing")).hasMessage("HTTP_404");
		assertThat(requests).hasSize(1);
	}

	@Test
	void malformedResponsesFailInsteadOfLookingEmpty() {
		String base = serve(path -> path.contains("html") ? "200 <html>maintenance</html>" : "200 {\"ok\":false}");
		var adapter = new GreenhouseAdapter(client, base);

		assertThatThrownBy(() -> adapter.fetch("html")).hasMessageStartingWith("Invalid provider response");
		assertThatThrownBy(() -> adapter.fetch("shape")).hasMessage("Invalid provider response");
		assertThatThrownBy(() -> new LeverAdapter(client, base, 100).fetch("shape")).hasMessage("Invalid provider response");
	}

	private static void assertComplete(List<JobListing> listings) {
		assertThat(listings).isNotEmpty().allSatisfy(job -> {
			assertThat(job.externalId()).isNotBlank();
			assertThat(job.title()).isNotBlank();
			assertThat(job.location()).isNotBlank();
			assertThat(job.description()).isNotBlank();
			assertThat(job.applyUrl()).startsWith("https://");
		});
	}

	/** Each reply is "STATUS body". */
	private String serve(Function<String, String> reply) {
		try {
			server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
			server.createContext("/", exchange -> {
				String path = exchange.getRequestURI().toString();
				requests.add(path);
				String[] parts = reply.apply(path).split(" ", 2);
				byte[] body = parts[1].getBytes(StandardCharsets.UTF_8);
				exchange.sendResponseHeaders(Integer.parseInt(parts[0]), body.length);
				try (var out = exchange.getResponseBody()) {
					out.write(body);
				}
			});
			server.start();
			return "http://127.0.0.1:" + server.getAddress().getPort();
		}
		catch (IOException exception) {
			throw new IllegalStateException(exception);
		}
	}

	private JsonNode fixture(String name) {
		try (InputStream stream = getClass().getResourceAsStream("/fixtures/" + name + ".json")) {
			return mapper.readTree(stream.readAllBytes());
		}
		catch (IOException exception) {
			throw new IllegalStateException(exception);
		}
	}

	private JsonNode read(String json) {
		return mapper.readTree(json);
	}
}
