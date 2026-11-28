package com.lumio.resume.infrastructure;

import java.net.URI;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import com.lumio.resume.api.ResumeProperties;
import com.lumio.resume.domain.ResumeFileValidator;
import com.lumio.resume.domain.ResumeMalwareScanner;

import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;

@Configuration
@EnableScheduling
@EnableConfigurationProperties({ResumeProperties.class, ResumeStorageProperties.class})
public class ResumeStorageConfiguration {
	@Bean
	public ThreadPoolTaskExecutor resumeExtractionExecutor() {
		ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
		executor.setCorePoolSize(2);
		executor.setMaxPoolSize(2);
		executor.setQueueCapacity(8);
		executor.setThreadNamePrefix("resume-extraction-");
		executor.setWaitForTasksToCompleteOnShutdown(false);
		return executor;
	}

	@Bean
	@ConditionalOnMissingBean(ResumeMalwareScanner.class)
	public ResumeMalwareScanner resumeMalwareScanner() {
		return new UnconfiguredResumeMalwareScanner();
	}

	@Bean
	public ResumeFileValidator resumeFileValidator(ResumeProperties properties, ResumeMalwareScanner scanner) {
		return new ResumeFileValidator(properties.maxFileSize(), scanner);
	}

	@Bean(destroyMethod = "close")
	@ConditionalOnProperty(prefix = "lumio.resume.storage", name = "provider", havingValue = "s3")
	public S3Client resumeS3Client(ResumeStorageProperties properties) {
		var builder = S3Client.builder()
				.region(Region.of(properties.s3Region()))
				.credentialsProvider(DefaultCredentialsProvider.create())
				.httpClientBuilder(UrlConnectionHttpClient.builder())
				.serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build());
		if (properties.s3Endpoint() != null && !properties.s3Endpoint().isBlank()) {
			builder.endpointOverride(URI.create(properties.s3Endpoint()));
		}
		return builder.build();
	}
}
