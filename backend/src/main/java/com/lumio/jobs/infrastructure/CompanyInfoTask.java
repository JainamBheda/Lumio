package com.lumio.jobs.infrastructure;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.lumio.common.tasks.TaskHandler;
import com.lumio.common.tasks.TaskQueue;
import com.lumio.company.api.CompanyInfoService;

/**
 * Looks up the logo and Wikidata facts of employers with open public listings, at most once every
 * {@code lumio.company-info.refresh-days}. Off until {@code LUMIO_COMPANY_INFO_ENABLED=true}. Only employers with a
 * known domain are looked up: one an operator set, one learned from their careers page or site, or the website on
 * their record. A failed lookup keeps what was known.
 */
@Component
public class CompanyInfoTask implements TaskHandler {

	public static final String TASK = "COMPANY_INFO";
	private static final Logger log = LoggerFactory.getLogger(CompanyInfoTask.class);

	private final CompanyInfoService info;
	private final CompanyLogoReader logos;
	private final WikidataClient wikidata;
	private final TaskQueue tasks;
	private final JdbcTemplate jdbc;
	private final boolean enabled;
	private final Duration refresh;
	private final int batch;

	public CompanyInfoTask(CompanyInfoService info, CompanyLogoReader logos, WikidataClient wikidata, TaskQueue tasks,
			JdbcTemplate jdbc, @Value("${lumio.company-info.enabled:false}") boolean enabled,
			@Value("${lumio.company-info.refresh-days:30}") int refreshDays,
			@Value("${lumio.company-info.batch:25}") int batch) {
		this.info = info;
		this.logos = logos;
		this.wikidata = wikidata;
		this.tasks = tasks;
		this.jdbc = jdbc;
		this.enabled = enabled;
		this.refresh = Duration.ofDays(Math.max(1, refreshDays));
		this.batch = Math.max(1, Math.min(200, batch));
	}

	@Override
	public String kind() {
		return TASK;
	}

	@Override
	public int concurrency() {
		return 1;
	}

	/** Queues employers that are due. Returns how many were queued. */
	@Scheduled(initialDelayString = "${lumio.company-info.initial-delay-ms:120000}",
			fixedDelayString = "${lumio.company-info.sweep-delay-ms:3600000}")
	public int sweep() {
		if (!enabled) return 0;
		var employers = jdbc.queryForList("SELECT DISTINCT company_id FROM jobs WHERE status = 'ACTIVE' "
				+ "AND owner_user_id IS NULL LIMIT 5000", UUID.class);
		int queued = 0;
		for (var target : info.due(employers, refresh, batch)) {
			if (tasks.enqueue(TASK, target.companyId().toString(), Map.of("company", target.companyId().toString()))) queued++;
		}
		return queued;
	}

	@Override
	public void handle(Map<String, String> payload) {
		UUID companyId = UUID.fromString(payload.get("company"));
		var target = info.target(companyId).orElse(null);
		if (target == null) return;
		try {
			logos.read(target.domain()).ifPresent(logo -> info.saveLogo(companyId, logo.contentType(), logo.bytes(),
					logo.sha256(), logo.sourceUrl()));
		}
		catch (RuntimeException exception) {
			log.info("Employer logo lookup failed (companyId={}, failure={})", companyId, exception.getClass().getSimpleName());
		}
		if (!wikidata.usable()) {
			info.checked(companyId, null, true);
			return;
		}
		try {
			var lookup = wikidata.lookup(target.domain());
			info.checked(companyId, lookup.status() == WikidataClient.Status.MATCHED ? lookup.facts() : null, false);
		}
		catch (RuntimeException exception) {
			String code = exception instanceof ProviderException ? exception.getMessage() : exception.getClass().getSimpleName();
			log.info("Wikidata lookup failed (companyId={}, failure={})", companyId, code);
			info.checked(companyId, null, true);
		}
	}
}
