package com.lumio.feedback;
import java.time.Instant;import java.util.UUID;import org.hibernate.annotations.CreationTimestamp;import jakarta.persistence.*;
@Entity @Table(name="candidate_feedback") public class CandidateFeedbackEntity{
	@Id private UUID id;@Column(name="user_id",nullable=false)private UUID userId;@Column(name="job_id")private UUID jobId;@Column(nullable=false,length=24)private String category;@Column(nullable=false)private int rating;@Column(length=1000)private String comment;@CreationTimestamp @Column(name="created_at",nullable=false,updatable=false)private Instant createdAt;
	protected CandidateFeedbackEntity(){}public CandidateFeedbackEntity(UUID id,UUID userId,UUID jobId,String category,int rating,String comment){this.id=id;this.userId=userId;this.jobId=jobId;this.category=category;this.rating=rating;this.comment=comment;}
	public UUID id(){return id;}public UUID userId(){return userId;}public UUID jobId(){return jobId;}public String category(){return category;}public int rating(){return rating;}public String comment(){return comment;}public Instant createdAt(){return createdAt;}
}
