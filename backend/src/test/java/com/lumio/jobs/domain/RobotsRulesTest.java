package com.lumio.jobs.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** robots.txt group choice, path matching and crawl delay, following RFC 9309. */
class RobotsRulesTest {

	private static final String AGENT = "LumioJobDiscovery";

	@Test
	void longestMatchingRuleWinsAndAllowWinsATie() {
		var rules = RobotsRules.parse("""
				User-agent: *
				Disallow: /careers/
				Allow: /careers/open
				Disallow: /same
				Allow: /same
				""", AGENT);

		assertThat(rules.allows("/careers/internal")).isFalse();
		assertThat(rules.allows("/careers/open-roles")).isTrue();
		assertThat(rules.allows("/same")).isTrue();
		assertThat(rules.allows("/about")).isTrue();
	}

	@Test
	void wildcardsAndEndAnchorsMatch() {
		var rules = RobotsRules.parse("User-agent: *\nDisallow: /*?session=\nDisallow: /*.pdf$\n", AGENT);

		assertThat(rules.allows("/jobs?session=1")).isFalse();
		assertThat(rules.allows("/files/role.pdf")).isFalse();
		assertThat(rules.allows("/files/role.pdf?x=1")).isTrue();
		assertThat(rules.allows("/jobs")).isTrue();
	}

	@Test
	void aGroupNamingThisCrawlerReplacesTheWildcardGroup() {
		var rules = RobotsRules.parse("""
				User-agent: *
				Disallow: /

				User-agent: googlebot
				User-agent: lumiojobdiscovery
				Disallow: /private
				Crawl-delay: 5
				""", AGENT);

		assertThat(rules.allows("/careers")).isTrue();
		assertThat(rules.allows("/private/x")).isFalse();
		assertThat(rules.crawlDelayMillis()).isEqualTo(5000);
	}

	@Test
	void otherCrawlersGroupsAndCommentsAreIgnored() {
		var rules = RobotsRules.parse("""
				# Block everyone from admin
				User-agent: badbot
				Disallow: /

				User-agent: *   # everyone else
				Disallow: /admin # private
				Disallow:
				Crawl-delay: 600
				""", AGENT);

		assertThat(rules.allows("/careers")).isTrue();
		assertThat(rules.allows("/admin/users")).isFalse();
		assertThat(rules.crawlDelayMillis()).isEqualTo(RobotsRules.MAX_CRAWL_DELAY_MILLIS);
	}

	@Test
	void missingAndUnreachableFilesHaveFixedMeanings() {
		assertThat(RobotsRules.allowAll().allows("/anything")).isTrue();
		assertThat(RobotsRules.disallowAll().allows("/")).isFalse();
		assertThat(RobotsRules.parse("", AGENT).allows("/jobs")).isTrue();
	}
}
