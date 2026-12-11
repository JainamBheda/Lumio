package com.lumio.contacts.infrastructure;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * DEVELOPMENT ONLY ({@code seed} profile). Three made-up employers on reserved {@code .example} domains (RFC 2606),
 * so the contact finder can be shown without anyone's real address:
 *
 * <ul>
 * <li>Northwind Labs: one listing names a talent partner, another spells out a careers inbox.</li>
 * <li>Brightpath Analytics: the listing gives nothing; its site's careers page lists a hiring inbox.</li>
 * <li>Quillstone Studio: nothing published anywhere, so the candidate is asked for an address.</li>
 * </ul>
 *
 * Their sources are disabled and never reviewed, so ingestion never syncs them. {@link DemoSites} serves their pages.
 */
@Component
@Profile("seed")
public class DemoContactSeed {

	private static final Logger log = LoggerFactory.getLogger(DemoContactSeed.class);

	private final JdbcTemplate jdbc;

	public DemoContactSeed(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	@EventListener(ApplicationReadyEvent.class)
	@Transactional
	public void seed() {
		UUID northwind = company("Northwind Labs (demo)", "https://northwind.example");
		UUID brightpath = company("Brightpath Analytics (demo)", "https://brightpath.example");
		UUID quillstone = company("Quillstone Studio (demo)", null);
		job(northwind, "northwind.example", "backend-1", "Backend Engineer (demo)", """
				Northwind Labs builds routing software for small delivery fleets.
				Requirements
				- 1+ years of Java and SQL
				- Comfortable with REST APIs and Git
				Questions about the role? Write to Asha Rao, Talent Partner, at asha.rao@northwind.example.
				""");
		job(northwind, "northwind.example", "data-1", "Data Analyst Intern (demo)", """
				Join the Northwind analytics team for six months.
				Requirements
				- SQL and Python
				To apply, send your CV to careers [at] northwind [dot] example with the role in the subject line.
				""");
		job(brightpath, "brightpath.example", "frontend-1", "Frontend Developer (demo)", """
				Brightpath Analytics makes dashboards for schools.
				Requirements
				- React and TypeScript
				- An eye for accessible design
				""");
		job(quillstone, "quillstone.example", "design-1", "Product Designer (demo)", """
				Quillstone Studio designs booking apps for clinics.
				Requirements
				- A portfolio of shipped product work
				""");
		log.info("Contact finder demo data is in place (seed profile)");
	}

	private UUID company(String name, String website) {
		UUID id = UUID.nameUUIDFromBytes(("lumio-demo-company:" + name).getBytes(StandardCharsets.UTF_8));
		jdbc.update("INSERT INTO companies (id, name, normalized_name, website) VALUES (?, ?, ?, ?) ON CONFLICT DO NOTHING",
				id, name, name.toLowerCase(Locale.ROOT), website);
		return jdbc.queryForObject("SELECT id FROM companies WHERE normalized_name = ?", UUID.class, name.toLowerCase(Locale.ROOT));
	}

	private void job(UUID company, String domain, String externalId, String title, String description) {
		String careers = "https://" + domain + "/careers";
		UUID source = UUID.nameUUIDFromBytes(("lumio-demo-source:" + domain).getBytes(StandardCharsets.UTF_8));
		jdbc.update("""
				INSERT INTO job_sources (id, company_id, provider, board_id, careers_url, enabled, terms_reviewed)
				VALUES (?, ?, 'CAREERS_PAGE', ?, ?, false, false) ON CONFLICT DO NOTHING
				""", source, company, careers, careers);
		UUID sourceId = jdbc.queryForObject("SELECT id FROM job_sources WHERE provider = 'CAREERS_PAGE' AND board_id = ?",
				UUID.class, careers);
		String url = careers + "/" + externalId;
		jdbc.update("""
				INSERT INTO jobs (id, company_id, source_id, external_id, title, location, work_mode, employment_type, description,
				    apply_url, source_url, normalized_title, normalized_company, normalized_location, normalized_description)
				VALUES (?, ?, ?, ?, ?, 'Pune', 'HYBRID', 'FULL_TIME', ?, ?, ?, ?, ?, 'pune', ?)
				ON CONFLICT DO NOTHING
				""", UUID.nameUUIDFromBytes(("lumio-demo-job:" + url).getBytes(StandardCharsets.UTF_8)), company, sourceId,
				externalId, title, description.strip(), url, url, title.toLowerCase(Locale.ROOT),
				domain.substring(0, domain.indexOf('.')), description.strip().toLowerCase(Locale.ROOT).replaceAll("\\s+", " "));
	}
}
