package com.lumio.resume.infrastructure;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Component;

/** Development storage. Files are kept outside the public frontend tree. */
@Component
public final class LocalResumeObjectStorage implements ResumeObjectStorage {
	private final Path configuredRoot;

	public LocalResumeObjectStorage(ResumeStorageProperties properties) {
		this.configuredRoot = properties.localRoot().toAbsolutePath().normalize();
	}

	@Override public String provider() { return "local"; }

	@Override
	public void put(String objectKey, byte[] content, String mimeType) throws IOException {
		Path target = resolve(objectKey, true);
		Path temporary = Files.createTempFile(target.getParent(), ".resume-", ".tmp");
		try {
			try {
				Files.setPosixFilePermissions(temporary, Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE));
			} catch (UnsupportedOperationException ignored) {
				// Windows ACLs inherit from the configured private storage directory.
			}
			Files.write(temporary, content, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
			try {
				Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE);
			} catch (AtomicMoveNotSupportedException exception) {
				Files.move(temporary, target);
			}
		} finally {
			Files.deleteIfExists(temporary);
		}
	}

	@Override
	public InputStream open(String objectKey) throws IOException {
		Path target = resolve(objectKey, false);
		if (Files.isSymbolicLink(target) || !Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) {
			throw new IOException("Stored resume is unavailable.");
		}
		return Files.newInputStream(target, StandardOpenOption.READ);
	}

	@Override
	public void delete(String objectKey) throws IOException {
		Path target = resolve(objectKey, false);
		if (Files.isSymbolicLink(target)) throw new IOException("Stored resume is unavailable.");
		Files.deleteIfExists(target);
	}

	private Path resolve(String key, boolean createParent) throws IOException {
		if (key == null || !key.matches("resume/[a-f0-9-]{36}\\.(pdf|docx)")) {
			throw new IOException("Stored resume is unavailable.");
		}
		Files.createDirectories(configuredRoot);
		Path root = configuredRoot.toRealPath();
		Path target = root.resolve(key).normalize();
		if (!target.startsWith(root)) throw new IOException("Stored resume is unavailable.");
		if (createParent) Files.createDirectories(target.getParent());
		if (!Files.exists(target.getParent(), LinkOption.NOFOLLOW_LINKS)) {
			if (!createParent) return target;
			throw new IOException("Stored resume is unavailable.");
		}
		Path parent = target.getParent().toRealPath();
		if (!parent.startsWith(root) || Files.isSymbolicLink(target.getParent())) throw new IOException("Stored resume is unavailable.");
		return parent.resolve(target.getFileName());
	}
}
