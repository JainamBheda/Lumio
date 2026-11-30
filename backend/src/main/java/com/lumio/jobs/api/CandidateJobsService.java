package com.lumio.jobs.api;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.lumio.auth.api.AccountIdentityService;
import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;
import com.lumio.jobs.infrastructure.*;
import com.lumio.company.api.CompanyDirectoryService;
import com.lumio.profile.api.CandidateProfileService;
import com.lumio.matching.api.MatchService;
import tools.jackson.databind.JsonNode;

@Service
public class CandidateJobsService {
	private final JobRepository jobs; private final CompanyDirectoryService companies; private final JobSourceRepository sources;
	private final SavedJobRepository saved; private final AccountIdentityService identity; private final CandidateProfileService profiles;
	private final MatchService matching;
	public CandidateJobsService(JobRepository jobs,CompanyDirectoryService companies,JobSourceRepository sources,SavedJobRepository saved,
			AccountIdentityService identity,CandidateProfileService profiles,MatchService matching) { this.jobs=jobs;this.companies=companies;this.sources=sources;this.saved=saved;this.identity=identity;this.profiles=profiles;this.matching=matching; }
	@Transactional(readOnly=true)
	public List<JobResponses.JobCard> search(String email,String query,String location,String employmentType,String workMode) {
		UUID owner=identity.requireUserId(email); var profile=profiles.get(email); JsonNode facts=profiles.getVerifiedResumeFacts(email);
		return deduplicate(jobs.findByStatusOrderByLastVerifiedAtDesc("ACTIVE").stream().filter(job->matches(job,query,location,employmentType,workMode)).toList())
			.stream().map(job->card(job,owner,profile,facts)).toList();
	}
	@Transactional(readOnly=true)
	public JobResponses.JobDetail detail(String email,UUID id) {
		UUID owner=identity.requireUserId(email); JobEntity job=jobs.findById(id).orElseThrow(CandidateJobsService::notFound);
		var profile=profiles.get(email); JsonNode facts=profiles.getVerifiedResumeFacts(email);
		return new JobResponses.JobDetail(card(job,owner,profile,facts),job.description());
	}
	@Transactional
	public void save(String email,UUID jobId) { UUID owner=identity.requireUserId(email); if(jobs.findById(jobId).filter(j->"ACTIVE".equals(j.status())).isEmpty())throw notFound(); if(!saved.existsByIdUserIdAndIdJobId(owner,jobId))saved.save(new SavedJobEntity(owner,jobId)); }
	@Transactional
	public void unsave(String email,UUID jobId) { UUID owner=identity.requireUserId(email); saved.deleteByIdUserIdAndIdJobId(owner,jobId); }
	@Transactional(readOnly=true)
	public List<JobResponses.JobCard> saved(String email) {
		UUID owner=identity.requireUserId(email); var profile=profiles.get(email); JsonNode facts=profiles.getVerifiedResumeFacts(email);
		var active=deduplicate(jobs.findByStatusOrderByLastVerifiedAtDesc("ACTIVE")).stream().collect(java.util.stream.Collectors.toMap(JobEntity::id,j->j));
		return saved.findByIdUserIdOrderByCreatedAtDesc(owner).stream().map(s->active.get(s.jobId()))
			.filter(java.util.Objects::nonNull).map(j->card(j,owner,profile,facts)).toList();
	}
	private JobResponses.JobCard card(JobEntity job,UUID owner,com.lumio.profile.api.CandidateProfileResponses.ProfileResponse p,JsonNode facts) {
		String company=companies.name(job.companyId());
		String source=sources.findById(job.sourceId()).map(s->s.provider().name()).orElse("Unknown source");
		List<String> skills=candidateSkills(facts);var fit=matching.evaluate(new MatchService.MatchRequest(job.title(),job.description(),job.employmentType(),job.workMode(),p.targetRoles(),p.employmentTypes(),p.preferredWorkModes(),skills));
		return new JobResponses.JobCard(job.id(),job.title(),company,job.location(),job.workMode(),job.employmentType(),source,job.sourceUrl(),job.applyUrl(),job.publishedAt(),job.firstSeenAt(),job.lastVerifiedAt(),job.status(),saved.existsByIdUserIdAndIdJobId(owner,job.id()),fit.eligibility(),fit.compatibilityScore(),fit.scoreExplanation(),fit.matchedSkills(),List.of());
	}
	private static List<String> candidateSkills(JsonNode facts) {
		List<String> values=new ArrayList<>(); JsonNode root=facts.path("data");
		JsonNode skills=root.path("skills"); if(skills.isArray())skills.forEach(n->{if(n.isTextual()&&!n.asString().isBlank())values.add(n.asString().strip());});
		JsonNode exp=root.path("experience"); if(exp.isArray())exp.forEach(e->{JsonNode tech=e.path("technologies");if(tech.isArray())tech.forEach(n->{if(n.isTextual()&&!n.asString().isBlank())values.add(n.asString().strip());});});
		return values.stream().distinct().limit(100).toList();
	}
	private static boolean matches(JobEntity j,String q,String loc,String type,String mode) {
		if(q!=null&&!q.isBlank()){String needle=q.toLowerCase(Locale.ROOT); if(!j.title().toLowerCase(Locale.ROOT).contains(needle)&&!j.description().toLowerCase(Locale.ROOT).contains(needle))return false;}
		if(loc!=null&&!loc.isBlank()&&(j.location()==null||!j.location().toLowerCase(Locale.ROOT).contains(loc.toLowerCase(Locale.ROOT))))return false;
		if(type!=null&&!type.isBlank()&&!type.equalsIgnoreCase(j.employmentType()))return false;
		return mode==null||mode.isBlank()||mode.equalsIgnoreCase(j.workMode());
	}
	private List<JobEntity> deduplicate(List<JobEntity> source){var unique=new java.util.LinkedHashMap<String,JobEntity>();
		for(JobEntity job:source){String company=companies.name(job.companyId()).toLowerCase(Locale.ROOT);
			String key=company+"|"+job.title().toLowerCase(Locale.ROOT).replaceAll("\\s+"," ").strip()+"|"+(job.location()==null?"":job.location().toLowerCase(Locale.ROOT).replaceAll("\\s+"," ").strip());unique.putIfAbsent(key,job);}
		return List.copyOf(unique.values());}
	private static ApiException notFound(){return new ApiException(HttpStatus.NOT_FOUND.value(),ErrorCodes.NOT_FOUND,"Job not found","The requested job is unavailable.");}
}
