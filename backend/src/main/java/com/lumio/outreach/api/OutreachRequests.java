package com.lumio.outreach.api;

import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public final class OutreachRequests {

	private OutreachRequests() {
	}

	/** AI is used only when both {@code useAi} and {@code consent} are true. */
	public record GenerateRequest(@NotNull UUID jobId, @Size(max = 32) String draftType, boolean useAi, boolean consent) { }

	public record EditRequest(@NotBlank @Size(max = 8000) String content, @Size(max = 200) String subject) { }

	public record RegenerateRequest(boolean useAi, boolean consent) { }

	/** One styled email for each listing; one credit is held for each draft queued. */
	public record BatchRequest(@NotEmpty @Size(max = 50) List<@NotNull UUID> jobIds, @NotBlank @Size(max = 32) String style,
			boolean useAi, boolean consent) { }

	/** Listings the candidate is choosing an email style for. */
	public record PrepareRequest(@NotEmpty @Size(max = 50) List<@NotNull UUID> jobIds) { }

	/** An address the candidate found themselves. */
	public record RecipientRequest(@NotBlank @Size(max = 254) String email, @Size(max = 160) String name) { }

	/** A style left out keeps the draft's current one. */
	public record RewriteRequest(@Size(max = 32) String style, boolean useAi, boolean consent) { }

	public record StyleRequest(@NotBlank @Size(max = 32) String style) { }

	/** Whether the candidate's CV goes with an email. */
	public record CvRequest(@NotNull Boolean attach) { }

	/** Whether the employer answered a sent email. */
	public record ReplyRequest(@NotNull Boolean replied) { }

	/** Ready emails the candidate approved for sending from their Gmail, in the order to send them. */
	public record SendRequest(@NotEmpty @Size(max = EmailSendService.MAX_PER_REQUEST) List<@NotNull UUID> draftIds) { }
}
