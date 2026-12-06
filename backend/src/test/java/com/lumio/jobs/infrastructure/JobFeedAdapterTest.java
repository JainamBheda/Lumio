package com.lumio.jobs.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;

import com.lumio.jobs.domain.IndiaLocations;
import com.lumio.jobs.domain.JobListing;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Jobicy and Remote OK mapping, using made-up listings in each feed's real field names. */
class JobFeedAdapterTest {

	private static final Clock NOW = Clock.fixed(Instant.parse("2026-12-05T12:00:00Z"), ZoneOffset.UTC);

	private final JsonMapper mapper = new JsonMapper();
	private final ProviderClient client = new ProviderClient(mapper, 0, 0);
	private final List<String> requests = new ArrayList<>();
	private HttpServer server;

	@AfterEach
	void stop() {
		if (server != null) server.stop(0);
	}

	@Test
	void jobicyMapsEmployerRegionPayAndSkipsExpiredListings() {
		var listings = new JobicyAdapter(client, "unused", NOW).map(read("""
				{"jobs":[
				 {"id":101,"url":"https://jobicy.com/jobs/101-java-developer","jobTitle":"Java Developer",
				  "companyName":"Acme Cloud","jobGeo":"APAC,  EMEA","jobType":["Full-Time"],
				  "jobDescription":"<p>Spring Boot services.</p>","pubDate":"2026-12-04T08:00:00+00:00",
				  "expiryDate":"2027-01-04T23:59:59+00:00","salaryMin":1200000,"salaryMax":1800000,
				  "salaryCurrency":"INR","salaryPeriod":"yearly"},
				 {"id":102,"url":"https://jobicy.com/jobs/102-intern","jobTitle":"Software Intern",
				  "companyName":"Beta","jobGeo":"Anywhere","jobType":["Internship"],"jobDescription":"<p>Learn.</p>",
				  "pubDate":"2026-12-03T08:00:00+00:00"},
				 {"id":103,"url":"https://jobicy.com/jobs/103-old","jobTitle":"Old Role","companyName":"Gamma",
				  "jobGeo":"Anywhere","expiryDate":"2026-12-01T00:00:00+00:00"}]}"""));

		assertThat(listings).extracting(JobListing::externalId).containsExactly("101", "102");
		JobListing java = listings.get(0);
		assertThat(java.company()).isEqualTo("Acme Cloud");
		assertThat(java.location()).isEqualTo("APAC,  EMEA");
		assertThat(java.workMode()).isEqualTo("REMOTE");
		assertThat(java.employmentType()).isEqualTo("FULL_TIME");
		assertThat(java.compensation()).isEqualTo("INR 1,200,000–1,800,000 a year");
		assertThat(java.applyUrl()).isEqualTo(java.sourceUrl()).startsWith("https://jobicy.com/jobs/");
		assertThat(java.publishedAt()).isEqualTo(Instant.parse("2026-12-04T08:00:00Z"));
		assertThat(listings.get(1).employmentType()).isEqualTo("INTERNSHIP");
		assertThat(listings.get(1).compensation()).isNull();
	}

	@Test
	void jobicyFollowsCursorsAndFiltersByRegion() {
		String base = serve(path -> path.contains("cursor=next")
				? "200 {\"success\":true,\"hasMore\":false,\"nextCursor\":null,\"jobs\":[{\"id\":2,\"jobTitle\":\"B\",\"companyName\":\"Y\"}]}"
				: "200 {\"success\":true,\"hasMore\":true,\"nextCursor\":\"next\",\"jobs\":[{\"id\":1,\"jobTitle\":\"A\",\"companyName\":\"X\"}]}");

		var fetched = new JobicyAdapter(client, base, NOW).fetch("india");

		assertThat(fetched.listings()).extracting(JobListing::externalId).containsExactly("1", "2");
		assertThat(requests).hasSize(2);
		assertThat(requests.get(0)).contains("geo=india", "count=100").doesNotContain("cursor");
		assertThat(requests.get(1)).contains("cursor=next");
	}

	@Test
	void jobicyFeedThatNeverEndsFailsInsteadOfClosingListings() {
		String base = serve(path -> "200 {\"success\":true,\"hasMore\":true,\"nextCursor\":\"again\",\"jobs\":[]}");

		assertThatThrownBy(() -> new JobicyAdapter(client, base, NOW).fetch("all"))
				.isInstanceOf(ProviderException.class).hasMessageStartingWith("Invalid provider response");
		assertThat(requests).hasSize(JobicyAdapter.MAX_PAGES).allSatisfy(path -> assertThat(path).doesNotContain("geo="));
	}

	@Test
	void jobicyErrorReplyIsNotReadAsAnEmptyFeed() {
		String base = serve(path -> "200 {\"success\":false,\"jobs\":[]}");

		assertThatThrownBy(() -> new JobicyAdapter(client, base, NOW).fetch("india"))
				.hasMessage("Invalid provider response");
	}

	@Test
	void remoteOkSkipsTheLegalNoticeAndKeepsAttributionLinks() {
		var listings = new RemoteOkAdapter(client, "unused").map(read("""
				[{"last_updated":1796398808,"legal":"Link back to Remote OK."},
				 {"id":"9001","position":"Junior Backend Engineer","company":"Delta","location":"Worldwide",
				  "tags":["java","full time"],"description":"<p>APIs.</p>","date":"2026-12-04T15:40:08+00:00",
				  "url":"https://remoteOK.com/remote-jobs/9001","apply_url":"https://remoteOK.com/remote-jobs/9001",
				  "salary_min":90000,"salary_max":120000}]"""));

		assertThat(listings).singleElement().satisfies(job -> {
			assertThat(job.externalId()).isEqualTo("9001");
			assertThat(job.title()).isEqualTo("Junior Backend Engineer");
			assertThat(job.company()).isEqualTo("Delta");
			assertThat(job.workMode()).isEqualTo("REMOTE");
			assertThat(job.employmentType()).isEqualTo("FULL_TIME");
			assertThat(job.sourceUrl()).isEqualTo("https://remoteOK.com/remote-jobs/9001");
			// No currency or period is documented, so the numbers are not shown as pay.
			assertThat(job.compensation()).isNull();
		});
	}

	@Test
	void remoteOkHasOneBoardAndRejectsAnObjectReply() {
		String base = serve(path -> "200 {\"error\":\"blocked\"}");
		var adapter = new RemoteOkAdapter(client, base);

		assertThatThrownBy(() -> adapter.fetch("java")).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> adapter.fetch("all")).hasMessage("Invalid provider response");
	}

	@Test
	void remoteRolesCountAsOpenToIndiaOnlyWhenTheirRegionIncludesIt() {
		assertThat(IndiaLocations.openToIndia("Worldwide", "REMOTE")).isTrue();
		assertThat(IndiaLocations.openToIndia("APAC,  EMEA", "REMOTE")).isTrue();
		assertThat(IndiaLocations.openToIndia("Asia", "REMOTE")).isTrue();
		assertThat(IndiaLocations.openToIndia("Pune", "ONSITE")).isTrue();
		assertThat(IndiaLocations.openToIndia("US Only", "REMOTE")).isFalse();
		assertThat(IndiaLocations.openToIndia("Anywhere in Europe", "UNKNOWN")).isFalse();
		assertThat(IndiaLocations.openToIndia("", "REMOTE")).isFalse();
	}

	private JsonNode read(String json) {
		return mapper.readTree(json);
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
}
