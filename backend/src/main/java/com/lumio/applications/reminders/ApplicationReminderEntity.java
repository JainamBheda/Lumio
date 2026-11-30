package com.lumio.applications.reminders;

import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity @Table(name="application_reminders")
public class ApplicationReminderEntity {
	@Id private UUID id;
	@Column(name="application_id",nullable=false) private UUID applicationId;
	@Column(name="user_id",nullable=false) private UUID userId;
	@Column(name="due_at",nullable=false) private Instant dueAt;
	@Column(nullable=false,length=80) private String timezone;
	@Column(nullable=false,length=16) private String status="OPEN";
	@Column(name="snoozed_until") private Instant snoozedUntil;
	@Column(name="completed_at") private Instant completedAt;
	@Column(length=500) private String note;
	@CreationTimestamp @Column(name="created_at",nullable=false,updatable=false) private Instant createdAt;
	protected ApplicationReminderEntity(){}
	public ApplicationReminderEntity(UUID id,UUID applicationId,UUID userId,Instant dueAt,String timezone,String note){this.id=id;this.applicationId=applicationId;this.userId=userId;this.dueAt=dueAt;this.timezone=timezone;this.note=note;}
	public void snooze(Instant until){status="SNOOZED";snoozedUntil=until;}
	public void complete(Instant now){status="COMPLETED";completedAt=now;snoozedUntil=null;}
	public UUID id(){return id;}public UUID applicationId(){return applicationId;}public UUID userId(){return userId;}public Instant dueAt(){return dueAt;}public String timezone(){return timezone;}public String status(){return status;}public Instant snoozedUntil(){return snoozedUntil;}public Instant completedAt(){return completedAt;}public String note(){return note;}public Instant createdAt(){return createdAt;}
}
