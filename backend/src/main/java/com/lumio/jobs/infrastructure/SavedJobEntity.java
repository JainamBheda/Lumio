package com.lumio.jobs.infrastructure;
import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import jakarta.persistence.Embeddable;

@Entity @Table(name="saved_jobs")
public class SavedJobEntity {
	@EmbeddedId private SavedJobKey id;
	@CreationTimestamp @Column(name="created_at",nullable=false,updatable=false) private Instant createdAt;
	protected SavedJobEntity() { }
	public SavedJobEntity(UUID userId,UUID jobId) { id=new SavedJobKey(userId,jobId); }
	public UUID userId(){return id.userId();} public UUID jobId(){return id.jobId();}
}
