package com.lumio.profile.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.YearMonth;
import java.util.List;

import org.junit.jupiter.api.Test;

class ExperienceCalculatorTest {

	private static final YearMonth TODAY = YearMonth.of(2026, 12);
	private final ExperienceCalculator calculator = new ExperienceCalculator();

	private static ExperienceCalculator.Entry role(String title, String type, String start, String end, String... skills) {
		return new ExperienceCalculator.Entry(title, type, start, end, List.of(skills));
	}

	@Test
	void countsBothEndMonthsOfAMonthRange() {
		var result = calculator.calculate(List.of(role("Analyst", "Full-time", "2024-01", "2024-12")), TODAY);
		assertThat(result.professionalMonths()).isEqualTo(12);
		assertThat(result.datedEntries()).isEqualTo(1);
	}

	@Test
	void readsEveryAcceptedDateFormat() {
		var result = calculator.calculate(List.of(
				role("Engineer", null, "Mar 2023", "Aug 2023"),
				role("Engineer", null, "September 2021", "2022-02")), TODAY);
		assertThat(result.professionalMonths()).isEqualTo(6 + 6);
	}

	@Test
	void presentRunsToTheCurrentMonth() {
		var result = calculator.calculate(List.of(role("Developer", null, "2026-01", "Present")), TODAY);
		assertThat(result.professionalMonths()).isEqualTo(12);
	}

	@Test
	void overlappingRolesAreCountedOnce() {
		var result = calculator.calculate(List.of(
				role("Developer", null, "2024-01", "2024-12"),
				role("Freelancer", null, "2024-06", "2025-03")), TODAY);
		assertThat(result.professionalMonths()).isEqualTo(15);
	}

	@Test
	void internshipsAreCountedApartFromOtherRoles() {
		var result = calculator.calculate(List.of(
				role("Software Engineering Intern", null, "2023-05", "2023-07"),
				role("Data Analyst", "Internship", "2024-01", "2024-03"),
				role("Data Analyst", "Full-time", "2025-07", "2025-12")), TODAY);
		assertThat(result.internshipMonths()).isEqualTo(6);
		assertThat(result.professionalMonths()).isEqualTo(6);
	}

	@Test
	void yearOnlyDatesUndercountRatherThanOvercount() {
		var result = calculator.calculate(List.of(role("Engineer", null, "2021", "2023")), TODAY);
		assertThat(result.professionalMonths()).isEqualTo(24);
		var sameYear = calculator.calculate(List.of(role("Engineer", null, "2022", "2022")), TODAY);
		assertThat(sameYear.professionalMonths()).isEqualTo(1);
	}

	@Test
	void undatedOrFutureRolesAreNeverGuessed() {
		var result = calculator.calculate(List.of(
				role("Engineer", null, null, "2024-01"),
				role("Engineer", null, "2024-01", null),
				role("Engineer", null, "Spring 2024", "2024-05"),
				role("Engineer", null, "2027-01", "Present")), TODAY);
		assertThat(result.professionalMonths()).isZero();
		assertThat(result.undatedEntries()).isEqualTo(4);
		assertThat(result.datedEntries()).isZero();
	}

	@Test
	void endDatesAfterTodayStopToday() {
		var result = calculator.calculate(List.of(role("Engineer", null, "2026-07", "2027-06")), TODAY);
		assertThat(result.professionalMonths()).isEqualTo(6);
	}

	@Test
	void skillMonthsUseCatalogNamesAndCountOverlapsOnce() {
		var result = calculator.calculate(List.of(
				role("Developer", null, "2024-01", "2024-06", "java", "Postgres"),
				role("Intern", null, "2024-04", "2024-09", "Java", "React.js")), TODAY);
		assertThat(result.skillMonths()).containsEntry("Java", 9).containsEntry("PostgreSQL", 6)
				.containsEntry("React", 6);
	}

	@Test
	void seniorityFollowsYearsInRolesOtherThanInternships() {
		assertThat(Seniority.fromExperience(0, true)).isEqualTo(Seniority.STUDENT);
		assertThat(Seniority.fromExperience(6, false)).isEqualTo(Seniority.ENTRY);
		assertThat(Seniority.fromExperience(12, false)).isEqualTo(Seniority.JUNIOR);
		assertThat(Seniority.fromExperience(36, false)).isEqualTo(Seniority.MID);
		assertThat(Seniority.fromExperience(72, true)).isEqualTo(Seniority.SENIOR);
	}
}
