package com.lumio.jobs.infrastructure;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Reads addresses from the Common Crawl URL index (a public CDX server, no key). It asks for the newest crawl, then
 * for captured addresses under one host pattern, one request at a time and several seconds apart: the index asks
 * users not to overload it, and it often answers 503 or 504, which are retried with backoff.
 */
@Component
public class CommonCrawlIndex {

	private static final int MAX_BYTES = 16 * 1024 * 1024;

	private final ProviderClient client;
	private final ObjectMapper mapper;
	private final String indexUrl;
	private final long intervalMillis;

	public CommonCrawlIndex(ProviderClient client, ObjectMapper mapper,
			@Value("${lumio.jobs.board-crawl.index-url:https://index.commoncrawl.org}") String indexUrl,
			@Value("${lumio.jobs.board-crawl.index-interval-ms:5000}") long intervalMillis) {
		this.client = client;
		this.mapper = mapper;
		this.indexUrl = indexUrl.replaceAll("/+$", "");
		this.intervalMillis = Math.max(0, intervalMillis);
	}

	/** One crawl's index: its id (such as CC-MAIN-2026-47) and its CDX endpoint. */
	public record Crawl(String id, String cdxApi) { }

	/** The newest crawls, newest first. Their endpoints must be on the configured index server. */
	public List<Crawl> recent(int count) {
		var response = client.fetchText(URI.create(indexUrl + "/collinfo.json"), "application/json", MAX_BYTES, intervalMillis);
		if (response.status() != 200) throw new ProviderException("HTTP_" + response.status(), response.rateLimitResponses());
		JsonNode list;
		try {
			list = mapper.readTree(response.body());
		}
		catch (RuntimeException exception) {
			throw new ProviderException("Invalid provider response", response.rateLimitResponses());
		}
		if (!list.isArray() || list.isEmpty()) throw new ProviderException("Invalid provider response", 0);
		List<Crawl> crawls = new ArrayList<>();
		for (int i = 0; i < Math.min(count, list.size()); i++) {
			String id = list.get(i).path("id").asString("");
			String api = list.get(i).path("cdx-api").asString("");
			if (!id.matches("[A-Za-z0-9-]{1,40}") || !api.startsWith(indexUrl + "/")) {
				throw new ProviderException("Invalid provider response", 0);
			}
			crawls.add(new Crawl(id, api));
		}
		return crawls;
	}

	/**
	 * Up to {@code limit} captured addresses matching a pattern such as {@code jobs.lever.co/*} or
	 * {@code *.recruitee.com}, from one randomly chosen page of results, so successive runs see different boards.
	 * Only captures the crawler received with status 200 are returned.
	 */
	public List<String> urls(Crawl crawl, String pattern, int limit) {
		String query = "?url=" + JobSourceAdapter.segment(pattern);
		int pages = 1;
		var count = client.fetchText(URI.create(crawl.cdxApi() + query + "&showNumPages=true"), "application/json",
				64 * 1024, intervalMillis);
		if (count.status() == 404) return List.of();
		if (count.status() == 200) {
			try {
				pages = Math.max(1, mapper.readTree(count.body().strip()).path("pages").asInt(1));
			}
			catch (RuntimeException exception) {
				pages = 1;
			}
		}
		int page = pages == 1 ? 0 : ThreadLocalRandom.current().nextInt(pages);
		var response = client.fetchText(URI.create(crawl.cdxApi() + query + "&output=json&fl=url,status&limit="
				+ Math.max(1, limit) + (page == 0 ? "" : "&page=" + page)), "application/json", MAX_BYTES, intervalMillis);
		// The index answers 404 when nothing was captured under the pattern.
		if (response.status() == 404) return List.of();
		if (response.status() != 200) throw new ProviderException("HTTP_" + response.status(), response.rateLimitResponses());
		List<String> urls = new ArrayList<>();
		for (String line : response.body().split("\n")) {
			if (line.isBlank()) continue;
			try {
				JsonNode record = mapper.readTree(line);
				String status = record.path("status").asString("200");
				String url = record.path("url").asString("");
				if (status.equals("200") && !url.isEmpty()) urls.add(url);
			}
			catch (RuntimeException exception) {
				// A malformed line is skipped; the rest of the page is still usable.
			}
		}
		return urls;
	}
}
