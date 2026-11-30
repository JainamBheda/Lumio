package com.lumio.applications;
import org.junit.jupiter.api.Test;
import com.lumio.applications.domain.ApplicationStage;
import static org.junit.jupiter.api.Assertions.*;
class ApplicationStageTest {
	@Test void onlyAllowsForwardCandidateControlledTransitions(){
		assertTrue(ApplicationStage.SAVED.canTransitionTo(ApplicationStage.APPLIED));
		assertTrue(ApplicationStage.APPLIED.canTransitionTo(ApplicationStage.INTERVIEW));
		assertFalse(ApplicationStage.APPLIED.canTransitionTo(ApplicationStage.SAVED));
		assertFalse(ApplicationStage.REJECTED.canTransitionTo(ApplicationStage.INTERVIEW));
	}
}
