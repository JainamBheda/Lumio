package com.lumio.outreach.api;
import java.util.UUID; import jakarta.validation.constraints.NotNull; import jakarta.validation.constraints.Size;
public final class OutreachRequests {
	private OutreachRequests(){}
	public record GenerateRequest(@NotNull UUID jobId,@Size(max=32) String draftType,boolean consentToGemini){}
	public record EditRequest(@jakarta.validation.constraints.NotBlank @Size(max=8000) String content){}
}
