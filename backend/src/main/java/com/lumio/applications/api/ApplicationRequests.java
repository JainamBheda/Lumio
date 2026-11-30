package com.lumio.applications.api;
import com.lumio.applications.domain.ApplicationStage;
import jakarta.validation.constraints.Size;
public final class ApplicationRequests {
	private ApplicationRequests(){}
	public record CreateRequest(java.util.UUID jobId,ApplicationStage stage,@Size(max=4000) String notes){}
	public record UpdateRequest(ApplicationStage stage,@Size(max=4000) String notes){}
}
