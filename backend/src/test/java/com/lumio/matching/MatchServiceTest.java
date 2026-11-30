package com.lumio.matching;
import java.util.List;
import org.junit.jupiter.api.Test;
import com.lumio.matching.api.MatchService;
import static org.junit.jupiter.api.Assertions.*;
class MatchServiceTest {
	private final MatchService matching=new MatchService();
	@Test void hardEligibilityAndCompatibilityAreSeparate(){
		var result=matching.evaluate(new MatchService.MatchRequest("Software Engineer","Java and backend systems","FULL_TIME","ONSITE",
			List.of("Software Engineer"),List.of("INTERNSHIP"),List.of("ONSITE"),List.of("Java","SQL")));
		assertEquals("NOT_ELIGIBLE",result.eligibility()); assertEquals(0,result.compatibilityScore()); assertEquals(List.of("Java"),result.matchedSkills());
	}
	@Test void missingProfileEvidenceProducesInsufficientEligibilityAndZeroScore(){
		var result=matching.evaluate(new MatchService.MatchRequest("Analyst","Role details","UNKNOWN","UNKNOWN",List.of(),List.of(),List.of(),List.of()));
		assertEquals("INSUFFICIENT_DATA",result.eligibility()); assertEquals(0,result.compatibilityScore());
	}
}
