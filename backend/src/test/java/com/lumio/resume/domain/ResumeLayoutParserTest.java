package com.lumio.resume.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.lumio.resume.domain.ResumeExtractionSchema.FieldValue;

/** A synthetic resume in the common "Company | Title  dates" layout, with wrapped lines. */
class ResumeLayoutParserTest {
	private static final String RESUME = """
			ASHA RAO
			SOFTWARE ENGINEER
			asha@example.com | +91 98765 43210 | Pune, India
			linkedin.com/in/asha-example | github.com/asha-example | leetcode.com/u/asha
			EXPERIENCE
			EXAMPLE SYSTEMS | Software Engineer Mar 2025 – Nov 2025
			• Contributed to three partner integrations for the payments platform, implementing
			client-specific changes using Java 21, Spring Boot and MySQL.
			• Validated 50+ end-to-end scenarios.
			SAMPLE.AI | Software Engineer Intern Nov 2024 – Feb 2025
			• Implemented a CI/CD pipeline using Jenkins.
			PROJECTS
			SMART NOTES | GitHub
			• Built an assistant using React and delivered cached responses in 19ms, which is much
			faster than before.
			READING AID | GitHub
			• Built with Node.js.
			EDUCATION
			Bachelor of Technology (B.Tech.) in Electronics and Telecommunication Engineering Sep 2022 – Jun 2026
			Example College of Engineering, Pune
			9.27 CGPA | Honors: Artificial Intelligence
			Higher Secondary School, Computer Science Jun 2020 – Apr 2022
			Example Society's Junior College, Sangli
			77.5%
			SKILLS
			• LANGUAGES: Java, C++, C.
			• BACKEND: Spring Boot, REST APIs, Express.js
			• CS FUNDAMENTALS: System Design, Data Structures and Algorithms,
			Multithreading.
			""";

	private final DeterministicResumeParser parser = new DeterministicResumeParser();

	@Test
	void readsCompanyAndTitleHeadersWithWrappedBullets() {
		var result = parser.parse(RESUME);

		assertThat(result.experience()).hasSize(2);
		var first = result.experience().getFirst();
		assertThat(first.company().normalizedValue()).isEqualTo("EXAMPLE SYSTEMS");
		assertThat(first.designation().normalizedValue()).isEqualTo("Software Engineer");
		assertThat(first.startDate().normalizedValue()).isEqualTo("Mar 2025");
		assertThat(first.endDate().normalizedValue()).isEqualTo("Nov 2025");
		assertThat(first.responsibilities()).hasSize(2);
		assertThat(first.responsibilities().getFirst().normalizedValue()).endsWith("Java 21, Spring Boot and MySQL.");
		assertThat(RESUME).contains(first.responsibilities().getFirst().evidenceSnippet());
		assertThat(result.experience().get(1).company().normalizedValue()).isEqualTo("SAMPLE.AI");
		assertThat(result.experience().get(1).employmentType().normalizedValue()).isEqualTo("Internship");
	}

	@Test
	void doesNotTurnWrappedBulletTextIntoProjects() {
		var projects = parser.parse(RESUME).projects();

		assertThat(projects).extracting(project -> project.name().normalizedValue())
				.containsExactly("SMART NOTES", "READING AID");
		assertThat(projects.getFirst().contributions()).hasSize(1);
	}

	@Test
	void readsEducationAcrossSeveralLinesWithSpecializationAndGrade() {
		var education = parser.parse(RESUME).education();

		assertThat(education).hasSize(2);
		var degree = education.get(0);
		assertThat(degree.degree().normalizedValue()).isEqualTo("Bachelor of Technology (B.Tech.)");
		assertThat(degree.specialization().normalizedValue()).isEqualTo("Electronics and Telecommunication Engineering");
		assertThat(degree.institution().normalizedValue()).isEqualTo("Example College of Engineering");
		assertThat(degree.startDate().normalizedValue()).isEqualTo("Sep 2022");
		assertThat(degree.endDate().normalizedValue()).isEqualTo("Jun 2026");
		assertThat(degree.grade().normalizedValue()).isEqualTo("9.27 CGPA");
		assertThat(degree.achievements()).extracting(FieldValue::normalizedValue)
				.containsExactly("Honors: Artificial Intelligence");
		var school = education.get(1);
		assertThat(school.degree().normalizedValue()).isEqualTo("Higher Secondary School");
		assertThat(school.specialization().normalizedValue()).isEqualTo("Computer Science");
		assertThat(school.institution().normalizedValue()).isEqualTo("Example Society's Junior College");
		assertThat(school.grade().normalizedValue()).isEqualTo("77.5%");
	}

