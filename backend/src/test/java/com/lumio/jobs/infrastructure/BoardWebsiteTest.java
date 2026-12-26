package com.lumio.jobs.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.lumio.jobs.domain.JobSourceType;

class BoardWebsiteTest {

	@Test
	void readsTheWebsiteEachPlatformPublishes() {
		assertThat(BoardWebsite.read(JobSourceType.LEVER,
				"<p><a href=\"https://www.nium.example/careers\" class=\"x\">Nium Home Page</a></p>")).contains("https://www.nium.example");
		assertThat(BoardWebsite.read(JobSourceType.ASHBY, "{\"publicWebsite\":\"https:\\/\\/redis.example\\/\"}"))
				.contains("https://redis.example");
		assertThat(BoardWebsite.read(JobSourceType.GREENHOUSE,
				"<a href=\"https://other.example\">Other</a><a href=\"http://zenoti.example/?utm=1&amp;b=2\" class=\"logo\"><img></a>"))
				.contains("https://zenoti.example");
		assertThat(BoardWebsite.read(JobSourceType.ZOHO_RECRUIT,
				"&#34;org_info&#34;:{&#34;name&#34;:&#34;A&#34;,&#34;website&#34;:&#34;www.Encalm.example&#34;}"))
				.contains("https://www.encalm.example");
	}

	@Test
	void saysNothingWhenThePageNamesNoUsableSite() {
		assertThat(BoardWebsite.read(JobSourceType.LEVER, "<a href=\"https://a.example\">Apply</a>")).isEmpty();
		assertThat(BoardWebsite.read(JobSourceType.GREENHOUSE, "<a class=\"logo\" href=\"javascript:void(0)\"></a>")).isEmpty();
		assertThat(BoardWebsite.read(JobSourceType.ASHBY, "{\"publicWebsite\":\"localhost\"}")).isEmpty();
		assertThat(BoardWebsite.read(JobSourceType.KEKA, "<a href=\"https://a.example\" class=\"logo\">")).isEmpty();
	}

	@Test
	void readsOnlyWellFormedBoardAddresses() {
		assertThat(BoardWebsite.page(JobSourceType.LEVER, "nium")).hasValueSatisfying(
				page -> assertThat(page).hasToString("https://jobs.lever.co/nium"));
		assertThat(BoardWebsite.page(JobSourceType.LEVER, "../admin")).isEmpty();
		assertThat(BoardWebsite.page(JobSourceType.ZOHO_RECRUIT, "evil.example")).isEmpty();
		assertThat(BoardWebsite.page(JobSourceType.KEKA, "acme")).isEmpty();
	}
}
