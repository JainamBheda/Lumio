package com.lumio.ai.infrastructure;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import java.util.List;
import org.junit.jupiter.api.Test;
import com.lumio.common.error.ApiException;
import tools.jackson.databind.json.JsonMapper;
class GeminiDraftProviderTest {
	@Test void requiresConfiguredCredentialsAndReviewedProviderTermsBeforeNetworkCalls(){
		var provider=new GeminiDraftProvider("secret","gemini-test",false,true,java.math.BigDecimal.ZERO,java.math.BigDecimal.ZERO,new JsonMapper());
		assertThatThrownBy(()->provider.generate("EMAIL","Candidate",List.of("Java"),"Engineer","Company","Description"))
			.isInstanceOf(ApiException.class).hasMessageContaining("AI draft generation");
	}
	@Test void rejectsUnverifiedAchievementsAndPersonalContactDetails(){
		assertThat(GeminiDraftProvider.isGroundedDraft("I am interested in this role. My confirmed skills include Java." )).isTrue();
		assertThat(GeminiDraftProvider.isGroundedDraft("I led a team of 5 and increased output." )).isFalse();
		assertThat(GeminiDraftProvider.isGroundedDraft("Contact me at candidate@example.com." )).isFalse();
	}
}
