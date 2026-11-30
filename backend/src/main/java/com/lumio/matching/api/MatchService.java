package com.lumio.matching.api;
import java.util.List; import java.util.Locale; import java.util.ArrayList;
import org.springframework.stereotype.Service;

/** Deterministic comparison kept independent from persistence and AI providers. */
@Service
public class MatchService {
	public MatchResult evaluate(MatchRequest request){
		boolean hardMismatch=false; boolean known=false;var reasons=new ArrayList<String>();
		if(!request.preferredEmploymentTypes().isEmpty()&& !"UNKNOWN".equals(request.employmentType())){known=true;if(!request.preferredEmploymentTypes().contains(request.employmentType())){hardMismatch=true;reasons.add("Employment type does not match your preferences.");}}
		if(!request.preferredWorkModes().isEmpty()&& !"UNKNOWN".equals(request.workMode())){known=true;if(!request.preferredWorkModes().contains(request.workMode())){hardMismatch=true;reasons.add("Work mode does not match your preferences.");}}
		Integer candidateMax=experienceMax(request.experienceBand());Integer required=request.requiredExperienceYears();
		if(candidateMax!=null&&required!=null){known=true;if(candidateMax<required){hardMismatch=true;reasons.add("The listing asks for at least "+required+" years of experience.");}}
		if(request.graduationYear()!=null){var batch=graduationBatch(request.description(),request.graduationYear());if(batch==Boolean.FALSE){known=true;hardMismatch=true;reasons.add("The listed graduation-year requirement does not include your graduation year.");}else if(batch==Boolean.TRUE)known=true;}
		String title=request.title().toLowerCase(Locale.ROOT);
		boolean roleMatch=request.targetRoles().stream().anyMatch(role->title.contains(role.toLowerCase(Locale.ROOT))||role.toLowerCase(Locale.ROOT).contains(title));
		List<String> matched=request.confirmedSkills().stream().filter(skill->request.description().toLowerCase(Locale.ROOT).contains(skill.toLowerCase(Locale.ROOT))).distinct().limit(30).toList();
		int evidence=(!request.targetRoles().isEmpty()?40:0)+(!request.confirmedSkills().isEmpty()?60:0);
		int earned=(!request.targetRoles().isEmpty()&&roleMatch?40:0)+(!request.confirmedSkills().isEmpty()?60*matched.size()/request.confirmedSkills().size():0);
		int score=evidence==0?0:earned*100/evidence;List<String> missing=request.confirmedSkills().stream().filter(skill->!matched.contains(skill)).distinct().limit(30).toList();
		String eligibility=hardMismatch?"NOT_ELIGIBLE":known?"ELIGIBLE":"INSUFFICIENT_DATA";
		String explanation=!reasons.isEmpty()?String.join(" ",reasons):request.confirmedSkills().isEmpty()?"No confirmed resume skills are available.":"Score reflects role-title overlap and confirmed skills mentioned in the source description; it is not a selection prediction.";
		return new MatchResult(eligibility,hardMismatch?0:score,matched,missing,explanation);
	}
	private static Integer experienceMax(String band){if(band==null)return null;return switch(band){case "ENTRY"->1;case "EARLY_CAREER"->3;case "MID_CAREER"->7;case "SENIOR"->50;default->null;};}
	private static Boolean graduationBatch(String description,int year){String text=description.toLowerCase(Locale.ROOT);var patterns=List.of(java.util.regex.Pattern.compile("(?:batch(?: of)?|class of|graduates?(?: in)?|graduating(?: in)?|graduation(?: year)?(?: of)?)\\s*(20\\d{2})(?:\\s*(?:-|–|to)\\s*(20\\d{2}))?"),java.util.regex.Pattern.compile("\\b(20\\d{2})(?:\\s*(?:-|–|to)\\s*(20\\d{2}))?\\s*(?:batch|graduates?)\\b"));boolean saw=false;for(var pattern:patterns){var m=pattern.matcher(text);while(m.find()){saw=true;int min=Integer.parseInt(m.group(1)),max=m.group(2)==null?min:Integer.parseInt(m.group(2));if(year>=min&&year<=max)return true;}}return saw?false:null;}
	public record MatchRequest(String title,String description,String employmentType,String workMode,List<String> targetRoles,List<String> preferredEmploymentTypes,List<String> preferredWorkModes,List<String> confirmedSkills,String experienceBand,Integer graduationYear,Integer requiredExperienceYears) { }
	public record MatchResult(String eligibility,int compatibilityScore,List<String> matchedSkills,List<String> missingSkills,String scoreExplanation) { }
}
