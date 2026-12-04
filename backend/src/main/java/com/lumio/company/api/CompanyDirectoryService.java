package com.lumio.company.api;
import java.util.Locale; import java.util.UUID;
import org.springframework.stereotype.Service; import org.springframework.transaction.annotation.Transactional;
import com.lumio.company.infrastructure.CompanyEntity; import com.lumio.company.infrastructure.CompanyRepository;
@Service
public class CompanyDirectoryService {
	private final CompanyRepository companies; public CompanyDirectoryService(CompanyRepository companies){this.companies=companies;}
	@Transactional public CompanyView getOrCreate(String name){String clean=name.strip();String normalized=clean.toLowerCase(Locale.ROOT).replaceAll("\\s+"," ");
		CompanyEntity company=companies.findByNormalizedName(normalized).orElseGet(()->companies.save(new CompanyEntity(UUID.randomUUID(),clean,normalized)));
		return new CompanyView(company.id(),company.name());}
	@Transactional(readOnly=true) public String name(UUID id){return companies.findById(id).map(CompanyEntity::name).orElse("Unknown company");}
	@Transactional public void describe(UUID id,String website,String industry){companies.findById(id).ifPresent(c->c.describe(website,industry));}
	@Transactional(readOnly=true) public CompanyProfile profile(UUID id){return companies.findById(id).map(c->new CompanyProfile(c.name(),c.website(),c.industry())).orElse(new CompanyProfile("Unknown company",null,null));}
	public record CompanyView(UUID id,String name){}
	public record CompanyProfile(String name,String website,String industry){}
}
