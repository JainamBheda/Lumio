package com.lumio.jobs.api;
import java.util.UUID;import org.springframework.stereotype.Service;import com.lumio.jobs.infrastructure.SavedJobRepository;
@Service public class SavedJobAnalyticsService{private final SavedJobRepository saved;public SavedJobAnalyticsService(SavedJobRepository s){saved=s;}public long count(UUID owner){return saved.findByIdUserIdOrderByCreatedAtDesc(owner).size();}}
