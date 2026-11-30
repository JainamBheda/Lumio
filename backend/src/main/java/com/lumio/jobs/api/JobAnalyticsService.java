package com.lumio.jobs.api;
import org.springframework.stereotype.Service;import com.lumio.jobs.infrastructure.JobRepository;import com.lumio.jobs.infrastructure.JobSourceRepository;
@Service public class JobAnalyticsService{private final JobRepository jobs;private final JobSourceRepository sources;public JobAnalyticsService(JobRepository j,JobSourceRepository s){jobs=j;sources=s;}public long totalJobs(){return jobs.count();}public long totalSources(){return sources.count();}}
