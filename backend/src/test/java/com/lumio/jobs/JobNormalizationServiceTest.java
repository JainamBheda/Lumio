package com.lumio.jobs;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.Test;
import com.lumio.jobs.domain.JobNormalizationService;

class JobNormalizationServiceTest {
	private final JobNormalizationService normalization = new JobNormalizationService();

	@Test
	void removesTrackingFragmentsHostCaseDefaultPortsAndTrailingSlashButKeepsMeaningfulQuery() {
		assertThat(normalization.normalizeUrl("HTTPS://Jobs.Example.COM:443/jobs/123/?utm_source=mail&referral=abc&gh_jid=123#apply"))
			.isEqualTo("https://jobs.example.com/jobs/123?gh_jid=123");
		assertThat(normalization.normalizeUrl("http://JOBS.example.com:80/roles/backend///?location=remote&ref=feed"))
			.isEqualTo("http://jobs.example.com/roles/backend?location=remote");
	}

	@Test
	void normalizesContentWithoutDroppingMeaningfulWords() {
		var normalized = normalization.normalize("  SENIOR   Software Engineer ", "Acme, Inc.", " New   York ",
			"<p>Build <strong>reliable</strong> services &amp; tools.</p><script>ignore me</script>",
			"https://jobs.example.com/role?id=7");
		assertThat(normalized.title()).isEqualTo("SENIOR Software Engineer");
		assertThat(normalized.normalizedTitle()).isEqualTo("senior software engineer");
		assertThat(normalized.normalizedCompany()).isEqualTo("acme");
		assertThat(normalized.normalizedLocation()).isEqualTo("new york");
		assertThat(normalized.description()).isEqualTo("Build reliable services & tools.");
		assertThat(normalized.contentFingerprint()).hasSize(64);
	}

	@Test
	void incompleteRecordsDoNotReceiveContentFingerprints() {
		var normalized = normalization.normalize("Backend Engineer", "Example", "Remote", "", "https://example.com/job");
		assertThat(normalized.contentFingerprint()).isNull();
		assertThat(normalization.normalizeUrl("javascript:alert(1)")).isNull();
	}
}
