package com.lumio.company.infrastructure;
import java.util.Optional; import java.util.UUID; import org.springframework.data.jpa.repository.JpaRepository;
public interface CompanyRepository extends JpaRepository<CompanyEntity,UUID>{Optional<CompanyEntity> findByNormalizedName(String normalizedName);java.util.List<CompanyEntity> findTop50ByNameContainingIgnoreCase(String text);}
