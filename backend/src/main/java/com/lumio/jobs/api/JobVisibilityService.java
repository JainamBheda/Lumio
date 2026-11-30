package com.lumio.jobs.api;
import java.util.UUID;import org.springframework.stereotype.Service;import org.springframework.transaction.annotation.Transactional;import com.lumio.jobs.infrastructure.JobRepository;
@Service public class JobVisibilityService{private final JobRepository jobs;public JobVisibilityService(JobRepository jobs){this.jobs=jobs;}@Transactional(readOnly=true)public boolean visibleTo(UUID jobId,UUID owner){return jobs.findVisibleById(jobId,owner).isPresent();}}
