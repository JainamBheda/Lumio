package com.lumio.jobs.api;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.lumio.auth.api.AccountIdentityService;
import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;
import com.lumio.common.matching.CandidateFacts;
import com.lumio.profile.api.CandidateProfileResponses.ProfileResponse;
import com.lumio.jobs.infrastructure.*;
import com.lumio.company.api.CompanyDirectoryService;
import com.lumio.profile.api.CandidateProfileService;
import com.lumio.matching.api.MatchService;
import com.lumio.jobs.analysis.JobDescriptionAnalysisService;
import com.lumio.jobs.domain.JobNormalizationService;
import tools.jackson.databind.JsonNode;

@Service
public class CandidateJobsService {
	private final JobRepository jobs; private final CompanyDirectoryService companies; private final JobSourceRepository sources;
	private final JobSourceReferenceRepository sourceReferences;
	private final SavedJobRepository saved; private final AccountIdentityService identity; private final CandidateProfileService profiles;
	private final MatchService matching;
	private final JobDescriptionAnalysisService analysis;
	private final JobNormalizationService normalization;
	public CandidateJobsService(JobRepository jobs,CompanyDirectoryService companies,JobSourceRepository sources,SavedJobRepository saved,
			AccountIdentityService identity,CandidateProfileService profiles,MatchService matching,JobDescriptionAnalysisService analysis,
			JobNormalizationService normalization, JobSourceReferenceRepository sourceReferences) { this.jobs=jobs;this.companies=companies;this.sources=sources;this.saved=saved;this.identity=identity;this.profiles=profiles;this.matching=matching;this.analysis=analysis;this.normalization=normalization;this.sourceReferences=sourceReferences; }
	@Transactional(readOnly=true)
	public List<JobResponses.JobCard> search(String email,String query,String location,String employmentType,String workMode) {
		UUID owner=identity.requireUserId(email); var profile=profiles.get(email); JsonNode facts=profiles.getVerifiedResumeFacts(email);
		return jobs.findVisibleByStatusOrderByLastVerifiedAtDesc("ACTIVE", owner).stream().filter(job->matches(job,query,location,employmentType,workMode))
			.map(job->card(job,owner,profile,facts)).toList();
	}
	@Transactional(readOnly=true)
	public JobResponses.JobDetail detail(String email,UUID id) {
		UUID owner=identity.requireUserId(email); JobEntity job=jobs.findVisibleById(id, owner).orElseThrow(CandidateJobsService::notFound);
		var profile=profiles.get(email); JsonNode facts=profiles.getVerifiedResumeFacts(email);
		return new JobResponses.JobDetail(card(job,owner,profile,facts),job.description(),job.compensation());
	}
	@Transactional(readOnly=true)
	public JobDescriptionAnalysisService.Analysis analyze(String email,UUID id){UUID owner=identity.requireUserId(email);JobEntity job=jobs.findVisibleById(id,owner).orElseThrow(CandidateJobsService::notFound);return analysis.analyze(job.title(),job.location(),job.employmentType(),job.description());}
	@Transactional
	public void save(String email,UUID jobId) { UUID owner=identity.requireUserId(email); if(jobs.findVisibleById(jobId,owner).filter(j->"ACTIVE".equals(j.status())).isEmpty())throw notFound(); if(!saved.existsByIdUserIdAndIdJobId(owner,jobId))saved.save(new SavedJobEntity(owner,jobId)); }
	@Transactional
	public void unsave(String email,UUID jobId) { UUID owner=identity.requireUserId(email); saved.deleteByIdUserIdAndIdJobId(owner,jobId); }
	@Transactional(readOnly=true)
	public List<JobResponses.JobCard> saved(String email) {
		UUID owner=identity.requireUserId(email); var profile=profiles.get(email); JsonNode facts=profiles.getVerifiedResumeFacts(email);
		var active=jobs.findVisibleByStatusOrderByLastVerifiedAtDesc("ACTIVE",owner).stream().collect(java.util.stream.Collectors.toMap(JobEntity::id,j->j));
		return saved.findByIdUserIdOrderByCreatedAtDesc(owner).stream().map(s->active.get(s.jobId()))
			.filter(java.util.Objects::nonNull).map(j->card(j,owner,profile,facts)).toList();
	}
	@Transactional
	public JobResponses.JobCard importJob(String email, JobImportRequest request) {
		UUID owner=identity.requireUserId(email);
		if(!safePublicUrl(request.url())) throw invalidImport();
		String title=required(request.title(),200), companyName=required(request.company(),180);
		String location=optional(request.location(),200), description=optional(request.description(),12000);
		if(description==null) description="";
		String type=enumValue(request.employmentType(),List.of("FULL_TIME","PART_TIME","CONTRACT","INTERNSHIP","OTHER","UNKNOWN"));
		String mode=enumValue(request.workMode(),List.of("ONSITE","HYBRID","REMOTE","UNKNOWN"));
		var company=companies.getOrCreate(companyName); UUID sourceId=UUID.randomUUID();
		String sourceBoard=owner+"-"+UUID.randomUUID();
		JobSourceEntity source=sources.save(new JobSourceEntity(sourceId,company.id(),owner,sourceBoard));
		java.time.Instant now=java.time.Instant.now();
		var normalized=normalization.normalize(title,companyName,location,description,request.url());
		String externalId="user-"+UUID.randomUUID();
		JobEntity job=jobs.save(new JobEntity(UUID.randomUUID(),company.id(),source.id(),owner,
			externalId,title,location,mode,type,description,request.url().strip(),request.url().strip(),null,now,normalized,"CONFIRMED"));
		sourceReferences.save(new JobSourceReferenceEntity(UUID.randomUUID(),job.id(),source.id(),externalId,
			request.url().strip(),normalized.canonicalUrl(),null,now));
		return card(job,owner,profiles.get(email),profiles.getVerifiedResumeFacts(email));
	}
	private static String required(String value,int max){if(value==null||value.isBlank()||value.strip().length()>max)throw invalidImport();return value.strip();}
	private static String optional(String value,int max){if(value==null||value.isBlank())return null;if(value.strip().length()>max)throw invalidImport();return value.strip();}
	private static String enumValue(String value,List<String> allowed){String normalized=value==null?"UNKNOWN":value.strip().toUpperCase(Locale.ROOT);if(!allowed.contains(normalized))throw invalidImport();return normalized;}
	private static boolean safePublicUrl(String value){try{URI uri=URI.create(value.strip());String host=uri.getHost();
		if(!("https".equalsIgnoreCase(uri.getScheme())||"http".equalsIgnoreCase(uri.getScheme()))||host==null||host.isBlank()||uri.getUserInfo()!=null)return false;
		String normalized=host.toLowerCase(Locale.ROOT);if(normalized.equals("localhost")||normalized.endsWith(".local")||normalized.endsWith(".internal"))return false;
		if(normalized.matches("[0-9.]+")||normalized.contains(":")){java.net.InetAddress address=java.net.InetAddress.getByName(normalized);return !address.isAnyLocalAddress()&&!address.isLoopbackAddress()&&!address.isLinkLocalAddress()&&!address.isSiteLocalAddress();}
		return true;
	}catch(Exception ignored){return false;}}
	private JobResponses.JobCard card(JobEntity job, UUID owner, ProfileResponse profile, JsonNode facts) {
		String company = companies.name(job.companyId());
		String source = sources.findById(job.sourceId()).map(s -> s.provider().name()).orElse("Unknown source");
		var requirements = analysis.analyze(job.title(), job.location(), job.employmentType(), job.description())
				.requirements(job.title(), job.location(), job.workMode(), job.employmentType(), job.description());
		var fit = matching.evaluate(requirements, candidateFacts(profile, facts));
		return new JobResponses.JobCard(job.id(), job.title(), company, job.location(), job.workMode(),
				job.employmentType(), source, job.sourceUrl(), job.applyUrl(), job.publishedAt(), job.firstSeenAt(),
				job.lastVerifiedAt(), job.status(), saved.existsByIdUserIdAndIdJobId(owner, job.id()), fit.eligibility(),
				fit.score(), fit.explanation(), fit.matchedSkills(), fit.missingSkills(), fit.eligibilityChecks(),
				fit.preferenceChecks(), fit.scoreBreakdown(), fit.missingData(), fit.skillEvidence(), fit.scoreVersion());
	}

