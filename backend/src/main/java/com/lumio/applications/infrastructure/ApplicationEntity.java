package com.lumio.applications.infrastructure;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;
import com.lumio.applications.domain.ApplicationStage;
import jakarta.persistence.*;
@Entity @Table(name="applications",uniqueConstraints=@UniqueConstraint(columnNames={"user_id","job_id"}))
public class ApplicationEntity {
	@Id private UUID id;
	@Column(name="user_id",nullable=false,updatable=false) private UUID userId;
	@Column(name="job_id",nullable=false,updatable=false) private UUID jobId;
	@Enumerated(EnumType.STRING) @Column(nullable=false,length=24) private ApplicationStage stage;
	@Column(name="applied_at") private Instant appliedAt;
	@Column(length=4000) private String notes;
	@CreationTimestamp @Column(name="created_at",nullable=false,updatable=false) private Instant createdAt;
	@UpdateTimestamp @Column(name="updated_at",nullable=false) private Instant updatedAt;
	protected ApplicationEntity(){}
	public ApplicationEntity(UUID id,UUID userId,UUID jobId,ApplicationStage stage,String notes){this.id=id;this.userId=userId;this.jobId=jobId;this.stage=stage;this.notes=notes;this.appliedAt=stage==ApplicationStage.APPLIED?Instant.now():null;}
	public ApplicationStage change(ApplicationStage next,String notes){var previous=stage;stage=next;if(next==ApplicationStage.APPLIED&&appliedAt==null)appliedAt=Instant.now();if(notes!=null)this.notes=notes;return previous;}
	public void revert(ApplicationStage previous){stage=previous;if(previous==ApplicationStage.SAVED||previous==ApplicationStage.PREPARING)appliedAt=null;}
	public UUID id(){return id;} public UUID userId(){return userId;} public UUID jobId(){return jobId;} public ApplicationStage stage(){return stage;} public Instant appliedAt(){return appliedAt;} public String notes(){return notes;} public Instant createdAt(){return createdAt;} public Instant updatedAt(){return updatedAt;}
}
