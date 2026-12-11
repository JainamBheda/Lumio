package com.lumio.jobs.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;

import com.lumio.jobs.domain.JobListing;

import tools.jackson.databind.json.JsonMapper;

/**
 * SmartRecruiters, Workable, Recruitee, Personio, Workday, Adzuna and Jooble against a local stub server, with made-up
 * listings in each provider's field names. robots.txt answers 404 (allow all) unless a test says otherwise.
 */
class AtsAdapterTest {

	private final JsonMapper mapper = new JsonMapper();
	private final ProviderClient client = new ProviderClient(mapper, 0, 0);
	private final WebPageFetcher robots = new WebPageFetcher(client, true);
	private final List<String> requests = new CopyOnWriteArrayList<>();
	private final List<String> bodies = new CopyOnWriteArrayList<>();
	private HttpServer server;

	@AfterEach
	void stop() {
		if (server != null) server.stop(0);
	}

	record Reply(int status, String type, String body) {
		static Reply json(String body) {
			return new Reply(200, "application/json", body);
		}
	}

	@Test
	void workableReadsEveryJobWithItsVisibleLocationsAndTheAccountName() {
		String base = serve(path -> path.startsWith("/api/v1/widget/accounts/acme") ? Reply.json("""
				{"name":"Acme Labs","jobs":[
				 {"shortcode":"AB12","title":"Backend Engineer","employment_type":"Full-time","telecommuting":false,
				  "workplace_type":"hybrid","url":"https://apply.workable.com/j/AB12","application_url":"https://apply.workable.com/j/AB12/apply",
				  "published_on":"2026-12-01","description":"<p>APIs.</p>","requirements":"<p>Java.</p>",
				  "locations":[{"city":"Bengaluru","region":"Karnataka","country":"India","hidden":false},
				               {"city":"Secret","country":"Nowhere","hidden":true}]},
				 {"shortcode":"CD34","title":"Support Engineer","telecommuting":true,"city":"Pune","country":"India",
				  "url":"https://apply.workable.com/j/CD34","created_at":"2026-11-30"}]}""") : null);

		var fetched = new WorkableAdapter(client, robots, base).fetch("acme");

		assertThat(fetched.employer()).isEqualTo("Acme Labs");
		assertThat(fetched.listings()).extracting(JobListing::externalId).containsExactly("AB12", "CD34");
		JobListing backend = fetched.listings().get(0);
		assertThat(backend.location()).isEqualTo("Bengaluru, Karnataka, India");
		assertThat(backend.workMode()).isEqualTo("HYBRID");
		assertThat(backend.employmentType()).isEqualTo("FULL_TIME");
		assertThat(backend.description()).contains("APIs.", "Java.");
		assertThat(backend.applyUrl()).endsWith("/apply");
		assertThat(backend.sourceUrl()).isEqualTo("https://apply.workable.com/j/AB12");
		assertThat(backend.publishedAt()).isEqualTo(Instant.parse("2026-12-01T00:00:00Z"));
		assertThat(fetched.listings().get(1).workMode()).isEqualTo("REMOTE");
		assertThat(fetched.listings().get(1).location()).isEqualTo("Pune, India");
		assertThat(backend.compensation()).isNull();
	}

	@Test
	void robotsRulesAreFollowedBeforeAnyListingIsRead() {
		String base = serve(path -> path.equals("/robots.txt")
				? new Reply(200, "text/plain", "User-agent: *\nDisallow: /api/\n") : Reply.json("{\"jobs\":[]}"));

		assertThatThrownBy(() -> new WorkableAdapter(client, robots, base).fetch("acme")).hasMessage("ROBOTS_DISALLOWED");
		assertThat(requests).containsExactly("/robots.txt");
	}

