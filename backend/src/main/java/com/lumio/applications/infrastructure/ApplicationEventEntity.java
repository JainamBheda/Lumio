package com.lumio.applications.infrastructure;
import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.*;
@Entity @Table(name="application_events")
public class ApplicationEventEntity {
	@Id private UUID id;
	@Column(name="application_id",nullable=false) private UUID applicationId;
	@Column(name="from_stage",length=24) private String fromStage;
	@Column(name="to_stage",nullable=false,length=24) private String toStage;
	@Column(length=1000) private String note;
	@Column(name="created_at",nullable=false) private Instant createdAt;
	protected ApplicationEventEntity(){}
	public ApplicationEventEntity(UUID id,UUID applicationId,String fromStage,String toStage,String note){this.id=id;this.applicationId=applicationId;this.fromStage=fromStage;this.toStage=toStage;this.note=note;this.createdAt=Instant.now();}
	public UUID id(){return id;} public UUID applicationId(){return applicationId;} public String fromStage(){return fromStage;} public String toStage(){return toStage;} public String note(){return note;} public Instant createdAt(){return createdAt;}
}
