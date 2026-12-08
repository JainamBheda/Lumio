package com.lumio.jobs.infrastructure;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.lumio.company.api.CompanyInfoService.WikidataFacts;

import tools.jackson.databind.JsonNode;

/**
 * Looks an employer up in Wikidata (structured data is CC0) by its official website (P856) only, through the query
 * service. A match must be exactly one item; then its headquarters (P159), country (P17) and employee count (P1128,
 * with its point in time P585) are read when each has a single clear value. Nothing is inferred from names.
 *
 * <p>Wikimedia's User-Agent policy asks automated clients for contact details, so lookups run only when the operator
 * sets {@code LUMIO_COMPANY_INFO_CONTACT} (a website or an address of theirs). Lumio sends nothing else.
 */
@Component
public class WikidataClient {

	public enum Status {
		MATCHED, NONE, AMBIGUOUS
	}

	public record Lookup(Status status, WikidataFacts facts) { }

	private static final String DOMAIN = "[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+";

	private final ProviderClient client;
	private final String endpoint;
	private final String userAgent;
	private final boolean usable;

	public WikidataClient(ProviderClient client,
			@Value("${lumio.company-info.wikidata-url:https://query.wikidata.org/sparql}") String endpoint,
			@Value("${lumio.company-info.user-agent:LumioCompanyInfo/1.0}") String agent,
			@Value("${lumio.company-info.contact:}") String contact) {
		this.client = client;
		this.endpoint = endpoint;
		String clean = contact == null ? "" : contact.strip().replaceAll("[\\r\\n()]", "");
		this.usable = !clean.isEmpty();
		this.userAgent = agent.strip() + (clean.isEmpty() ? "" : " (" + clean + ")");
	}

	/** Whether the operator set the contact Wikimedia asks for. */
	public boolean usable() {
		return usable;
	}

	public Lookup lookup(String domain) {
		if (!usable) throw new IllegalStateException("Set LUMIO_COMPANY_INFO_CONTACT before looking employers up in Wikidata.");
		if (domain == null || domain.length() > 253 || !domain.matches(DOMAIN)) return new Lookup(Status.NONE, null);
		var response = client.get(endpoint + "?format=json&query=" + JobSourceAdapter.segment(query(domain)),
				Map.of("Accept", "application/sparql-results+json", "User-Agent", userAgent));
		return read(response.body());
	}

	/** Exact official-website values for the domain, with and without www, http(s) and a trailing slash. */
	static String query(String domain) {
		StringBuilder sites = new StringBuilder();
		for (String scheme : List.of("https://", "http://")) {
			for (String host : List.of(domain, "www." + domain)) {
				sites.append('<').append(scheme).append(host).append("> <").append(scheme).append(host).append("/> ");
			}
		}
		return "SELECT ?item ?hqLabel ?countryLabel ?employees ?when WHERE { VALUES ?site { " + sites
				+ "} ?item wdt:P856 ?site . OPTIONAL { ?item wdt:P159 ?hq } OPTIONAL { ?item wdt:P17 ?country } "
				+ "OPTIONAL { ?item p:P1128 ?st . ?st ps:P1128 ?employees . OPTIONAL { ?st pq:P585 ?when } } "
				+ "SERVICE wikibase:label { bd:serviceParam wikibase:language \"en\" } } LIMIT 100";
	}

	static Lookup read(JsonNode body) {
		JsonNode bindings = body.path("results").path("bindings");
		if (!bindings.isArray()) throw new ProviderException("Invalid provider response", 0);
		Set<String> items = new LinkedHashSet<>();
		Set<String> hqs = new LinkedHashSet<>();
		Set<String> countries = new LinkedHashSet<>();
		record Count(int value, LocalDate when) { }
		List<Count> counts = new ArrayList<>();
		for (JsonNode row : bindings) {
			String item = value(row, "item");
			if (item == null || !item.matches("https?://www\\.wikidata\\.org/entity/Q\\d+")) continue;
			items.add(item.substring(item.lastIndexOf('/') + 1));
			label(row, "hqLabel", hqs);
			label(row, "countryLabel", countries);
			String employees = value(row, "employees");
			if (employees != null) {
				try {
					BigDecimal number = new BigDecimal(employees.replace("+", ""));
					if (number.signum() > 0 && number.compareTo(BigDecimal.valueOf(Integer.MAX_VALUE)) < 0) {
						String when = value(row, "when");
						counts.add(new Count(number.intValue(), when == null || when.length() < 10 ? null
								: LocalDate.parse(when.replaceFirst("^\\+", "").substring(0, 10))));
					}
				}
				catch (RuntimeException exception) {
					// A count that isn't a plain number is left out.
				}
			}
		}
		if (items.isEmpty()) return new Lookup(Status.NONE, null);
		if (items.size() > 1) return new Lookup(Status.AMBIGUOUS, null);
		Count count = counts.stream().filter(c -> c.when() != null).max((a, b) -> a.when().compareTo(b.when())).orElse(null);
		if (count == null && counts.stream().map(Count::value).distinct().count() == 1) count = counts.get(0);
		return new Lookup(Status.MATCHED, new WikidataFacts(items.iterator().next(), hqs.size() == 1 ? hqs.iterator().next() : null,
				countries.size() == 1 ? countries.iterator().next() : null, count == null ? null : count.value(),
				count == null ? null : count.when()));
	}

	private static void label(JsonNode row, String name, Set<String> into) {
		String value = value(row, name);
		// Without an English label the service returns the item id, which is not a name.
		if (value != null && !value.isBlank() && !value.matches("Q\\d+")) into.add(value.strip());
	}

	private static String value(JsonNode row, String name) {
		JsonNode node = row.path(name).path("value");
		return node.isMissingNode() || node.isNull() ? null : node.asString(null);
	}
}
