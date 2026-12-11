package com.lumio.profile;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.lumio.profile.api.MatchProfileService;
import com.lumio.profile.domain.AchievementExtractor;

/** The matching profile: values derived from confirmed facts, the candidate's changes, and ownership. */
@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Testcontainers
class MatchProfileApiIT {

	private static final String OWNER = "match.owner@example.com";
	private static final String OTHER = "match.other@example.com";
	private static final String PATH = "/api/v1/profile/me/match-profile";

	/** Dated entirely in the past, so the expected months never depend on today's date. */
	private static final String FACTS = """
			{"schemaVersion":"1.0.0","data":{
			  "skills":["Java","Postgres","Docker"],
			  "experience":[
			    {"company":"Acme","designation":"Backend Engineer","employmentType":"Full-time",
			     "startDate":"2023-01","endDate":"2023-12","technologies":["Java","Kafka"],
			     "responsibilities":["Built billing APIs","Cut p95 latency by 40%"],
			     "accomplishments":["Shipped invoicing used by 200 customers"]},
			    {"company":"Beta","designation":"Software Intern","employmentType":"Internship",
			     "startDate":"2022-05","endDate":"2022-07","technologies":["React"],
			     "responsibilities":[],"accomplishments":[]}],
			  "projects":[{"name":"Job board","technologies":["Next.js"],"contributions":["Reached 1,000 users"],
			     "description":"A job board"}],
			  "achievements":[{"title":"Smart India Hackathon","description":"Won 2nd place","organization":"AICTE"}]
			}}
			""";

	@Container
	@ServiceConnection
	static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:18");

	@Autowired private MockMvc mockMvc;
	@Autowired private JdbcTemplate jdbc;
	@Autowired private MatchProfileService matchProfiles;

	@BeforeEach
	void reset() {
		jdbc.update("DELETE FROM users");
		jdbc.update("INSERT INTO users (email) VALUES (?), (?)", OWNER, OTHER);
		jdbc.update("""
				INSERT INTO candidate_profiles (user_id, graduation_year, location, target_roles, verified_resume_facts)
				SELECT id, 2022, 'Pune', '{Backend Engineer}', ?::jsonb FROM users WHERE email = ?
				""", FACTS, OWNER);
	}

	@Test
	void requiresSignIn() throws Exception {
		mockMvc.perform(get(PATH)).andExpect(status().isUnauthorized());
	}

