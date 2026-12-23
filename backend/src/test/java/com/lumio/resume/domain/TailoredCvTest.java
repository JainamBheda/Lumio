package com.lumio.resume.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

import com.lumio.resume.domain.ResumeExtractionSchema.AchievementReview;
import com.lumio.resume.domain.ResumeExtractionSchema.CertificationReview;
import com.lumio.resume.domain.ResumeExtractionSchema.EducationReview;
import com.lumio.resume.domain.ResumeExtractionSchema.ExperienceReview;
import com.lumio.resume.domain.ResumeExtractionSchema.IdentityReview;
import com.lumio.resume.domain.ResumeExtractionSchema.ProjectReview;
import com.lumio.resume.domain.ResumeExtractionSchema.ResumeReviewData;

class TailoredCvTest {

	private static final ResumeReviewData ASHA = new ResumeReviewData(
			new IdentityReview("Asha Rao", "asha@example.com", "+91 90000 00001", "Pune", "https://www.linkedin.com/in/asha", null, null, List.of("https://leetcode.com/asha"),
					"Java Developer", "Backend developer who likes small, tested services."),
			List.of(new EducationReview("Example Institute", "B.Tech", "Computer Science", "2020", "2024", "8.6 CGPA", List.of())),
			List.of(new ExperienceReview("Beta Labs", "Developer", "Full-time", "Pune", "2024-06", "Present",
					List.of("Reviewed code for three teams", "Built reports in SQL used by 40 people"), List.of("Redis"),
					List.of("Cut report time by 30% with Java", "Reviewed code for three teams")),
					new ExperienceReview("Old Co", "Intern", null, null, "2023-01", "2023-06", List.of("Wrote tests"), List.of(), List.of())),
			List.of(new ProjectReview("Photo wall", "A gallery for college events", null, List.of("CSS"), null, null, List.of()),
					new ProjectReview("Shop API", "Orders service", "Lead", List.of("Java", "PostgreSQL"), "https://github.com/asha/shop", null,
							List.of("Handled 200 orders a day"))),
			List.of("CSS", "Figma", "SQL", "Java"), List.of(new CertificationReview("Java Basics", "Example Org", "2024-02", null, null, null)),
			List.of(new AchievementReview("Winner, college hackathon", null, null, "2023", null)));

	@Test
	void whatTheListingAsksForComesFirstAndTheRestKeepsItsOrder() {
		TailoredCv cv = CvTailor.tailor(ASHA, List.of("Java", "SQL", "Redis", "Kafka"));

		assertThat(cv.skills()).containsExactly("Java", "SQL", "Redis", "CSS", "Figma");
		assertThat(cv.experience()).extracting(TailoredCv.Entry::title).containsExactly("Developer at Beta Labs", "Intern at Old Co");
		assertThat(cv.experience().get(0).bullets()).containsExactly("Built reports in SQL used by 40 people",
				"Cut report time by 30% with Java", "Reviewed code for three teams");
		assertThat(cv.experience().get(0).dates()).isEqualTo("Jun 2024 - Present");
		assertThat(cv.projects()).extracting(TailoredCv.Entry::title).containsExactly("Shop API (Lead)", "Photo wall");
		assertThat(cv.missing()).containsExactly("Kafka");
		assertThat(cv.changes()).containsExactly("Added to your skills from your own entries: Redis (listed under Beta Labs).",
				"Skills the listing asks for come first: Java, SQL, Redis.",
				"Points that mention what the listing asks for come first under Beta Labs.",
				"Your project closest to the role comes first: Shop API (Lead).");
	}

	@Test
	void nothingIsInventedAndNothingIsLost() {
		TailoredCv plain = CvTailor.tailor(ASHA, List.of());
		TailoredCv tailored = CvTailor.tailor(ASHA, List.of("Java", "SQL", "Kafka", "AWS"));

		assertThat(plain.changes()).isEmpty();
		assertThat(plain.skills()).containsExactly("CSS", "Figma", "SQL", "Java");
		// Every word printed is one the candidate confirmed, and the same ones as without a listing.
		assertThat(words(tailored)).containsExactlyInAnyOrderElementsOf(words(plain));
		assertThat(String.join(" ", words(tailored))).doesNotContain("Kafka", "AWS");
	}

	@Test
	void emptyFactsMakeAnEmptyCvNotAnError() {
		TailoredCv cv = CvTailor.tailor(new ResumeReviewData(null, null, null, null, null, null, null), List.of("Java"));
		assertThat(cv.sections()).isEmpty();
		assertThat(cv.missing()).containsExactly("Java");
		var blank = new ResumeReviewData(new IdentityReview(" ", null, null, null, null, null, null, null, " ", null), null,
				java.util.Arrays.asList(null, new ExperienceReview(null, null, null, null, null, null, null, null, null)), null, List.of(" "), null, null);
		assertThat(CvTailor.tailor(blank, List.of()).sections()).isEmpty();
	}

	@Test
	void datesAreWrittenOutOnlyWhenTheyAreClear() {
		assertThat(CvTailor.dates("2024-06", "2025-01-31")).isEqualTo("Jun 2024 - Jan 2025");
		assertThat(CvTailor.dates("2024", null)).isEqualTo("2024");
		assertThat(CvTailor.dates("2024-13", "Summer 2025")).isEqualTo("2024-13 - Summer 2025");
		assertThat(CvTailor.dates(null, " ")).isEmpty();
	}

