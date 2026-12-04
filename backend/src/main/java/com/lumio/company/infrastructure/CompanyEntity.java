package com.lumio.company.infrastructure;
import java.util.UUID;
import jakarta.persistence.Column; import jakarta.persistence.Entity; import jakarta.persistence.Id; import jakarta.persistence.Table;
@Entity @Table(name="companies")
public class CompanyEntity {
	@Id private UUID id; @Column(nullable=false,length=200) private String name; @Column(name="normalized_name",nullable=false,length=220) private String normalizedName;
	@Column(columnDefinition="text") private String website; @Column(length=120) private String industry;
	protected CompanyEntity(){}
	public void describe(String website,String industry){this.website=website;this.industry=industry;}
	public String website(){return website;} public String industry(){return industry;}
	public CompanyEntity(UUID id,String name,String normalizedName){this.id=id;this.name=name;this.normalizedName=normalizedName;}
	public UUID id(){return id;} public String name(){return name;} public String normalizedName(){return normalizedName;}
}
