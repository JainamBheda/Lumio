package com.lumio.resume.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;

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
	void aiRequestRequiresCandidateConsentAndProviderReviews() {
		assertThatThrownBy(() -> new AIProvider.AIRequest("1.0.0", "resume text", null,
				new AIProvider.ProviderApproval(true, true, "review-1"))).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new AIProvider.AIRequest("1.0.0", "resume text", Instant.now(),
				new AIProvider.ProviderApproval(false, true, "review-1"))).isInstanceOf(IllegalArgumentException.class);
		org.assertj.core.api.Assertions.assertThatCode(() -> new AIProvider.AIRequest("1.0.0", "resume text", Instant.now(),
				new AIProvider.ProviderApproval(true, true, "review-1"))).doesNotThrowAnyException();
	}
}
