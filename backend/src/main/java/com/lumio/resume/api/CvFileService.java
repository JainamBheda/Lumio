package com.lumio.resume.api;

import java.io.IOException;
import java.io.InputStream;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;

import com.lumio.resume.infrastructure.ResumeEntity;
import com.lumio.resume.infrastructure.ResumeRepository;
import com.lumio.resume.infrastructure.ResumeStorageRegistry;

/** The candidate's CV file for modules that send it on their behalf. */
@Service
public class CvFileService {

	/** {@code objectKey} changes whenever the candidate uploads another file. */
	public record Cv(String objectKey, String filename, long size) { }

	public record CvFile(String filename, String mimeType, byte[] content) { }

	private final ResumeRepository resumes;
	private final ResumeStorageRegistry storage;

	public CvFileService(ResumeRepository resumes, ResumeStorageRegistry storage) {
		this.resumes = resumes;
		this.storage = storage;
	}

	/** The CV the candidate has on file now. */
	public Optional<Cv> current(UUID ownerId) {
		return resumes.findByOwnerId(ownerId).map(cv -> new Cv(cv.objectKey(), cv.originalFilename(), cv.fileSize()));
	}

	/**
	 * The candidate's CV, if it is still the file stored as {@code objectKey}; empty when they replaced or deleted it.
	 *
	 * @throws IOException when the file can't be read now
	 */
	public Optional<CvFile> read(UUID ownerId, String objectKey) throws IOException {
		Optional<ResumeEntity> current = resumes.findByOwnerId(ownerId).filter(cv -> cv.objectKey().equals(objectKey));
		if (current.isEmpty()) return Optional.empty();
		ResumeEntity cv = current.get();
		try (InputStream stream = storage.forProvider(cv.storageProvider()).open(cv.objectKey())) {
			return Optional.of(new CvFile(cv.originalFilename(), cv.mimeType(), stream.readAllBytes()));
		}
	}
}
