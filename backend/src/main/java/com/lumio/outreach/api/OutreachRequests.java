package com.lumio.outreach.api;

import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public final class OutreachRequests {

	private OutreachRequests() {
	}

	/** AI is used only when both {@code useAi} and {@code consent} are true. */
	public record GenerateRequest(@NotNull UUID jobId, @Size(max = 32) String draftType, boolean useAi, boolean consent) { }

	public record EditRequest(@NotBlank @Size(max = 8000) String content, @Size(max = 200) String subject) { }

	public record RegenerateRequest(boolean useAi, boolean consent) { }
}
