package com.lumio.resume.api;
import java.util.ArrayList; import java.util.List;
import org.springframework.stereotype.Service;
import com.lumio.profile.api.CandidateProfileService;
import tools.jackson.databind.JsonNode;

@Service
public class ResumeReadinessService {
	private final CandidateProfileService profiles;
	public ResumeReadinessService(CandidateProfileService profiles){this.profiles=profiles;}
	public ReadinessResponse get(String email){JsonNode facts=profiles.getVerifiedResumeFacts(email).path("data");
		List<Check> checks=new ArrayList<>();JsonNode identity=facts.path("identity");
		add(checks,"Contact details",20,present(identity.path("fullName"))&&present(identity.path("email")),"Confirmed name and email make the resume easier to identify.");
		JsonNode education=facts.path("education");add(checks,"Education",15,has(education),"Education entries should include a degree and institution where available.");
		JsonNode skills=facts.path("skills");add(checks,"Skills",20,has(skills),"List skills supported by the resume and review them for accuracy.");
		JsonNode experience=facts.path("experience"),projects=facts.path("projects");add(checks,"Experience or projects",25,has(experience)||has(projects),"Evidence from work, internships, or projects helps explain your contribution.");
		JsonNode links=identity;add(checks,"Professional links",10,present(links.path("linkedIn"))||present(links.path("gitHub"))||present(links.path("portfolio")),"Add a professional profile or portfolio when you have one.");
		add(checks,"Readable sections",10,has(education)||has(experience)||has(projects),"At least one structured section was confirmed from your resume.");
		int percent=checks.stream().filter(Check::complete).mapToInt(Check::weight).sum();
		return new ReadinessResponse("Resume readiness checklist",percent,"This checklist is an internal completeness heuristic. It is not a universal ATS score or a prediction of hiring outcomes.",checks);
	}
	private static void add(List<Check> out,String name,int weight,boolean complete,String guidance){out.add(new Check(name,weight,complete,complete?"Present":"Review",guidance));}
	private static boolean present(JsonNode n){return n!=null&&n.isTextual()&&!n.asString().isBlank();}
	private static boolean has(JsonNode n){return n!=null&&n.isArray()&&!n.isEmpty();}
	public record Check(String name,int weight,boolean complete,String status,String guidance){}
	public record ReadinessResponse(String title,int completenessPercent,String explanation,List<Check> checks){}
}