	/** Only the profile the candidate typed and the resume facts they confirmed take part in matching. */
	private static CandidateFacts candidateFacts(ProfileResponse profile, JsonNode facts) {
		JsonNode data = facts.path("data");
		List<String> applied = new ArrayList<>();
		data.path("experience").forEach(entry -> addText(applied, entry.path("technologies")));
		data.path("projects").forEach(entry -> addText(applied, entry.path("technologies")));
		List<String> listed = new ArrayList<>();
		addText(listed, data.path("skills"));
		boolean hasExperience = !data.path("experience").isEmpty() || !data.path("projects").isEmpty();
		return new CandidateFacts(profile.graduationYear(), profile.degree(), profile.fieldOfStudy(),
				profile.experienceBand(), profile.location(), profile.targetRoles(), profile.employmentTypes(),
				profile.preferredWorkModes(), listed.stream().distinct().limit(100).toList(),
				applied.stream().distinct().limit(100).toList(), hasExperience);
	}

	private static void addText(List<String> into, JsonNode array) {
		array.forEach(node -> {
			if (node.isTextual() && !node.asString().isBlank()) into.add(node.asString().strip());
		});
	}

	private static boolean matches(JobEntity j,String q,String loc,String type,String mode) {
		if(q!=null&&!q.isBlank()){String needle=q.toLowerCase(Locale.ROOT); if(!j.title().toLowerCase(Locale.ROOT).contains(needle)&&!j.description().toLowerCase(Locale.ROOT).contains(needle))return false;}
		if(loc!=null&&!loc.isBlank()&&(j.location()==null||!j.location().toLowerCase(Locale.ROOT).contains(loc.toLowerCase(Locale.ROOT))))return false;
		if(type!=null&&!type.isBlank()&&!type.equalsIgnoreCase(j.employmentType()))return false;
		return mode==null||mode.isBlank()||mode.equalsIgnoreCase(j.workMode());
	}
	private static ApiException notFound(){return new ApiException(HttpStatus.NOT_FOUND.value(),ErrorCodes.NOT_FOUND,"Job not found","The requested job is unavailable.");}
	private static ApiException invalidImport(){return new ApiException(400,ErrorCodes.VALIDATION_FAILED,"Invalid job details","Enter a valid public job URL and review the required listing details.");}
	public record JobImportRequest(String url,String title,String company,String location,String employmentType,String workMode,String description) { }
}
