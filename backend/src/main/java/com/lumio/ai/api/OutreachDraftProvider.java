package com.lumio.ai.api;
import java.util.List;
public interface OutreachDraftProvider {
	String generate(String draftType,String candidateName,List<String> confirmedSkills,String jobTitle,String company,String publicDescription);
}
