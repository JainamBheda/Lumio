package com.lumio.outreach.infrastructure;
import java.time.Instant; import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp; import org.hibernate.annotations.UpdateTimestamp;
import jakarta.persistence.*;
@Entity @Table(name="outreach_drafts")
public class OutreachDraftEntity {
	@Id private UUID id; @Column(name="user_id",nullable=false) private UUID userId; @Column(name="job_id",nullable=false) private UUID jobId;
	@Column(name="draft_type",nullable=false,length=24) private String draftType; @Column(nullable=false,columnDefinition="text") private String content;
	@Column(name="ai_consent_at",nullable=false) private Instant aiConsentAt;
	@CreationTimestamp @Column(name="created_at",nullable=false,updatable=false) private Instant createdAt;
	@UpdateTimestamp @Column(name="updated_at",nullable=false) private Instant updatedAt;
	protected OutreachDraftEntity(){}
	public OutreachDraftEntity(UUID id,UUID userId,UUID jobId,String draftType,String content,Instant consent){this.id=id;this.userId=userId;this.jobId=jobId;this.draftType=draftType;this.content=content;this.aiConsentAt=consent;}
	public void update(String content){this.content=content;}
	public UUID id(){return id;} public UUID userId(){return userId;} public UUID jobId(){return jobId;} public String draftType(){return draftType;} public String content(){return content;} public Instant aiConsentAt(){return aiConsentAt;} public Instant createdAt(){return createdAt;} public Instant updatedAt(){return updatedAt;}
}