	@Test
	void recruiteeSkipsUnpublishedOffersAndKeepsStatedPayAndClosingDate() {
		String base = serve(path -> path.equals("/acme/api/offers/") ? Reply.json("""
				{"offers":[
				 {"id":11,"title":"Data Analyst","status":"published","company_name":"Acme BV",
				  "careers_url":"https://acme.recruitee.com/o/data-analyst","careers_apply_url":"https://acme.recruitee.com/o/data-analyst/c/new",
				  "locations":[{"city":"Mumbai","state":"Maharashtra","country":"India"}],"remote":true,"on_site":true,
				  "employment_type_code":"fulltime_permanent","description":"<p>SQL.</p>","requirements":"<p>Python.</p>",
				  "published_at":"2026-12-02 09:30:00 UTC","close_at":"2027-01-15 00:00:00 UTC",
				  "salary":{"min":"600000","max":"900000","currency":"INR","period":"year"}},
				 {"id":12,"title":"Draft role","status":"draft"}]}""") : null);

		var fetched = new RecruiteeAdapter(client, robots, base + "/%s").fetch("acme");

		assertThat(fetched.employer()).isEqualTo("Acme BV");
		assertThat(fetched.listings()).singleElement().satisfies(job -> {
			assertThat(job.externalId()).isEqualTo("11");
			assertThat(job.location()).isEqualTo("Mumbai, Maharashtra, India");
			assertThat(job.workMode()).isEqualTo("HYBRID");
			assertThat(job.employmentType()).isEqualTo("FULL_TIME");
			assertThat(job.compensation()).isEqualTo("INR 600,000–900,000 a year");
			assertThat(job.publishedAt()).isEqualTo(Instant.parse("2026-12-02T09:30:00Z"));
			assertThat(job.expiresAt()).isEqualTo(Instant.parse("2027-01-15T00:00:00Z"));
			assertThat(job.applyUrl()).endsWith("/c/new");
		});
		assertThatThrownBy(() -> new RecruiteeAdapter(client, robots, base + "/%s").fetch("acme.evil"))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void personioReadsTheXmlFeedAndNeverLinksOffTheEmployersSite() {
		String base = serve(path -> path.startsWith("/acme/xml") ? new Reply(200, "text/xml; charset=utf-8", """
				<?xml version="1.0" encoding="UTF-8"?>
				<workzag-jobs>
				 <position>
				  <id>501</id><subcompany>Acme GmbH</subcompany><office>Bengaluru</office>
				  <additionalOffices><office>Remote</office></additionalOffices>
				  <name>Frontend Developer</name><employmentType>permanent</employmentType><schedule>full-time</schedule>
				  <createdAt>2026-12-03T10:00:00+00:00</createdAt><applyUrl>https://phish.example/apply</applyUrl>
				  <jobDescriptions><jobDescription><name>Your tasks</name><value><![CDATA[<p>React.</p>]]></value></jobDescription></jobDescriptions>
				 </position>
				 <position><id>502</id><office>Berlin</office><name>Working Student</name><employmentType>working_student</employmentType></position>
				</workzag-jobs>""") : null);
		String site = base + "/acme";

		var fetched = new PersonioAdapter(client, robots, base + "/%s").fetch("acme");

		assertThat(fetched.employer()).isEqualTo("Acme GmbH");
		assertThat(fetched.listings()).extracting(JobListing::externalId).containsExactly("501", "502");
		JobListing frontend = fetched.listings().get(0);
		assertThat(frontend.location()).isEqualTo("Bengaluru; Remote");
		assertThat(frontend.employmentType()).isEqualTo("FULL_TIME");
		assertThat(frontend.description()).isEqualTo("<h3>Your tasks</h3>\n<p>React.</p>");
		assertThat(frontend.applyUrl()).isEqualTo(site + "/job/501");
		assertThat(frontend.sourceUrl()).isEqualTo(site + "/job/501");
		assertThat(fetched.listings().get(1).employmentType()).isEqualTo("INTERNSHIP");
	}

	@Test
	void personioRefusesDocumentTypesSoEntitiesCannotReadFiles() {
		String xml = "<?xml version=\"1.0\"?><!DOCTYPE workzag-jobs [<!ENTITY x SYSTEM \"file:///etc/hosts\">]>"
				+ "<workzag-jobs><position><id>1</id><name>&x;</name></position></workzag-jobs>";

		assertThatThrownBy(() -> PersonioAdapter.parse(xml, 0)).hasMessage("Invalid provider response");
		assertThatThrownBy(() -> PersonioAdapter.parse("<jobs/>", 0)).hasMessage("Invalid provider response");
	}

	@Test
	void personioAcceptsAFullFeedHostButNotAnotherSite() {
		var adapter = new PersonioAdapter(client, robots, "https://%s.jobs.personio.de");

		assertThat(adapter.site("acme")).isEqualTo("https://acme.jobs.personio.de");
		assertThat(adapter.site("Acme.jobs.personio.com")).isEqualTo("https://acme.jobs.personio.com");
		assertThatThrownBy(() -> adapter.site("acme.example.com")).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void smartRecruitersPagesAndReadsOnlyIndiaPostingsWhenAsked() {
		String base = serve(path -> {
			if (path.startsWith("/v1/companies/acme/postings?")) {
				return path.contains("offset=0") ? Reply.json("""
						{"totalFound":101,"content":[
						 {"id":"p1","name":"QA Engineer","releasedDate":"2026-12-01T08:00:00.000Z","company":{"name":"Acme Inc"},
						  "location":{"city":"Hyderabad","region":"Telangana","country":"in","remote":false}},
						 {"id":"p2","name":"US Sales","company":{"name":"Acme Inc"},"location":{"city":"Austin","country":"us"}}]}""")
						: Reply.json("{\"totalFound\":101,\"content\":[{\"id\":\"p3\",\"name\":\"Remote SRE\",\"location\":{\"country\":\"in\",\"remote\":true}}]}");
			}
			if (path.startsWith("/v1/companies/acme/postings/")) {
				String id = path.substring(path.lastIndexOf('/') + 1);
				return Reply.json("{\"applyUrl\":\"https://jobs.smartrecruiters.com/acme/" + id + "/apply\",\"postingUrl\":\"https://jobs.smartrecruiters.com/acme/"
						+ id + "\",\"typeOfEmployment\":{\"label\":\"Full-time\"},\"jobAd\":{\"sections\":{\"jobDescription\":{\"title\":\"Role\",\"text\":\"<p>Test.</p>\"}}}}");
			}
			return null;
		});

		var fetched = new SmartRecruitersAdapter(client, robots, base).fetch("acme", true);

		assertThat(fetched.employer()).isEqualTo("Acme Inc");
		assertThat(fetched.listings()).extracting(JobListing::externalId).containsExactly("p1", "p3");
		JobListing qa = fetched.listings().get(0);
		assertThat(qa.location()).isEqualTo("Hyderabad, Telangana, India");
		assertThat(qa.workMode()).isEqualTo("ONSITE");
		assertThat(qa.employmentType()).isEqualTo("FULL_TIME");
		assertThat(qa.description()).isEqualTo("<h3>Role</h3>\n<p>Test.</p>");
		assertThat(qa.sourceUrl()).isEqualTo("https://jobs.smartrecruiters.com/acme/p1");
		assertThat(fetched.listings().get(1).workMode()).isEqualTo("REMOTE");
		assertThat(requests).noneMatch(path -> path.endsWith("/postings/p2"));
	}

	@Test
	void workdayPostsSearchPagesAndReadsEachLikelyIndiaJob() {
		String base = serve(path -> {
			if (path.equals("/wday/cxs/acme/External/jobs")) {
				return bodies.get(bodies.size() - 1).contains("\"offset\":0") ? Reply.json("""
						{"total":3,"jobPostings":[
						 {"title":"Engineer","externalPath":"/job/Bengaluru/Engineer_R1","locationsText":"Bengaluru"},
						 {"title":"Analyst","externalPath":"/job/Dallas/Analyst_R2","locationsText":"Dallas, TX"},
						 {"title":"Lead","externalPath":"/job/Multi/Lead_R3","locationsText":"3 Locations"}]}""")
						: Reply.json("{\"jobPostings\":[]}");
			}
			if (path.startsWith("/wday/cxs/acme/External/job/")) {
				String id = path.substring(path.lastIndexOf('_') + 1);
				return Reply.json("{\"jobPostingInfo\":{\"id\":\"x" + id + "\",\"jobReqId\":\"" + id + "\",\"title\":\"Role " + id
						+ "\",\"location\":\"Bengaluru\",\"additionalLocations\":[\"Pune\"],\"country\":{\"descriptor\":\"India\"},"
						+ "\"timeType\":\"Full time\",\"remoteType\":\"Hybrid\",\"startDate\":\"2026-12-04\",\"jobDescription\":\"<p>Do.</p>\"}}");
			}
			return null;
		});

		var fetched = new WorkdayAdapter(client, robots, base).fetch("Acme.wd3.myworkdayjobs.com/External", true);

		assertThat(fetched.listings()).extracting(JobListing::externalId).containsExactly("R1", "R3");
		JobListing first = fetched.listings().get(0);
		assertThat(first.location()).isEqualTo("Bengaluru; Pune; India");
		assertThat(first.workMode()).isEqualTo("HYBRID");
		assertThat(first.employmentType()).isEqualTo("FULL_TIME");
		assertThat(first.sourceUrl()).isEqualTo("https://acme.wd3.myworkdayjobs.com/External/job/Bengaluru/Engineer_R1");
		assertThat(first.publishedAt()).isEqualTo(Instant.parse("2026-12-04T00:00:00Z"));
		assertThat(bodies.stream().filter(body -> !body.isEmpty())).singleElement().asString()
				.contains("\"limit\":20", "\"offset\":0");
		assertThat(requests).noneMatch(path -> path.contains("Analyst_R2"));
	}

	@Test
	void workdayBoardsNeedTheirHostAndSite() {
		assertThat(WorkdayAdapter.board("acme.wd5.myworkdayjobs.com/Careers_IN"))
				.isEqualTo(new WorkdayAdapter.Board("acme.wd5.myworkdayjobs.com", "acme", "Careers_IN"));
		assertThatThrownBy(() -> WorkdayAdapter.board("acme.example.com/Careers")).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> WorkdayAdapter.board("acme.wd5.myworkdayjobs.com/../admin")).isInstanceOf(IllegalArgumentException.class);
		assertThat(WorkdayAdapter.mayBeInIndia("Remote - APAC")).isTrue();
		assertThat(WorkdayAdapter.mayBeInIndia("London")).isFalse();
	}

	@Test
	void adzunaStaysOffWithoutKeysAndSendsThemOnlyAsQueryParameters() {
		String base = serve(path -> path.startsWith("/v1/api/jobs/in/search/1?") ? Reply.json("""
				{"count":1,"results":[{"id":"777","title":"<strong>Java</strong> Developer","company":{"display_name":"Acme Pvt Ltd"},
				 "location":{"display_name":"Chennai, Tamil Nadu"},"contract_time":"full_time","description":"Spring services…",
				 "redirect_url":"https://www.adzuna.in/details/777","created":"2026-12-04T06:00:00Z","salary_min":500000}]}""") : null);

		assertThatThrownBy(() -> new AdzunaAdapter(client, base, "", "", "in").fetch("java")).hasMessage("NOT_CONFIGURED");
		assertThat(requests).isEmpty();

		var fetched = new AdzunaAdapter(client, base, "id1", "key1", "in").fetch("java developer@Chennai");

		assertThat(requests).singleElement().asString()
				.contains("app_id=id1", "app_key=key1", "what=java+developer", "where=Chennai", "max_days_old=30");
		assertThat(fetched.listings()).singleElement().satisfies(job -> {
			assertThat(job.title()).isEqualTo("Java Developer");
			assertThat(job.company()).isEqualTo("Acme Pvt Ltd");
			assertThat(job.employmentType()).isEqualTo("FULL_TIME");
			assertThat(job.workMode()).isEqualTo("UNKNOWN");
			// Adzuna's salaries are often its own estimates, so none is shown.
			assertThat(job.compensation()).isNull();
			assertThat(job.sourceUrl()).isEqualTo(job.applyUrl()).isEqualTo("https://www.adzuna.in/details/777");
		});
	}

	@Test
	void searchFeedBoardsAreKeywordsAndAnOptionalPlace() {
		assertThat(AdzunaAdapter.Search.parse("all")).isEqualTo(new AdzunaAdapter.Search("", ""));
		assertThat(AdzunaAdapter.Search.parse("data analyst@India")).isEqualTo(new AdzunaAdapter.Search("data analyst", ""));
		assertThat(AdzunaAdapter.Search.parse("c++@Pune")).isEqualTo(new AdzunaAdapter.Search("c++", "Pune"));
		assertThatThrownBy(() -> AdzunaAdapter.Search.parse("x?app_key=1")).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> AdzunaAdapter.Search.parse("")).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void joobleStaysOffWithoutAKeyAndPostsTheSearch() {
		String key = "0a1b2c3d-4e5f-6789-abcd-ef0123456789";
		String base = serve(path -> path.equals("/api/" + key) ? Reply.json("""
				{"totalCount":1,"jobs":[{"id":-42,"title":"<b>Python</b> Intern","company":"Beta Labs","location":"Noida, Uttar Pradesh",
				 "type":"Internship","snippet":"Help the data team…","salary":"₹15,000 a month","link":"https://jooble.org/desc/-42",
				 "updated":"2026-12-04T10:15:00.0000000"}]}""") : null);

		assertThatThrownBy(() -> new JoobleAdapter(client, mapper, base, "").fetch("python")).hasMessage("NOT_CONFIGURED");

		var fetched = new JoobleAdapter(client, mapper, base, key).fetch("python");

		assertThat(bodies).singleElement().asString().contains("\"keywords\":\"python\"", "\"location\":\"India\"", "\"page\":1");
		assertThat(fetched.listings()).singleElement().satisfies(job -> {
			assertThat(job.externalId()).isEqualTo("-42");
			assertThat(job.title()).isEqualTo("Python Intern");
			assertThat(job.company()).isEqualTo("Beta Labs");
			assertThat(job.employmentType()).isEqualTo("INTERNSHIP");
			assertThat(job.compensation()).isEqualTo("₹15,000 a month");
			assertThat(job.publishedAt()).isEqualTo(Instant.parse("2026-12-04T10:15:00Z"));
		});
	}

	/** Each reply is chosen by path and query; null answers 404. robots.txt is 404 unless the function answers it. */
	private String serve(Function<String, Reply> reply) {
		try {
			server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
			server.createContext("/", exchange -> {
				String path = exchange.getRequestURI().toString();
				requests.add(path);
				bodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
				Reply answer = reply.apply(path);
				if (answer == null) answer = new Reply(404, "text/plain", "not here");
				byte[] body = answer.body().getBytes(StandardCharsets.UTF_8);
				exchange.getResponseHeaders().add("Content-Type", answer.type());
				exchange.sendResponseHeaders(answer.status(), body.length);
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
