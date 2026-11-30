package com.lumio.resume.api;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import org.junit.jupiter.api.Test;
import com.lumio.profile.api.CandidateProfileService;
import tools.jackson.databind.json.JsonMapper;
class ResumeReadinessServiceTest {
	@Test void scoresOnlyConfirmedResumeSectionsAndExplainsItsLimits(){
		var profiles=mock(CandidateProfileService.class);var mapper=new JsonMapper();
		when(profiles.getVerifiedResumeFacts("candidate@example.com")).thenReturn(mapper.readTree("""
			{"data":{"identity":{"fullName":"Asha","email":"asha@example.com","gitHub":"https://github.com/asha"},
			"education":[{"degree":"BSc"}],"skills":["Java"],"experience":[],"projects":[]}}
			"""));
		var response=new ResumeReadinessService(profiles).get("candidate@example.com");
		assertThat(response.completenessPercent()).isEqualTo(75);
		assertThat(response.explanation()).contains("not a universal ATS score");
		assertThat(response.checks()).filteredOn(ResumeReadinessService.Check::complete).extracting(ResumeReadinessService.Check::name)
			.containsExactly("Contact details","Education","Skills","Professional links","Readable sections");
	}
	@Test void noConfirmedFactsProducesAnHonestEmptyChecklist(){
		var profiles=mock(CandidateProfileService.class);when(profiles.getVerifiedResumeFacts("candidate@example.com")).thenReturn(new JsonMapper().createObjectNode());
		assertThat(new ResumeReadinessService(profiles).get("candidate@example.com").completenessPercent()).isZero();
	}
}