	@Test
	void derivesYearsSeniorityAndAchievementsFromConfirmedFactsOnly() throws Exception {
		mockMvc.perform(get(PATH).with(user(OWNER)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.resumeConfirmed").value(true))
				.andExpect(jsonPath("$.targetTitles[0]").value("Backend Engineer"))
				.andExpect(jsonPath("$.skills[*].name").value(Matchers.contains("Java", "PostgreSQL", "Docker", "Kafka",
						"React", "Next.js")))
				.andExpect(jsonPath("$.skills[0].months").value(12))
				.andExpect(jsonPath("$.skills[4].months").value(3))
				.andExpect(jsonPath("$.skills[2].months").doesNotExist())
				.andExpect(jsonPath("$.experience.months").value(12))
				.andExpect(jsonPath("$.experience.internshipMonths").value(3))
				.andExpect(jsonPath("$.experience.edited").value(false))
				.andExpect(jsonPath("$.seniority").value("JUNIOR"))
				.andExpect(jsonPath("$.locations[0]").value("Pune"))
				.andExpect(jsonPath("$.achievements[*].text").value(Matchers.contains(
						"Smart India Hackathon: Won 2nd place", "Shipped invoicing used by 200 customers",
						"Cut p95 latency by 40%", "Reached 1,000 users")))
				.andExpect(jsonPath("$.achievements[1].origin").value("Experience · Backend Engineer at Acme"))
				.andExpect(jsonPath("$.achievements[2].metrics[0]").value("40%"));

		mockMvc.perform(get(PATH).with(user(OTHER)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.resumeConfirmed").value(false))
				.andExpect(jsonPath("$.skills").isEmpty())
				.andExpect(jsonPath("$.experience.months").doesNotExist())
				.andExpect(jsonPath("$.achievements").isEmpty());
	}

	@Test
	void savesOnlyTheCandidatesChangesAndMatchingUsesThem() throws Exception {
		String hide = AchievementExtractor.id("Reached 1,000 users");
		String request = """
				{"targetTitles":["Backend Engineer","SDE"],
				 "skills":["Java","PostgreSQL","Kafka","React","Next.js","TypeScript"],
				 "experienceMonths":40,"seniority":null,
				 "locations":["Bengaluru","Remote"],"workModes":["REMOTE","HYBRID"],
				 "hiddenAchievements":["%s","ffffffffffff"],
				 "addedAchievements":["Mentored five juniors"]}
				""".formatted(hide);
		mockMvc.perform(put(PATH).with(user(OWNER)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(request))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.targetTitles").value(Matchers.contains("Backend Engineer", "SDE")))
				.andExpect(jsonPath("$.skills[*].name").value(Matchers.not(Matchers.hasItem("Docker"))))
				.andExpect(jsonPath("$.skills[5].name").value("TypeScript"))
				.andExpect(jsonPath("$.skills[5].source").value("CANDIDATE"))
				.andExpect(jsonPath("$.experience.months").value(40))
				.andExpect(jsonPath("$.experience.edited").value(true))
				.andExpect(jsonPath("$.experience.resumeMonths").value(12))
				.andExpect(jsonPath("$.seniority").value("MID"))
				.andExpect(jsonPath("$.seniorityEdited").value(false))
				.andExpect(jsonPath("$.locations").value(Matchers.contains("Bengaluru", "Remote")))
				.andExpect(jsonPath("$.achievements[?(@.text == 'Reached 1,000 users')].hidden").value(Matchers.contains(true)))
				.andExpect(jsonPath("$.achievements[?(@.text == 'Mentored five juniors')].added").value(Matchers.contains(true)));

		String stored = jdbc.queryForObject("SELECT match_overrides::text FROM candidate_profiles p JOIN users u "
				+ "ON u.id = p.user_id WHERE u.email = ?", String.class, OWNER);
		assertThat(stored).contains("Docker", "TypeScript", hide).doesNotContain("ffffffffffff", "Kafka");

		var facts = matchProfiles.candidateFacts(OWNER);
		assertThat(facts.listedSkills()).contains("Java", "TypeScript").doesNotContain("Docker");
		assertThat(facts.experienceMonths()).isEqualTo(40);
		assertThat(facts.seniority()).isEqualTo("MID");
		assertThat(facts.workModes()).containsExactly("REMOTE", "HYBRID");
		assertThat(facts.preferredLocations()).containsExactly("Bengaluru", "Remote");
		assertThat(facts.skillMonths()).containsEntry("Java", 12);

		// Choosing the level the years already suggest is not stored as a change.
		mockMvc.perform(put(PATH).with(user(OWNER)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
						.content(request.replace("\"seniority\":null", "\"seniority\":\"MID\"")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.seniorityEdited").value(false));
		mockMvc.perform(put(PATH).with(user(OWNER)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
						.content(request.replace("\"seniority\":null", "\"seniority\":\"SENIOR\"")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.seniority").value("SENIOR"))
				.andExpect(jsonPath("$.seniorityEdited").value(true));
	}

	@Test
	void rejectsValuesOutsideTheContract() throws Exception {
		String valid = """
				{"targetTitles":[],"skills":[],"experienceMonths":null,"seniority":null,"locations":[],
				 "workModes":[],"hiddenAchievements":[],"addedAchievements":[]}
				""";
		mockMvc.perform(put(PATH).with(user(OWNER)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(valid))
				.andExpect(status().isOk());
		for (String invalid : new String[] {
				valid.replace("\"seniority\":null", "\"seniority\":\"WIZARD\""),
				valid.replace("\"workModes\":[]", "\"workModes\":[\"ANYWHERE\"]"),
				valid.replace("\"experienceMonths\":null", "\"experienceMonths\":-1"),
				valid.replace("\"hiddenAchievements\":[]", "\"hiddenAchievements\":[\"not-an-id\"]"),
				valid.replace("\"skills\":[]", "\"skills\":[\" \"]"),
				valid.replace("\"targetTitles\":[],", "") }) {
			mockMvc.perform(put(PATH).with(user(OWNER)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(invalid))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
		}
	}
}
