package com.lumio.ai.api;
import java.util.List;
public interface OutreachDraftProvider {
	Generation generate(String draftType,String candidateName,List<String> confirmedSkills,String jobTitle,String company,String publicDescription);
	record Generation(String content,String provider,String model,String promptVersion,int inputTokens,int outputTokens,java.math.BigDecimal estimatedCost){}
}
