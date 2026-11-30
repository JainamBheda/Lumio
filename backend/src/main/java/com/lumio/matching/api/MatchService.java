package com.lumio.matching.api;
import java.util.List; import java.util.Locale;
import org.springframework.stereotype.Service;

/** Deterministic comparison kept independent from persistence and AI providers. */
@Service
public class MatchService {
	public MatchResult evaluate(MatchRequest request){
		boolean hardMismatch=false; boolean known=false;
		if(!request.preferredEmploymentTypes().isEmpty()&&!"UNKNOWN".equals(request.employmentType())){known=true;hardMismatch=!request.preferredEmploymentTypes().contains(request.employmentType());}
		if(!request.preferredWorkModes().isEmpty()&&!"UNKNOWN".equals(request.workMode())){known=true;hardMismatch|=!request.preferredWorkModes().contains(request.workMode());}
		String title=request.title().toLowerCase(Locale.ROOT);
		boolean roleMatch=request.targetRoles().stream().anyMatch(role->title.contains(role.toLowerCase(Locale.ROOT))||role.toLowerCase(Locale.ROOT).contains(title));
		List<String> matched=request.confirmedSkills().stream().filter(skill->request.description().toLowerCase(Locale.ROOT).contains(skill.toLowerCase(Locale.ROOT))).distinct().limit(30).toList();
		int evidence=(!request.targetRoles().isEmpty()?40:0)+(!request.confirmedSkills().isEmpty()?60:0);
		int earned=(!request.targetRoles().isEmpty()&&roleMatch?40:0)+(!request.confirmedSkills().isEmpty()?60*matched.size()/request.confirmedSkills().size():0);
		int score=evidence==0?0:earned*100/evidence;
		String eligibility=hardMismatch?"NOT_ELIGIBLE":known?"POTENTIALLY_ELIGIBLE":"INSUFFICIENT_DATA";
		return new MatchResult(eligibility,hardMismatch?0:score,matched,request.confirmedSkills().isEmpty()?"No confirmed resume skills are available.":"Score reflects role-title overlap and confirmed skills mentioned in the source description; it is not a selection prediction.");
	}
	public record MatchRequest(String title,String description,String employmentType,String workMode,List<String> targetRoles,List<String> preferredEmploymentTypes,List<String> preferredWorkModes,List<String> confirmedSkills) { }
	public record MatchResult(String eligibility,int compatibilityScore,List<String> matchedSkills,String scoreExplanation) { }
}
