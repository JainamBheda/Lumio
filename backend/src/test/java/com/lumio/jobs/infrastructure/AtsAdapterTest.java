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
 * SmartRecruiters, Workable, Recruitee, Personio, Workday, Keka, Zoho Recruit, Oracle, Adzuna and Jooble against a local stub server, with made-up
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

	@Test
	void kekaReadsTheFeedItsCareersPageNamesWithStatedExperienceAndPay() {
		String feed = "19d678f6-8b79-4532-a5f0-d57b593a822e";
		String base = serve(path -> switch (path) {
			case "/robots.txt" -> new Reply(200, "text/plain", "User-agent: *\nDisallow: /\nAllow: /acme/careers\n");
			case "/acme/careers" -> new Reply(200, "text/html", "<title>Careers at Acme &amp; Sons</title><script>fetch('/ats/documents/"
					+ feed + "/careerportal/abc')</script>");
			case "/acme/careers/api/embedjobs/default/active/19d678f6-8b79-4532-a5f0-d57b593a822e" -> Reply.json("""
					[{"id":7,"title":"Software Engineer","description":"<p>Java.</p>","jobType":2,"experience":"0 - 1",
					  "jobLocations":[{"name":"HQ","city":"Bhopal","state":"MP","countryCode":"IN","countryName":"India"}],
					  "salaryRange":{"minimum":400000.0,"maximum":600000.0,"currency":"INR","salaryPeriod":4},
					  "publishedOn":"2026-12-21T10:35:58.4Z"},
					 {"id":8,"title":"Marketing Intern","jobType":1,"experience":"Fresher","jobLocations":[],"salaryRange":null}]""");
			default -> null;
		});

		var fetched = new KekaAdapter(client, robots, base + "/%s").fetch("acme");

		assertThat(fetched.employer()).isEqualTo("Acme & Sons");
		assertThat(fetched.listings()).hasSize(2);
		JobListing engineer = fetched.listings().get(0);
		assertThat(engineer.location()).isEqualTo("Bhopal, India");
		assertThat(engineer.employmentType()).isEqualTo("FULL_TIME");
		assertThat(engineer.description()).isEqualTo("Experience: 0 - 1 years\n<p>Java.</p>");
		assertThat(engineer.compensation()).isEqualTo("INR 400,000–600,000 a year");
		assertThat(engineer.publishedAt()).isEqualTo(Instant.parse("2026-12-21T10:35:58.4Z"));
		assertThat(engineer.applyUrl()).isEqualTo(base + "/acme/careers/jobdetails/7");
		assertThat(fetched.listings().get(1).employmentType()).isEqualTo("INTERNSHIP");
		assertThat(fetched.listings().get(1).description()).startsWith("Experience: open to freshers");
		assertThat(fetched.listings().get(1).compensation()).isNull();
	}

	@Test
	void portalsKeptOutOfSearchSitesAreNotRead() {
		String base = serve(path -> path.equals("/acme/careers") || path.equals("/acme.zohorecruit.in/jobs/Careers")
				? new Reply(200, "text/html", "<meta name=\"robots\" content=\"noindex\"><script>'/ats/documents/"
						+ "19d678f6-8b79-4532-a5f0-d57b593a822e/x'</script>") : null);

		assertThatThrownBy(() -> new KekaAdapter(client, robots, base + "/%s").fetch("acme")).hasMessage("NOINDEX");
		assertThatThrownBy(() -> new ZohoRecruitAdapter(robots, mapper, java.time.Clock.systemUTC(), base + "/%s")
				.fetch("acme.zohorecruit.in")).hasMessage("NOINDEX");
		assertThat(requests).noneMatch(path -> path.contains("/api/"));
		assertThat(JobSourceAdapter.noindex("<META content='index, follow' NAME='robots'>")).isFalse();
		assertThat(JobSourceAdapter.noindex("<meta content='noindex, nofollow' name=robots>")).isTrue();
		assertThat(JobSourceAdapter.noindex("<p>noindex</p><meta name='description' content='noindex'>")).isFalse();
	}

	@Test
	void kekaTellsAMissingCompanyFromAPageItCannotRead() {
		String base = serve(path -> path.equals("/acme/careers") ? new Reply(200, "text/html", "<title>Our jobs</title>") : null);

		assertThatThrownBy(() -> new KekaAdapter(client, robots, base + "/%s").fetch("acme")).hasMessage("Invalid provider response");
		assertThatThrownBy(() -> new KekaAdapter(client, robots, base + "/%s").fetch("gone")).hasMessage("HTTP_404");
	}

	/** The list as Zoho writes it into an HTML attribute, and an opening as it writes it into a script. */
	private static Reply zohoList(String organisationType, String jobs) {
		return new Reply(200, "text/html", "<meta property=\"og:site_name\" content=\"Acme Labs\" />"
				+ "<input type=\"hidden\" value=\"" + jobs.replace("\"", "&#34;") + "\" id=\"jobs\">"
				+ "<script>var meta = {\"org_info\":{\"mode\":1,\"type\":\"" + organisationType + "\"}};</script>");
	}

	@Test
	void zohoRecruitReadsOpenRolesInIndiaOnceAndSkipsFilledOnes() {
		String list = """
				[{"id":"11","Posting_Title":"Developer","Country":"India","City":"Pune","Publish":true,"Is_Locked":false,"Remote_Job":false},
				 {"id":"12","Posting_Title":"Filled","Country":"India","Publish":false,"Is_Locked":true},
				 {"id":"13","Posting_Title":"Clerk","Country":"Kenya","Publish":true,"Is_Locked":false}]""";
		String detail = "<script>var jobs = JSON.parse('[{\\x22Posting_Title\\x22:\\x22Developer\\x22,\\x22Job_Description\\x22:"
				+ "\\x22<p class=\\\\\\x22a\\\\\\x22>It\\x27s Java.<\\/p>\\x22,\\x22Work_Experience\\x22:\\x22Fresher\\x22,\\x22Job_Type\\x22:"
				+ "\\x22Full time\\x22,\\x22City\\x22:\\x22Pune\\x22,\\x22State\\x22:\\x22Maharashtra\\x22,\\x22Country\\x22:"
				+ "\\x22India\\x22,\\x22Date_Opened\\x22:\\x222026\\-12\\-22\\x22}]');</script>";
		String base = serve(path -> switch (path) {
			case "/acme.zohorecruit.in/jobs/Careers" -> zohoList("internal", list);
			case "/acme.zohorecruit.in/jobs/Careers/11" -> new Reply(200, "text/html", detail);
			default -> null;
		});
		var adapter = new ZohoRecruitAdapter(robots, mapper, java.time.Clock.systemUTC(), base + "/%s");

		var fetched = adapter.fetch("acme.zohorecruit.in", true);

		assertThat(fetched.employer()).isEqualTo("Acme Labs");
		assertThat(fetched.listings()).singleElement().satisfies(job -> {
			assertThat(job.externalId()).isEqualTo("11");
			assertThat(job.location()).isEqualTo("Pune, Maharashtra, India");
			assertThat(job.employmentType()).isEqualTo("FULL_TIME");
			assertThat(job.description()).isEqualTo("Experience: open to freshers\n<p class=\"a\">It's Java.</p>");
			assertThat(job.publishedAt()).isEqualTo(Instant.parse("2026-12-22T00:00:00Z"));
		});
		assertThat(adapter.fetch("acme.zohorecruit.in", true).listings()).hasSize(1);
		assertThat(requests).filteredOn(path -> path.endsWith("/11")).hasSize(1);
		assertThat(requests).filteredOn(path -> path.endsWith("/Careers")).hasSize(2);
		assertThatThrownBy(() -> adapter.fetch("acme.example.com")).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void zohoRecruitRefusesStaffingAgenciesAndNeverTakesAnUnreadablePageForAnEmptyBoard() {
		String base = serve(path -> switch (path) {
			case "/agency.zohorecruit.in/jobs/Careers" -> zohoList("staffing", "[]");
			case "/odd.zohorecruit.in/jobs/Careers" -> new Reply(200, "text/html", "<p>Jobs</p>");
			default -> null;
		});
		var adapter = new ZohoRecruitAdapter(robots, mapper, java.time.Clock.systemUTC(), base + "/%s");

		assertThatThrownBy(() -> adapter.fetch("agency.zohorecruit.in")).hasMessage("STAFFING_AGENCY");
		assertThatThrownBy(() -> adapter.fetch("odd.zohorecruit.in")).hasMessage("Invalid provider response");
	}

	@Test
	void oracleReadsOnlyIndianOpeningsOneByOne() {
		String base = serve(path -> path.contains("recruitingCEJobRequisitions?") ? Reply.json("""
				{"items":[{"TotalJobsCount":3,"requisitionList":[
				 {"Id":"1","Title":"Graduate Engineer Trainee","PrimaryLocation":"BENGALURU, KARNATAKA, India","PrimaryLocationCountry":"IN",
				  "PostedDate":"2026-12-20","WorkplaceType":"Hybrid","secondaryLocations":[]},
				 {"Id":"2","Title":"Analyst","PrimaryLocation":"London","PrimaryLocationCountry":"GB","secondaryLocations":[]},
				 {"Id":"3","Title":"Tester","PrimaryLocation":"Singapore","PrimaryLocationCountry":"SG",
				  "secondaryLocations":[{"Name":"Powai Campus","CountryCode":"IN"}]}]}]}""")
				: path.contains("Id=%221%22") ? Reply.json("""
				{"items":[{"ExternalDescriptionStr":"<p>Build.</p>","ExternalQualificationsStr":"<p>B.Tech.</p>","JobSchedule":"Full time",
				 "ExternalPostedStartDate":"2026-12-20T08:00:00+00:00","ExternalPostedEndDate":"2027-01-10T00:00:00+00:00"}]}""")
				: path.contains("Id=%223%22") ? Reply.json("{\"items\":[{\"ExternalDescriptionStr\":\"Test.\"}]}") : null);

		var fetched = new OracleRecruitingAdapter(client, robots, base).fetch("acme.fa.us2.oraclecloud.com/CX_1", true);

		assertThat(fetched.listings()).extracting(JobListing::externalId).containsExactly("1", "3");
		JobListing trainee = fetched.listings().get(0);
		assertThat(trainee.employmentType()).isEqualTo("INTERNSHIP");
		assertThat(trainee.workMode()).isEqualTo("HYBRID");
		assertThat(trainee.description()).contains("Build.", "B.Tech.");
		assertThat(trainee.publishedAt()).isEqualTo(Instant.parse("2026-12-20T08:00:00Z"));
		assertThat(trainee.expiresAt()).isEqualTo(Instant.parse("2027-01-10T00:00:00Z"));
		assertThat(trainee.applyUrl()).isEqualTo("https://acme.fa.us2.oraclecloud.com/hcmUI/CandidateExperience/en/sites/CX_1/job/1");
		assertThat(fetched.listings().get(1).location()).isEqualTo("Singapore; Powai Campus, India");
		assertThat(requests).noneMatch(path -> path.contains("Id=%222%22"));
		assertThatThrownBy(() -> new OracleRecruitingAdapter(client, robots, base).fetch("evil.example/CX_1"))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void compressedPagesAreUnpackedWithinTheSizeLimit() throws IOException {
		var packed = new java.io.ByteArrayOutputStream();
		try (var out = new java.util.zip.GZIPOutputStream(packed)) {
			out.write("a".repeat(5000).getBytes(StandardCharsets.UTF_8));
		}
		server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		server.createContext("/", exchange -> {
			exchange.getResponseHeaders().add("Content-Encoding", "gzip");
			boolean moved = exchange.getRequestURI().getPath().equals("/moved");
			exchange.sendResponseHeaders(moved ? 302 : 200, moved ? -1 : packed.size());
			if (!moved) exchange.getResponseBody().write(packed.toByteArray());
			exchange.close();
		});
		server.start();
		String base = "http://127.0.0.1:" + server.getAddress().getPort();

		assertThat(client.fetchText(java.net.URI.create(base + "/a"), "text/html", 5000, 0).body()).hasSize(5000);
		assertThat(client.fetchText(java.net.URI.create(base + "/moved"), "text/html", 5000, 0).status()).isEqualTo(302);
		assertThatThrownBy(() -> client.fetchText(java.net.URI.create(base + "/a"), "text/html", 4999, 0))
				.hasMessageContaining("too large");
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
