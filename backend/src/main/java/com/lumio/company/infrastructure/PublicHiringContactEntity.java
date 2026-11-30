package com.lumio.company.infrastructure;
import java.math.BigDecimal;import java.time.Instant;import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;import org.hibernate.annotations.UpdateTimestamp;
import jakarta.persistence.*;
@Entity @Table(name="public_hiring_contacts")
public class PublicHiringContactEntity{
	@Id private UUID id;@Column(name="company_id",nullable=false)private UUID companyId;@Column(name="display_name",length=160)private String displayName;@Column(length=160)private String role;@Column(name="public_email",length=254)private String publicEmail;@Column(name="public_profile_url",columnDefinition="text")private String publicProfileUrl;@Column(name="source_url",nullable=false,columnDefinition="text")private String sourceUrl;@Column(nullable=false,precision=4,scale=3)private BigDecimal confidence;@Column(name="verified_at")private Instant verifiedAt;@CreationTimestamp @Column(name="created_at",nullable=false,updatable=false)private Instant createdAt;@UpdateTimestamp @Column(name="updated_at",nullable=false)private Instant updatedAt;
	protected PublicHiringContactEntity(){}
	public PublicHiringContactEntity(UUID id,UUID companyId,String name,String role,String email,String profile,String source,BigDecimal confidence,Instant verifiedAt){this.id=id;this.companyId=companyId;this.displayName=name;this.role=role;this.publicEmail=email;this.publicProfileUrl=profile;this.sourceUrl=source;this.confidence=confidence;this.verifiedAt=verifiedAt;}
	public UUID id(){return id;}public UUID companyId(){return companyId;}public String displayName(){return displayName;}public String role(){return role;}public String publicEmail(){return publicEmail;}public String publicProfileUrl(){return publicProfileUrl;}public String sourceUrl(){return sourceUrl;}public BigDecimal confidence(){return confidence;}public Instant verifiedAt(){return verifiedAt;}
}
