package com.lumio.jobs.infrastructure;

import java.time.Instant;
import java.util.UUID;
import com.lumio.jobs.domain.JobSourceType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity @Table(name = "job_sources")
public class JobSourceEntity {
	@Id private UUID id;
	@Column(name="company_id", nullable=false) private UUID companyId;
	@Enumerated(EnumType.STRING) @Column(nullable=false,length=24) private JobSourceType provider;
	@Column(name="board_id", nullable=false, length=180) private String boardId;
	@Column(name="terms_reviewed", nullable=false) private boolean termsReviewed;
	@Column(nullable=false) private boolean enabled;
	@Column(name="last_synced_at") private Instant lastSyncedAt;
	@Column(name="last_error", length=300) private String lastError;
	protected JobSourceEntity() { }
	public JobSourceEntity(UUID id, UUID companyId, JobSourceType provider, String boardId, boolean termsReviewed) {
		this.id=id; this.companyId=companyId; this.provider=provider; this.boardId=boardId; this.termsReviewed=termsReviewed; this.enabled=true;
	}
	public UUID id() { return id; } public UUID companyId() { return companyId; } public JobSourceType provider() { return provider; }
	public String boardId() { return boardId; } public boolean termsReviewed() { return termsReviewed; }
	public boolean enabled() { return enabled; } public void synced(Instant at) { lastSyncedAt=at; lastError=null; }
	public void failed(String error) { lastError=error == null ? "Source sync failed." : error.substring(0, Math.min(300, error.length())); }
}
