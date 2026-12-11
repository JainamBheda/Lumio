package com.lumio.jobs.infrastructure;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import com.lumio.jobs.domain.JobListing;
import com.lumio.jobs.domain.JobSourceType;

/**
 * A Personio careers site, through the XML job feed every Personio site publishes
 * ({@code {company}.jobs.personio.de/xml?language=en}, no key). The board identifier is the company's subdomain,
 * or the full host for sites on {@code jobs.personio.com}. The feed is parsed with document types and external
 * entities refused. robots.txt is checked before each read.
 */
@Component
public class PersonioAdapter implements JobSourceAdapter {

	private static final int MAX_BYTES = 20 * 1024 * 1024;

	private final ProviderClient client;
	private final WebPageFetcher robots;
	private final String siteTemplate;

	/** {@code siteTemplate} has one {@code %s} for the subdomain. */
	public PersonioAdapter(ProviderClient client, WebPageFetcher robots,
			@Value("${lumio.jobs.personio-url:https://%s.jobs.personio.de}") String siteTemplate) {
		this.client = client;
		this.robots = robots;
		this.siteTemplate = siteTemplate;
	}

	@Override
	public JobSourceType type() {
		return JobSourceType.PERSONIO;
	}

	@Override
	public Fetched fetch(String boardId) {
		String site = site(boardId);
		URI uri = URI.create(site + "/xml?language=en");
		if (!robots.allowed(uri)) throw new ProviderException("ROBOTS_DISALLOWED", 0);
		var response = client.fetchText(uri, "application/xml,text/xml", MAX_BYTES, 0);
		if (response.status() < 200 || response.status() >= 300) {
			throw new ProviderException("HTTP_" + response.status(), response.rateLimitResponses());
		}
		if (!response.contentType().toLowerCase(Locale.ROOT).contains("xml")) {
			throw new ProviderException("Invalid provider response", response.rateLimitResponses());
		}
		Document document = parse(response.body(), response.rateLimitResponses());
		List<JobListing> listings = map(document, site);
		NodeList positions = document.getDocumentElement().getElementsByTagName("position");
		String employer = positions.getLength() == 0 ? null : child((Element) positions.item(0), "subcompany");
		return new Fetched(listings, response.rateLimitResponses(), employer == null || employer.isEmpty() ? null : employer);
	}

	/** {@code acme} uses the configured host; {@code acme.jobs.personio.com} (or .de) is used as given. */
	String site(String boardId) {
		String board = JobSourceAdapter.requireSlug(boardId, 120).toLowerCase(Locale.ROOT);
		if (board.matches("[a-z0-9-]+\\.jobs\\.personio\\.(de|com)")) return "https://" + board;
		if (!board.matches("[a-z0-9-]{1,63}")) throw new IllegalArgumentException("A Personio board is a subdomain.");
		return siteTemplate.formatted(board);
	}

	static Document parse(String xml, int rateLimited) {
		try {
			DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
			factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
			factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
			factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
			factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
			factory.setXIncludeAware(false);
			factory.setExpandEntityReferences(false);
			factory.setNamespaceAware(false);
			DocumentBuilder builder = factory.newDocumentBuilder();
			Document document = builder.parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
			if (!"workzag-jobs".equals(document.getDocumentElement().getTagName())) {
				throw new ProviderException("Invalid provider response", rateLimited);
			}
			return document;
		}
		catch (ProviderException exception) {
			throw exception;
		}
		catch (Exception exception) {
			throw new ProviderException("Invalid provider response", rateLimited);
		}
	}

	List<JobListing> map(Document document, String site) {
		List<JobListing> result = new ArrayList<>();
		NodeList positions = document.getDocumentElement().getElementsByTagName("position");
		for (int i = 0; i < positions.getLength(); i++) {
			Element position = (Element) positions.item(i);
			String id = child(position, "id");
			List<String> offices = new ArrayList<>();
			offices.add(child(position, "office"));
			Element additional = first(position, "additionalOffices");
			if (additional != null) {
				NodeList extra = additional.getElementsByTagName("office");
				for (int j = 0; j < extra.getLength(); j++) offices.add(extra.item(j).getTextContent());
			}
			String location = JobSourceAdapter.locations(offices);
			String url = child(position, "applyUrl");
			String own = site + "/job/" + JobSourceAdapter.segment(id);
			if (!url.startsWith(site + "/")) url = own;
			result.add(new JobListing(id, child(position, "name"), location, JobSourceAdapter.workMode(location),
					employmentType(child(position, "employmentType"), child(position, "schedule")), description(position), url,
					own, JobSourceAdapter.date(child(position, "createdAt")), null));
		}
		return result;
	}

	private static String employmentType(String type, String schedule) {
		String kind = type.toLowerCase(Locale.ROOT);
		if (kind.contains("intern") || kind.contains("trainee") || kind.contains("working_student")) return "INTERNSHIP";
		if (kind.contains("freelance")) return "CONTRACT";
		String mapped = JobSourceAdapter.employmentType(schedule);
		if (!"UNKNOWN".equals(mapped)) return mapped;
		return JobSourceAdapter.employmentType(kind);
	}

	/** Each section as a heading and its HTML, in the order the feed gives them. */
	private static String description(Element position) {
		StringBuilder text = new StringBuilder();
		Element sections = first(position, "jobDescriptions");
		if (sections == null) return "";
		NodeList items = sections.getElementsByTagName("jobDescription");
		for (int i = 0; i < items.getLength(); i++) {
			Element item = (Element) items.item(i);
			String name = child(item, "name");
			String value = child(item, "value");
			if (value.isEmpty()) continue;
			if (!name.isEmpty()) text.append("<h3>").append(escape(name)).append("</h3>\n");
			text.append(value).append('\n');
		}
		return text.toString().strip();
	}

	private static Element first(Element parent, String name) {
		for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
			if (node instanceof Element element && element.getTagName().equals(name)) return element;
		}
		return null;
	}

	private static String child(Element parent, String name) {
		Element element = first(parent, name);
		return element == null ? "" : element.getTextContent().strip();
	}

	private static String escape(String value) {
		return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
	}
}
