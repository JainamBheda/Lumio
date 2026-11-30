package com.lumio.company.infrastructure;
import java.util.List;import java.util.UUID;import org.springframework.data.jpa.repository.JpaRepository;
public interface PublicHiringContactRepository extends JpaRepository<PublicHiringContactEntity,UUID>{List<PublicHiringContactEntity> findByCompanyIdAndVerifiedAtNotNullOrderByVerifiedAtDesc(UUID companyId);long countByVerifiedAtNotNull();}
