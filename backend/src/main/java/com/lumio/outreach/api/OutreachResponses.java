package com.lumio.outreach.api;
import java.time.Instant; import java.util.UUID;
public final class OutreachResponses {
	private OutreachResponses(){}
	public record Draft(UUID id,UUID jobId,String draftType,String content,Instant createdAt,Instant updatedAt,String aiModel,String promptVersion){}
}
