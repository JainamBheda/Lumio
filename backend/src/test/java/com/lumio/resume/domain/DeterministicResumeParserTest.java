package com.lumio.resume.domain;

import static org.assertj.core.api.Assertions.assertThat;


import org.junit.jupiter.api.Test;

import com.lumio.resume.domain.ResumeExtractionSchema.ExtractionMethod;
import com.lumio.resume.domain.ResumeExtractionSchema.FieldValue;
import com.lumio.resume.domain.ResumeExtractionSchema.SourceSection;

class DeterministicResumeParserTest {
	private final DeterministicResumeParser parser = new DeterministicResumeParser();

	@Test
	void extractsContactEducationExperienceSkillsAndProjectsWithVerbatimEvidence() {
		String text = """
				Jordan Example
				jordan@example.com | +1 415 555 0134 | https://github.com/jordan
				EDUCATION
				B.Tech Computer Science, Example University, 2020-2024, CGPA: 8.7/10
				EXPERIENCE
				Software Engineer at Lumio Labs | Jan 2024 - Present
				• Built Java services and reduced latency by 35%
				PROJECTS
				Campus Planner
				• Built with React and PostgreSQL
				SKILLS
				Java, React, PostgreSQL
				""";
		var result = parser.parse(text);

		assertThat(result.identity().fullName().normalizedValue()).isEqualTo("Jordan Example");
		assertThat(result.identity().email().normalizedValue()).isEqualTo("jordan@example.com");
		assertThat(result.identity().gitHub().normalizedValue()).isEqualTo("https://github.com/jordan");
		assertThat(result.education()).hasSize(1);
		assertThat(result.education().getFirst().grade().normalizedValue()).isEqualTo("8.7/10");
		assertThat(result.experience()).hasSize(1);
		assertThat(result.experience().getFirst().startDate().normalizedValue()).isEqualTo("Jan 2024");
		assertThat(result.experience().getFirst().endDate().normalizedValue()).isEqualTo("Present");
		assertThat(result.experience().getFirst().responsibilities()).extracting(FieldValue::normalizedValue)
				.contains("Built Java services and reduced latency by 35%");
		assertThat(result.projects()).hasSize(1);
		assertThat(result.projects().getFirst().name().normalizedValue()).isEqualTo("Campus Planner");
		assertThat(result.skills()).extracting(FieldValue::normalizedValue).contains("Java", "React", "PostgreSQL");
		FieldValue evidence = result.experience().getFirst().responsibilities().getFirst();
		assertThat(text).contains(evidence.evidenceSnippet());
		assertThat(evidence.originalText()).isEqualTo(evidence.evidenceSnippet());
		assertThat(evidence.extractionMethod()).isEqualTo(ExtractionMethod.DETERMINISTIC);
		assertThat(evidence.sourceSection()).isEqualTo(SourceSection.EXPERIENCE);
	}

	@Test
	void leavesMissingSectionsEmptyAndDoesNotFabricateDatesOrCredentials() {
		var result = parser.parse("Casey Candidate\ncasey@example.net\nSkills\nRust");
		assertThat(result.education()).isEmpty();
		assertThat(result.experience()).isEmpty();
		assertThat(result.certifications()).isEmpty();
		assertThat(result.identity().fullName().normalizedValue()).isEqualTo("Casey Candidate");
		assertThat(result.education()).noneMatch(value -> value.startDate() != null || value.endDate() != null);
	}

	@Test
	void readsTheJobTitleUnderTheNameAndTheSummary() {
		var result = parser.parse("""
				JORDAN EXAMPLE
				SOFTWARE ENGINEER
				jordan@example.com | +91 90000 00001 | Mumbai, India
				Professional Summary
				Backend developer with two internships in payments,
				now looking for a first full-time role.
				Skills
				Java
				""");
		assertThat(result.identity().headline().normalizedValue()).isEqualTo("SOFTWARE ENGINEER");
		assertThat(result.identity().summary().normalizedValue())
				.isEqualTo("Backend developer with two internships in payments, now looking for a first full-time role.");
		assertThat(result.identity().summary().evidenceSnippet()).isEqualTo("Backend developer with two internships in payments,");
		assertThat(result.identity().location().normalizedValue()).isEqualTo("Mumbai, India");
	}

	@Test
	void digitsInAnEmailAddressAreNotAPhoneNumber() {
		assertThat(parser.parse("Asha Rao\nasha-9876543210@example.com").identity().phone()).isNull();
		assertThat(parser.parse("Asha Rao\nasha-9876543210@example.com | +91 90000 00001").identity().phone().normalizedValue())
				.isEqualTo("+91 90000 00001");
	}

	@Test
	void doesNotTakeOtherLinesForAJobTitleOrSummary() {
		assertThat(parser.parse("Jordan Example\nMumbai, India\nSkills\nJava").identity().headline()).isNull();
		assertThat(parser.parse("Jordan Example\njordan@example.com\nEXPERIENCE\nEngineer at Acme").identity().headline()).isNull();
		assertThat(parser.parse("Jordan Example\nSkills\nJava").identity().summary()).isNull();
		assertThat(parser.parse("Jordan Example\nSummary\n" + "A long line about work done well. \n".repeat(60)).identity().summary()).isNull();
	}
}