	@Test
	void readsLocationFullLinksAndEveryListedSkill() {
		var result = parser.parse(RESUME);

		assertThat(result.identity().location().normalizedValue()).isEqualTo("Pune, India");
		assertThat(result.identity().linkedIn().normalizedValue()).isEqualTo("https://linkedin.com/in/asha-example");
		assertThat(result.identity().gitHub().normalizedValue()).isEqualTo("https://github.com/asha-example");
		assertThat(result.identity().portfolio()).isNull();
		assertThat(result.identity().otherProfessionalLinks()).extracting(FieldValue::normalizedValue)
				.containsExactly("https://leetcode.com/u/asha");
		assertThat(result.skills()).extracting(FieldValue::normalizedValue)
				.contains("Java", "C++", "C", "Spring Boot", "REST APIs", "Express.js", "System Design",
						"Data Structures and Algorithms", "Multithreading", "MySQL", "Jenkins", "React", "Node.js")
				.doesNotContain("GitHub", "Spring", "Express", "REST");
	}

	@Test
	void takesProjectAddressesFromLinkedTextWithoutReadingThemAsContent() {
		var result = parser.parse("Sam Example\nProjects\n"
				+ "A VERY LONG PROJECT TITLE FOR A READING ASSISTANT | GitHub | https://github.com/sam/java-reader-2024\n"
				+ "- Built with Python.");

		assertThat(result.projects()).hasSize(1);
		var project = result.projects().getFirst();
		assertThat(project.name().normalizedValue()).isEqualTo("A VERY LONG PROJECT TITLE FOR A READING ASSISTANT");
		assertThat(project.gitHubUrl().normalizedValue()).isEqualTo("https://github.com/sam/java-reader-2024");
		assertThat(project.technologies()).extracting(FieldValue::normalizedValue).containsExactly("Python");
		assertThat(result.skills()).extracting(FieldValue::normalizedValue).containsExactly("Python");
	}

	@Test
	void keepsBulletsThatThePdfDrewAsShapes() {
		var result = parser.parse("""
				Sam Example
				Experience
				EXAMPLE SYSTEMS | Software Engineer Mar 2025 – Nov 2025
				Contributed to three partner integrations for the payments platform, implementing client changes across
				several production services.
				Validated 50+ end-to-end scenarios.
				SAMPLE LABS | Software Engineer Intern Nov 2024 – Feb 2025
				Implemented a pipeline using Jenkins
				Projects
				SMART NOTES | GitHub
				Built an assistant using React.
				Added offline support for students.
				""");

		assertThat(result.experience()).hasSize(2);
		assertThat(result.experience().get(0).responsibilities()).extracting(FieldValue::normalizedValue).containsExactly(
				"Contributed to three partner integrations for the payments platform, implementing client changes across several production services.",
				"Validated 50+ end-to-end scenarios.");
		assertThat(result.experience().get(1).responsibilities()).extracting(FieldValue::normalizedValue)
				.containsExactly("Implemented a pipeline using Jenkins");
		assertThat(result.projects()).hasSize(1);
		assertThat(result.projects().getFirst().contributions()).hasSize(2);
	}

	@Test
	void readsATitleOnTheLineAfterTheCompany() {
		var result = parser.parse("Sam Example\nWork Experience\nExample Labs Jan 2023 - Present\nData Analyst\n- Built reports");

		assertThat(result.experience()).hasSize(1);
		assertThat(result.experience().getFirst().company().normalizedValue()).isEqualTo("Example Labs");
		assertThat(result.experience().getFirst().designation().normalizedValue()).isEqualTo("Data Analyst");
		assertThat(result.experience().getFirst().endDate().normalizedValue()).isEqualTo("Present");
	}
}
