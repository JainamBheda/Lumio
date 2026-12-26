package com.lumio.company.api;
import java.util.Locale; import java.util.UUID;
import org.springframework.stereotype.Service; import org.springframework.transaction.annotation.Transactional;
import com.lumio.company.infrastructure.CompanyEntity; import com.lumio.company.infrastructure.CompanyRepository;
@Service
public class CompanyDirectoryService {
	private final CompanyRepository companies; public CompanyDirectoryService(CompanyRepository companies){this.companies=companies;}
	@Transactional public CompanyView getOrCreate(String name){String clean=name.strip();String normalized=clean.toLowerCase(Locale.ROOT).replaceAll("\\s+"," ");
		CompanyEntity company=companies.findByNormalizedName(normalized).orElseGet(()->{
			// Atomic, so concurrent syncs naming the same employer share one row instead of one failing.
			companies.insertIfAbsent(UUID.randomUUID(),clean,normalized);
			return companies.findByNormalizedName(normalized).orElseThrow();
		});
		return new CompanyView(company.id(),company.name());}
	@Transactional(readOnly=true) public String name(UUID id){return companies.findById(id).map(CompanyEntity::name).orElse("Unknown company");}
	@Transactional public void describe(UUID id,String website,String industry){companies.findById(id).ifPresent(c->c.describe(website,industry));}
	@Transactional(readOnly=true) public CompanyProfile profile(UUID id){return companies.findById(id).map(c->new CompanyProfile(c.name(),c.website(),c.industry())).orElse(new CompanyProfile("Unknown company",null,null));}
	@Transactional(readOnly=true) public java.util.Map<UUID,CompanyProfile> profiles(java.util.Collection<UUID> ids){return companies.findAllById(ids).stream().collect(java.util.stream.Collectors.toMap(CompanyEntity::id,c->new CompanyProfile(c.name(),c.website(),c.industry())));}
	@Transactional(readOnly=true) public java.util.Map<UUID,String> names(java.util.Collection<UUID> ids){return companies.findAllById(ids).stream().collect(java.util.stream.Collectors.toMap(CompanyEntity::id,CompanyEntity::name));}
	@Transactional(readOnly=true) public java.util.List<UUID> idsMatching(String text){return companies.findTop50ByNameContainingIgnoreCase(text.strip()).stream().map(CompanyEntity::id).toList();}
	public record CompanyView(UUID id,String name){}
	public record CompanyProfile(String name,String website,String industry){}
}
