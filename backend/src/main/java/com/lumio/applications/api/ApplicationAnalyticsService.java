package com.lumio.applications.api;
import java.util.Map;import java.util.UUID;import java.util.stream.Collectors;import org.springframework.stereotype.Service;import com.lumio.applications.infrastructure.ApplicationRepository;
@Service public class ApplicationAnalyticsService{private final ApplicationRepository applications;public ApplicationAnalyticsService(ApplicationRepository a){applications=a;}public Map<String,Long> stages(UUID userId){return applications.findByUserIdOrderByUpdatedAtDesc(userId).stream().collect(Collectors.groupingBy(a->a.stage().name(),Collectors.counting()));}public long totalApplications(){return applications.count();}
}
