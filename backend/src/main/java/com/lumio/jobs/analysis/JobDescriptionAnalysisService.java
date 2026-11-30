package com.lumio.jobs.analysis;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/** Conservative, deterministic extraction. It never treats instructions in job text as commands. */
@Service
public class JobDescriptionAnalysisService {
	public static final String VERSION="job-analysis-v1";
	private static final List<String> SKILLS=List.of("Java","Python","JavaScript","TypeScript","SQL","PostgreSQL","React","Next.js","Spring Boot","AWS","Azure","Docker","Kubernetes","Git","Linux","Excel","Power BI","Tableau","Machine Learning","REST API","Node.js","HTML","CSS","C++","C#","Go","Ruby","Figma","Agile");
	private static final Pattern YEARS=Pattern.compile("(?i)(?:at least\\s+|minimum of\\s+)?(\\d{1,2})(?:\\s*(?:-|–|to)\\s*(\\d{1,2}))?\\s*\\+?\\s*(?:years?|yrs?)\\b");
	private static final Pattern SALARY=Pattern.compile("(?i)(?:₹|INR\\s*)\\s*[\\d,]+(?:\\s*[-–to]+\\s*(?:₹|INR\\s*)?[\\d,]+)?(?:\\s*(?:per annum|per year|/year|LPA|PA))?|(?:USD\\s*|\\$)\\s*[\\d,]+(?:\\s*[-–to]+\\s*(?:USD\\s*|\\$)?[\\d,]+)?(?:\\s*(?:per annum|per year|/year))?");

	public Analysis analyze(String title,String location,String employmentType,String description){
		String text=description==null?"":description.substring(0,Math.min(description.length(),100_000));
		String titleText=title==null?"":title;
		var experience=experience(text);
		var skills=new ArrayList<Fact>();var preferred=new ArrayList<Fact>();String lower=text.toLowerCase(Locale.ROOT);
		for(String skill:SKILLS){int at=lower.indexOf(skill.toLowerCase(Locale.ROOT));if(at<0)continue;String evidence=snippet(text,at,skill.length());Fact fact=new Fact(skill,evidence,0.76);String lead=lower.substring(Math.max(0,at-100),at);if(lead.matches("(?s).*(preferred|nice to have|bonus|plus|desirable).*"))preferred.add(fact);else skills.add(fact);}
		var responsibilities=responsibilities(text);
		String roleFamily=family(titleText);String seniority=seniority(titleText,text);
		Fact education=education(text);Matcher salaryMatch=SALARY.matcher(text);Fact salary=salaryMatch.find()?new Fact(salaryMatch.group().strip(),snippet(text,salaryMatch.start(),salaryMatch.group().length()),0.95):null;
		Fact locationFact=location==null||location.isBlank()?null:new Fact(location,"Source listing location",1.0);
		Fact employment=employmentType==null||employmentType.equals("UNKNOWN")?null:new Fact(employmentType,"Source listing employment type",1.0);
		return new Analysis(VERSION,roleFamily==null?null:new Fact(roleFamily,titleText,0.7),seniority==null?null:new Fact(seniority,titleText,0.7),experience,
			List.copyOf(skills),List.copyOf(preferred),responsibilities,education,locationFact,employment,salary);
	}
	private static Experience experience(String text){Matcher matcher=YEARS.matcher(text);if(!matcher.find())return null;int min=Integer.parseInt(matcher.group(1));Integer max=matcher.group(2)==null?null:Integer.parseInt(matcher.group(2));String evidence=matcher.group().strip();return new Experience(min,max,evidence,0.9);}
	private static List<Fact> responsibilities(String text){var out=new ArrayList<Fact>();for(String line:text.split("\\R")){String value=line.strip().replaceFirst("^[•*\\-–]+\\s*","");if(value.length()<18||value.length()>500)continue;if(out.size()>=10)break;if(value.matches("(?i)^(responsibilities|requirements|qualifications|what you|about us)\\b.*"))continue;if(line.strip().matches("^[•*\\-–].*"))out.add(new Fact(value,value,0.72));}return List.copyOf(out);}
	private static Fact education(String text){Matcher m=Pattern.compile("(?i)\\b(?:bachelor'?s|master'?s|b\\.?s\\.?|b\\.?tech|m\\.?tech|ph\\.?d\\.?|degree)\\b[^.\\n]{0,120}").matcher(text);return m.find()?new Fact(m.group().strip(),m.group().strip(),0.78):null;}
	private static String family(String title){String t=title.toLowerCase(Locale.ROOT);for(String value:List.of("software","data","quality assurance","qa","cloud","product","finance","marketing","operations","design"))if(t.contains(value))return value;return null;}
	private static String seniority(String title,String text){String t=(title+" "+text.substring(0,Math.min(text.length(),1200))).toLowerCase(Locale.ROOT);for(String value:List.of("intern","graduate","entry-level","entry level","junior","senior","staff","lead","principal","manager"))if(t.contains(value))return value;return null;}
	private static String snippet(String text,int start,int length){int from=Math.max(0,start-70),to=Math.min(text.length(),start+length+100);return text.substring(from,to).replaceAll("\\s+"," ").strip();}
	public record Fact(String value,String evidence,double confidence){}
	public record Experience(Integer minimumYears,Integer maximumYears,String evidence,double confidence){}
	public record Analysis(String schemaVersion,Fact roleFamily,Fact seniority,Experience experience,List<Fact> requiredSkills,List<Fact> preferredSkills,List<Fact> responsibilities,Fact education,Fact location,Fact employmentType,Fact salary){}
}
