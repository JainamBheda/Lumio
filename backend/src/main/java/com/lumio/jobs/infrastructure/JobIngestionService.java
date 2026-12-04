package com.lumio.jobs.infrastructure;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.lumio.jobs.domain.JobListing;
import com.lumio.jobs.domain.JobNormalizationService;
import com.lumio.jobs.domain.JobNormalizationService.NormalizedJob;
import com.lumio.jobs.domain.JobSourceType;
import com.lumio.company.api.CompanyDirectoryService;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Syncs only explicitly configured and terms-reviewed public ATS boards. */
@Service
public class JobIngestionService {
	private static final Logger log=LoggerFactory.getLogger(JobIngestionService.class);
	private final String configuredSources;
	private final String greenhouseUrl; private final String leverUrl; private final String ashbyUrl;
	private final CompanyDirectoryService companies; private final JobSourceRepository sources; private final JobRepository jobs;
	private final JobSourceReferenceRepository references; private final JobNormalizationService normalization;
	private final JobDeduplicationService deduplication;
	private final ObjectMapper mapper; private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
	public JobIngestionService(@Value("${lumio.jobs.sources:}") String configuredSources, CompanyDirectoryService companies,
			JobSourceRepository sources, JobRepository jobs, JobSourceReferenceRepository references,
			JobNormalizationService normalization, JobDeduplicationService deduplication, ObjectMapper mapper,
			@Value("${lumio.jobs.greenhouse-url:https://boards-api.greenhouse.io}") String greenhouseUrl,
			@Value("${lumio.jobs.lever-url:https://api.lever.co}") String leverUrl,
			@Value("${lumio.jobs.ashby-url:https://api.ashbyhq.com}") String ashbyUrl) {
		this.greenhouseUrl=greenhouseUrl; this.leverUrl=leverUrl; this.ashbyUrl=ashbyUrl;
		this.configuredSources=configuredSources; this.companies=companies; this.sources=sources; this.jobs=jobs;
		this.references=references; this.normalization=normalization; this.deduplication=deduplication; this.mapper=mapper;
	}
	public void scheduledSync() { syncConfigured(); }
	public void syncConfigured() {
		for (String item: configuredSources.split(";")) {
			String[] fields=item.strip().split("\\|",4);
			if (fields.length!=4 || !"true".equalsIgnoreCase(fields[3].strip())) continue;
			try { JobSourceType type=JobSourceType.valueOf(fields[0].strip().toUpperCase(Locale.ROOT));if(type==JobSourceType.USER_SUBMITTED)continue;configureAndSync(type, fields[1].strip(), fields[2].strip()); }
			catch (Exception exception) { log.warn("Job source configuration rejected (type={})", fields[0].strip()); }
		}
	}
	@Transactional public SyncResult syncSource(UUID id){JobSourceEntity source=sources.findById(id).orElseThrow();if(!source.enabled()||!source.termsReviewed()||source.provider()==JobSourceType.USER_SUBMITTED)return SyncResult.empty(false,null);return configureAndSync(source.provider(),source.boardId(),companies.name(source.companyId()));}
	@Transactional public void registerSource(JobSourceType type,String boardId,String companyName) {
		if(boardId.isBlank()||companyName.isBlank()||boardId.length()>180||companyName.length()>200)return;
		var company=companies.getOrCreate(companyName);
		sources.findByProviderAndBoardId(type,boardId).orElseGet(()->sources.save(new JobSourceEntity(UUID.randomUUID(),company.id(),type,boardId,true)));
	}
	@Transactional
	public SyncResult configureAndSync(JobSourceType type, String boardId, String companyName) {
		if (boardId.isBlank() || companyName.isBlank() || boardId.length()>180 || companyName.length()>200) return SyncResult.empty(true,"Invalid source configuration");
		var company=companies.getOrCreate(companyName);
		JobSourceEntity source=sources.findByProviderAndBoardId(type, boardId).orElseGet(() -> sources.save(new JobSourceEntity(UUID.randomUUID(), company.id(), type, boardId, true)));
		int[] counts=new int[5];
		try {
			List<JobListing> listings=fetch(type, boardId); counts[0]=listings.size(); Instant now=Instant.now(); Set<String> seen=new HashSet<>();
			for (JobListing listing:listings) {
				if (listing.externalId()==null || listing.externalId().isBlank() || listing.title()==null || listing.title().isBlank() || !safeUrl(listing.applyUrl())) { counts[4]++; continue; }
				counts[1]++;
				String externalId=clean(listing.externalId(),240); seen.add(externalId);
				String title=clean(listing.title(),240), location=clean(listing.location(),240);
				String description=normalization.normalizeDescription(clean(listing.description(),100000));
				String originalUrl=safeUrl(listing.sourceUrl())?listing.sourceUrl():listing.applyUrl();
				NormalizedJob normalized=normalization.normalize(title,companyName,location,description,listing.applyUrl());
				JobDeduplicationService.Decision decision=deduplication.decide(source.id(),externalId,normalized);
				log.info("Job deduplication decision (provider={}, action={}, evidence={})",type,decision.action(),decision.evidence());
				JobEntity canonical;
				if (decision.action()==JobDeduplicationService.Action.CREATE || decision.action()==JobDeduplicationService.Action.NEEDS_REVIEW) {
					counts[2]++;
					String dedupStatus=decision.action()==JobDeduplicationService.Action.NEEDS_REVIEW?"NEEDS_REVIEW":"CONFIRMED";
					canonical=jobs.save(new JobEntity(UUID.randomUUID(),company.id(),source.id(),externalId,title,location,
						clean(listing.workMode(),24),clean(listing.employmentType(),32),description,listing.applyUrl(),originalUrl,
						listing.publishedAt(),now,normalized,dedupStatus));
					if (decision.action()==JobDeduplicationService.Action.NEEDS_REVIEW)
						log.info("Job listing stored for review (provider={}, reason={})",type,decision.evidence());
				} else {
					canonical=jobs.findById(decision.canonicalJobId()).orElseThrow();
					if (canonical.sourceId().equals(source.id()) && canonical.externalId().equals(externalId))
						{ canonical.refresh(title,location,clean(listing.workMode(),24),clean(listing.employmentType(),32),description,
							listing.applyUrl(),originalUrl,listing.publishedAt(),now,normalized);
						counts[3]++; }
					else { canonical.markVerified(now); counts[4]++; }
				}
				JobSourceReferenceEntity reference=references.findBySourceIdAndExternalId(source.id(),externalId).orElse(null);
				if(reference==null) references.save(new JobSourceReferenceEntity(UUID.randomUUID(),canonical.id(),source.id(),externalId,
					originalUrl,normalized.canonicalUrl(),listing.publishedAt(),now));
				else reference.refresh(normalized.canonicalUrl(),listing.publishedAt(),now);
			}
			for (JobSourceReferenceEntity reference:references.findBySourceIdAndStatus(source.id(),"ACTIVE")) {
				if (!seen.contains(reference.externalId())) {
					reference.close();
					if (references.countByJobIdAndStatus(reference.jobId(),"ACTIVE")==0)
						jobs.findById(reference.jobId()).ifPresent(JobEntity::close);
				}
			}
			source.synced(now);
			return new SyncResult(counts[0],counts[1],counts[2],counts[3],counts[4],0,false,null);
		} catch (Exception exception) {
			source.failed(exception.getMessage()==null?exception.getClass().getSimpleName():exception.getMessage());
			log.warn("Configured job source sync failed (provider={}, failure={})", type, exception.getClass().getSimpleName());
			return new SyncResult(counts[0],counts[1],counts[2],counts[3],counts[4],1,true,source.lastError());
		}
	}
	public record SyncResult(int discovered,int processed,int created,int updated,int skipped,int failed,boolean hasFailure,String error) {
		static SyncResult empty(boolean failed,String error) { return new SyncResult(0,0,0,0,0,failed?1:0,failed,error); }
	}
	private List<JobListing> fetch(JobSourceType type,String board) throws Exception {
		String base=switch(type) {
			case GREENHOUSE -> greenhouseUrl+"/v1/boards/"+segment(board)+"/jobs?content=true";
			case LEVER -> leverUrl+"/v0/postings/"+segment(board)+"?mode=json";
			case ASHBY -> ashbyUrl+"/posting-api/job-board/"+segment(board)+"?includeCompensation=false";
			case USER_SUBMITTED -> throw new IllegalArgumentException("User submitted listings are never fetched.");
		};
		HttpRequest request=HttpRequest.newBuilder(URI.create(base)).timeout(Duration.ofSeconds(20)).header("Accept","application/json").header("User-Agent","LumioJobDiscovery/1.0").GET().build();
		HttpResponse<String> response=http.send(request,HttpResponse.BodyHandlers.ofString());
		if(response.statusCode()<200 || response.statusCode()>=300) throw new IllegalStateException("HTTP_"+response.statusCode());
		JsonNode root=mapper.readTree(response.body()); JsonNode rows=type==JobSourceType.GREENHOUSE?root.path("jobs"):type==JobSourceType.ASHBY?root.path("jobs"):root;
		// An unreadable payload is not evidence that every listing closed.
		if(!rows.isArray()) throw new IllegalStateException("Invalid provider response");
		List<JobListing> result=new ArrayList<>();
		for(JsonNode row:rows) {
			String id=text(row,"id"); String title=text(row,type==JobSourceType.LEVER?"text":"title");
			String loc=type==JobSourceType.GREENHOUSE?row.path("location").path("name").asString(""):type==JobSourceType.LEVER?row.path("categories").path("location").asString(""):text(row,"location");
			String url=text(row,type==JobSourceType.GREENHOUSE?"absolute_url":type==JobSourceType.LEVER?"hostedUrl":"jobUrl");
			String description=type==JobSourceType.GREENHOUSE?html(text(row,"content")):type==JobSourceType.LEVER?text(row,"descriptionPlain"):html(text(row,"descriptionHtml"));
			String employment=type==JobSourceType.GREENHOUSE?row.path("metadata").path("employment_type").asString(""):type==JobSourceType.LEVER?row.path("categories").path("commitment").asString(""):text(row,"employmentType");
			String work=type==JobSourceType.ASHBY?text(row,"workplaceType"):"UNKNOWN";
			String published=type==JobSourceType.GREENHOUSE?text(row,"updated_at"):type==JobSourceType.LEVER?row.path("createdAt").isNumber()?Instant.ofEpochMilli(row.path("createdAt").asLong()).toString():"":text(row,"publishedAt");
			Instant at=null; try { if(!published.isBlank()) at=Instant.parse(published); } catch(Exception ignored) { }
			result.add(new JobListing(id,title,loc,normalizeWork(work),normalizeEmployment(employment),description,url,url,at));
		}
		return result;
	}
	private static String text(JsonNode node,String name) { JsonNode value=node.path(name); return value.isMissingNode()||value.isNull()?"":value.asString(""); }
	private String html(String value) { return normalization.normalizeDescription(value); }
	private static String normalizeWork(String value) { String v=value.toUpperCase(Locale.ROOT); return v.contains("REMOTE")?"REMOTE":v.contains("HYBRID")?"HYBRID":v.contains("ONSITE")||v.contains("ON_SITE")?"ONSITE":"UNKNOWN"; }
	private static String normalizeEmployment(String value) { String v=value.toUpperCase(Locale.ROOT); return v.contains("INTERN")?"INTERNSHIP":v.contains("FULL")?"FULL_TIME":v.contains("CONTRACT")?"CONTRACT":v.contains("PART")?"PART_TIME":v.isBlank()?"UNKNOWN":"OTHER"; }
	private static String segment(String value) { return java.net.URLEncoder.encode(value,java.nio.charset.StandardCharsets.UTF_8); }
	private static boolean safeUrl(String value) { return value!=null && (value.startsWith("https://")||value.startsWith("http://")) && value.length()<2048; }
	private static String clean(String value,int limit) { if(value==null)return ""; String s=value.strip(); return s.length()>limit?s.substring(0,limit):s; }
}
