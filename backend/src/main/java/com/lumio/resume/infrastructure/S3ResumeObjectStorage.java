package com.lumio.resume.infrastructure;

import java.io.IOException;
import java.io.InputStream;

import org.springframework.stereotype.Component;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

/** Production S3-compatible private object storage. Credentials come from the SDK's default provider chain. */
@Component
@ConditionalOnProperty(prefix = "lumio.resume.storage", name = "provider", havingValue = "s3")
public final class S3ResumeObjectStorage implements ResumeObjectStorage {
	private final S3Client client;
	private final String bucket;

	public S3ResumeObjectStorage(ResumeStorageProperties properties, S3Client client) {
		this.client = client;
		this.bucket = properties.s3Bucket();
	}

	@Override public String provider() { return "s3"; }

	@Override
	public void put(String objectKey, byte[] content, String mimeType) {
		client.putObject(PutObjectRequest.builder().bucket(bucket).key(objectKey).contentType(mimeType)
				.contentLength((long) content.length).build(), RequestBody.fromBytes(content));
	}

	@Override
	public InputStream open(String objectKey) throws IOException {
		try {
			ResponseInputStream<GetObjectResponse> response = client.getObject(
					GetObjectRequest.builder().bucket(bucket).key(objectKey).build());
			return response;
		} catch (RuntimeException exception) {
			throw new IOException("Stored resume is unavailable.", exception);
		}
	}

	@Override
	public void delete(String objectKey) {
		client.deleteObject(DeleteObjectRequest.builder().bucket(bucket).key(objectKey).build());
	}
}
