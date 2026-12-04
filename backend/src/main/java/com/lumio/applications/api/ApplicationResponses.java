package com.lumio.applications.api;
import java.time.Instant; import java.util.List; import java.util.UUID;
import com.lumio.applications.domain.ApplicationStage;
import com.lumio.jobs.api.JobResponses;
public final class ApplicationResponses {
	private ApplicationResponses(){}
	public record Event(UUID id,String fromStage,String toStage,String note,Instant createdAt){}
	public record Application(UUID id,ApplicationStage stage,Instant appliedAt,String notes,Instant createdAt,Instant updatedAt,JobResponses.JobDetail job,List<Event> history,List<ApplicationStage> allowedStages,boolean canUndo){}
}