	/** What an application system would read: the same parser that reads uploaded CVs gets the same facts back. */
	@Test
	void bothFilesReadBackAsTheSameCv() throws Exception {
		TailoredCv cv = CvTailor.tailor(ASHA, List.of("Java", "SQL"));
		String pdf = new PdfResumeExtractor().extract(CvPdfWriter.write(cv), 20, 100_000);
		String docx = new DocxResumeExtractor().extract(CvDocxWriter.write(cv), 20, 100_000);
		for (String text : List.of(pdf, docx)) {
			assertThat(text).contains("Asha Rao", "asha@example.com", "linkedin.com/in/asha", "leetcode.com/asha", "Java Developer",
					"Backend developer who likes small, tested services.", "SKILLS", "Java, SQL, CSS, Figma",
					"Developer at Beta Labs", "Jun 2024 - Present", "Cut report time by 30% with Java", "github.com/asha/shop",
					"B.Tech, Computer Science", "Example Institute, 8.6 CGPA", "Java Basics | Example Org | Feb 2024");
			var read = new DeterministicResumeParser().parse(text);
			assertThat(read.identity().email().normalizedValue()).isEqualTo("asha@example.com");
			assertThat(read.skills()).extracting(skill -> skill.normalizedValue()).contains("Java", "SQL", "CSS", "Figma");
			assertThat(read.experience()).extracting(job -> job.company().normalizedValue()).containsExactly("Beta Labs", "Old Co");
			assertThat(read.experience()).extracting(job -> job.designation().normalizedValue()).containsExactly("Developer", "Intern");
			assertThat(read.projects()).extracting(project -> project.name().normalizedValue())
					.containsExactly("Shop API (Lead)", "Photo wall");
			assertThat(read.education()).hasSize(1);
			assertThat(read.identity().headline().normalizedValue()).isEqualTo("Java Developer");
			assertThat(read.identity().summary().normalizedValue()).isEqualTo("Backend developer who likes small, tested services.");
		}
	}

	/** A design is only a look: whichever is chosen, an application system reads the same words. */
	@Test
	void everyDesignSaysTheSame() throws Exception {
		TailoredCv cv = CvTailor.tailor(ASHA, List.of());
		String pdf = sameText(new PdfResumeExtractor().extract(CvPdfWriter.write(cv), 20, 100_000));
		String docx = sameText(new DocxResumeExtractor().extract(CvDocxWriter.write(cv), 20, 100_000));
		for (CvLook.Layout layout : CvLook.Layout.values()) {
			for (CvLook.Accent accent : CvLook.Accent.values()) {
				CvLook look = new CvLook(layout, accent);
				assertThat(sameText(new PdfResumeExtractor().extract(CvPdfWriter.write(cv, look), 20, 100_000))).as("%s", look).isEqualTo(pdf);
				assertThat(sameText(new DocxResumeExtractor().extract(CvDocxWriter.write(cv, look), 20, 100_000))).as("%s", look).isEqualTo(docx);
			}
		}
	}

	private static String sameText(String text) {
		return text.replaceAll("\\s+", " ").strip();
	}

	@Test
	void aLongCvRunsOverPagesWithoutLosingALine() throws Exception {
		List<String> points = IntStream.range(0, 120).mapToObj(n -> "Point number " + n + " about a piece of work that takes "
				+ "enough words to run past the end of one printed line and onto the next one").toList();
		var long_ = new ResumeReviewData(ASHA.identity(), List.of(), List.of(new ExperienceReview("Beta Labs", "Developer", null, null, null,
				null, points, List.of(), List.of())), List.of(), List.of("x".repeat(300)), List.of(), List.of());
		byte[] pdf = CvPdfWriter.write(CvTailor.tailor(long_, List.of()));
		try (var document = org.apache.pdfbox.Loader.loadPDF(pdf)) {
			assertThat(document.getNumberOfPages()).isBetween(4, 8);
		}
		String text = new PdfResumeExtractor().extract(pdf, 20, 100_000);
		for (int n = 0; n < 120; n++) assertThat(text).contains("Point number " + n + " about");
		assertThat(text.replaceAll("\\s", "")).contains("x".repeat(300));
	}

	@Test
	void thePdfPrintsRupeesDropsPicturesAndRefusesLettersItLacks() throws Exception {
		assertThat(pdfOf("Saved \u20B950,000 a year \uD83C\uDFC6 with caf\u00E9 staff \u2013 twice")).contains("Saved Rs 50,000 a year with caf\u00E9 staff \u2013 twice");
		assertThatThrownBy(() -> pdfOf("\u0906\u0936\u093E \u0930\u093E\u0935")).isInstanceOf(CvPdfWriter.UnprintableException.class);
		assertThat(new DocxResumeExtractor().extract(CvDocxWriter.write(withAchievement("\u0906\u0936\u093E \u20B950,000")), 20, 100_000))
				.contains("\u0906\u0936\u093E \u20B950,000");
	}

	private static String pdfOf(String achievement) throws Exception {
		return new PdfResumeExtractor().extract(CvPdfWriter.write(withAchievement(achievement)), 20, 100_000);
	}

	private static TailoredCv withAchievement(String text) {
		return CvTailor.tailor(new ResumeReviewData(ASHA.identity(), null, null, null, null, null,
				List.of(new AchievementReview(text, null, null, null, null))), List.of());
	}

	private static List<String> words(TailoredCv cv) {
		List<String> all = new ArrayList<>(cv.contact());
		all.add(cv.fullName());
		cv.sections().forEach(section -> {
			section.lines().forEach(line -> all.addAll(List.of(line.split(", "))));
			section.entries().forEach(entry -> {
				all.addAll(List.of(entry.title(), entry.detail(), entry.dates()));
				all.addAll(entry.bullets());
				all.addAll(entry.technologies());
				all.addAll(entry.links());
			});
		});
		return all;
	}
}
